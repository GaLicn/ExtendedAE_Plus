package com.extendedae_plus.mixin.ae2.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.service.StorageService;
import appeng.me.storage.NetworkStorage;
import com.extendedae_plus.api.storage.InfinityCellNetwork;
import com.google.common.math.StatsAccumulator;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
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
    @Unique private boolean eap$refreshing;
    @Unique private boolean eap$nestedRefresh;

    @Inject(method = "getCachedInventory", at = @At("HEAD"), cancellable = true)
    private void eap$preserveCollectingSnapshot(CallbackInfoReturnable<KeyCounter> cir) {
        if (eap$refreshing && cachedStacksNeedUpdate && ((InfinityCellNetwork) storage).eap$isCollectingCellListing()) {
            // 枚举回调读取当前挂载前缀，延后失效后的刷新以保留计数器及其模糊索引。
            cir.setReturnValue(cachedAvailableStacks);
        }
    }

    @Inject(method = "invalidateCache", at = @At("HEAD"))
    private void eap$requestRepublication(CallbackInfo ci) {
        eap$republishListing = true;
    }

    // 此处已进入 AE2 的原生刷新。接管整个方法的第三方缓存可以按自身协议发布库存。
    @Inject(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;clear()V"), cancellable = true, require = 0)
    private void eap$refreshCellListing(CallbackInfo ci, @Local(ordinal = 0) long start) {
        var network = (InfinityCellNetwork) storage;
        if (eap$refreshing) {
            // 嵌套请求使用 AE2 自身的挂载重入保护，并使外层待发送的旧通知失效。
            eap$nestedRefresh = true;
            network.eap$invalidateCellListing();
            return;
        }
        eap$refreshing = true;
        eap$nestedRefresh = false;
        try {
            var listing = network.eap$collectCellChanges(cachedAvailableStacks, cachedAvailableAmounts);
            if (listing == null) {
                return;
            }
            boolean republish = eap$republishListing || eap$nestedRefresh;
            eap$republishListing = false;
            eap$nestedRefresh = false;
            listing.publish(cachedAvailableStacks, cachedAvailableAmounts, republish, this::postWatcherUpdate,
                    () -> eap$nestedRefresh);
            if (listing.usesFullListing()) {
                network.eap$invalidateCellListing();
            }
        } catch (RuntimeException | Error failure) {
            network.eap$invalidateCellListing();
            cachedStacksNeedUpdate = true;
            throw failure;
        } finally {
            eap$refreshing = false;
        }
        inventoryRefreshStats.add(System.nanoTime() - start);
        ci.cancel();
    }
}
