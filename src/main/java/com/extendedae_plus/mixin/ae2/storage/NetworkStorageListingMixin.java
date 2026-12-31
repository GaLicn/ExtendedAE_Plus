package com.extendedae_plus.mixin.ae2.storage;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import com.extendedae_plus.api.storage.InfinityCellNetwork;
import com.extendedae_plus.util.storage.InfinityNetworkListing;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.NavigableMap;
import java.util.Set;

@Mixin(value = NetworkStorage.class, remap = false)
public abstract class NetworkStorageListingMixin implements InfinityCellNetwork {
    @Shadow @Final private NavigableMap<Integer, List<MEStorage>> priorityInventory;
    @Shadow private boolean mountsInUse;
    @Unique private volatile boolean eap$mountsChanged = true;
    @Unique private Boolean eap$hasCell;
    @Unique private InfinityNetworkListing eap$cellListing;

    @Inject(method = {"mount", "unmount"}, at = @At("RETURN"))
    private void eap$onMountChange(CallbackInfo ci) {
        eap$hasCell = null;
        eap$cellListing = null;
        eap$invalidateCellListing();
    }

    @WrapMethod(method = "getAvailableStacks")
    private void eap$limitMixedStorage(KeyCounter output, Operation<Void> original) {
        if (!eap$hasInfinityCell()) {
            original.call(output);
            return;
        }
        if (mountsInUse) {
            return;
        }
        mountsInUse = true;
        try {
            InfinityNetworkListing.withSaturation(output,
                    () -> InfinityNetworkListing.listAvailableStacks(priorityInventory.values(), output));
        } finally {
            mountsInUse = false;
        }
    }

    @WrapOperation(method = "extract", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/MEStorage;extract(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;Lappeng/api/networking/security/IActionSource;)J"))
    private long eap$simulateSharedCellOnce(MEStorage mount, AEKey key, long amount, Actionable mode,
                                           IActionSource source, Operation<Long> original,
                                           @Share("eap$simulatedCells") LocalRef<Set<Object>> simulatedCells) {
        if (mode != Actionable.SIMULATE) {
            return original.call(mount, key, amount, mode, source);
        }
        var cell = InfinityNetworkListing.getCellInventory(mount);
        if (cell == null) {
            return original.call(mount, key, amount, mode, source);
        }

        Object backend = cell.getListingIdentity();
        var seen = simulatedCells.get();
        if (seen != null && seen.contains(backend)) {
            return 0;
        }
        long extracted = original.call(mount, key, amount, mode, source);
        // 过滤视图拒绝提取时，同一后端的其他挂载仍可参与模拟。
        if (extracted > 0) {
            if (seen == null) {
                seen = new ReferenceOpenHashSet<>();
                simulatedCells.set(seen);
            }
            seen.add(backend);
        }
        return extracted;
    }

    @Override
    public boolean eap$hasInfinityCell() {
        if (eap$hasCell == null) {
            eap$hasCell = InfinityNetworkListing.containsCell(priorityInventory.values());
        }
        return eap$hasCell;
    }

    @Override
    public void eap$invalidateCellListing() {
        eap$mountsChanged = true;
    }

    @Override
    public boolean eap$isCollectingCellListing() {
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread() && mountsInUse;
    }

    @Override
    public @Nullable InfinityNetworkListing eap$collectCellChanges(KeyCounter published, Object2LongMap<AEKey> previous) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread() || mountsInUse) {
            eap$invalidateCellListing();
            return null;
        }
        if (eap$mountsChanged) {
            eap$cellListing = eap$hasInfinityCell() ? InfinityNetworkListing.create(priorityInventory.values()) : null;
            eap$mountsChanged = false;
        }
        var listing = eap$cellListing;
        if (listing != null) {
            // 与 AE2 的网络枚举共用重入保护，挂载回调中申请的挂卸仍由网络排队处理。
            mountsInUse = true;
            try {
                InfinityNetworkListing.withSaturation(published, () -> listing.collect(published, previous));
            } finally {
                mountsInUse = false;
            }
        }
        return listing;
    }
}
