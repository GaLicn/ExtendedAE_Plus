package com.extendedae_plus.mixin.ae2.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.service.StorageService;
import appeng.me.storage.NetworkStorage;
import com.extendedae_plus.api.storage.InfinityCellNetwork;
import com.extendedae_plus.util.storage.InfinityNetworkListing;
import com.google.common.math.StatsAccumulator;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StorageService.class, remap = false)
public abstract class StorageServiceListingMixin {
    @Shadow @Final private NetworkStorage storage;
    @Shadow @Final private KeyCounter cachedAvailableStacks;
    @Shadow @Final private Object2LongMap<AEKey> cachedAvailableAmounts;
    @Shadow @Final private StatsAccumulator inventoryRefreshStats;
    @Shadow private boolean cachedStacksNeedUpdate;
    @Shadow protected abstract void postWatcherUpdate(AEKey what, long newAmount);
    @Unique private volatile boolean eap$republishListing;
    @Unique private Object2LongLinkedOpenHashMap<AEKey> eap$pendingCellChanges;
    @Unique private boolean eap$dispatchingCellChanges;

    @Inject(method = "getCachedInventory", at = @At("HEAD"), cancellable = true)
    private void eap$preserveCollectingSnapshot(CallbackInfoReturnable<KeyCounter> cir) {
        var network = (InfinityCellNetwork) storage;
        if (cachedStacksNeedUpdate && network.eap$isCollectingCellListing()
                && (network.eap$hasInfinityCell() || eap$hasPendingCellChanges())) {
            // 枚举回调读取当前挂载前缀，延后失效后的刷新以保留计数器及其模糊索引。
            cir.setReturnValue(cachedAvailableStacks);
        }
    }

    @Inject(method = "invalidateCache", at = @At("HEAD"))
    private void eap$requestRepublication(CallbackInfo ci) {
        eap$republishListing = true;
    }

    @WrapMethod(method = "updateCachedStacks")
    private void eap$refreshCellListing(Operation<Void> original) {
        var network = (InfinityCellNetwork) storage;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread()) {
            network.eap$invalidateCellListing();
            original.call();
            return;
        }
        boolean hasInfinityCell = network.eap$hasInfinityCell();
        if (!hasInfinityCell && !eap$hasPendingCellChanges()) {
            original.call();
            return;
        }
        if (network.eap$isCollectingCellListing()) {
            cachedStacksNeedUpdate = true;
            return;
        }
        long start = System.nanoTime();
        cachedStacksNeedUpdate = false;
        try {
            if (eap$pendingCellChanges == null) {
                eap$pendingCellChanges = new Object2LongLinkedOpenHashMap<>();
            }
            if (hasInfinityCell) {
                var listing = network.eap$collectCellChanges(cachedAvailableStacks, cachedAvailableAmounts);
                if (listing == null) {
                    original.call();
                    return;
                }
                listing.publish(cachedAvailableStacks, cachedAvailableAmounts, eap$republishListing, eap$pendingCellChanges);
                if (listing.usesFullListing()) {
                    network.eap$invalidateCellListing();
                }
            } else {
                // 最后一张吞噬盘卸载后，新的库存差量仍需与正在派发的通知合并。
                cachedAvailableStacks.clear();
                storage.getAvailableStacks(cachedAvailableStacks);
                InfinityNetworkListing.publishFull(cachedAvailableStacks, cachedAvailableAmounts, eap$pendingCellChanges);
            }
            eap$republishListing = false;
            eap$dispatchCellChanges();
        } catch (RuntimeException | Error failure) {
            network.eap$invalidateCellListing();
            cachedStacksNeedUpdate = true;
            throw failure;
        }
        inventoryRefreshStats.add(System.nanoTime() - start);
    }

    @Unique
    private boolean eap$hasPendingCellChanges() {
        return eap$dispatchingCellChanges || eap$pendingCellChanges != null && !eap$pendingCellChanges.isEmpty();
    }

    @Unique
    private void eap$dispatchCellChanges() {
        if (eap$dispatchingCellChanges) {
            return;
        }
        eap$dispatchingCellChanges = true;
        try {
            while (eap$pendingCellChanges != null && !eap$pendingCellChanges.isEmpty()) {
                var key = eap$pendingCellChanges.firstKey();
                long amount = eap$pendingCellChanges.removeFirstLong();
                try {
                    postWatcherUpdate(key, amount);
                } catch (RuntimeException | Error failure) {
                    if (eap$pendingCellChanges != null && !eap$pendingCellChanges.containsKey(key)) {
                        eap$pendingCellChanges.putAndMoveToFirst(key, amount);
                    }
                    throw failure;
                }
            }
        } finally {
            eap$dispatchingCellChanges = false;
        }
    }
}
