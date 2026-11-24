package com.extendedae_plus.mixin.neoecoae.storage;

import appeng.api.storage.cells.StorageCell;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.me.storage.DriveWatcher;
import cn.dancingsnow.neoecoae.storage.StorageListingDelta;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import com.extendedae_plus.compat.neoecoae.InfinityCellDriveWatcher;
import com.extendedae_plus.util.ModCheckUtils;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = DriveBlockEntity.class, remap = false)
public abstract class DriveBlockEntityListingMixin {
    @WrapOperation(method = "updateStateForSlot", at = @At(value = "NEW",
            target = "(Lappeng/api/storage/cells/StorageCell;Ljava/lang/Runnable;)Lappeng/me/storage/DriveWatcher;"),
            require = 0)
    private DriveWatcher eap$createInfinityCellWatcher(StorageCell cell, Runnable activityCallback,
                                                        Operation<DriveWatcher> original) {
        if (cell instanceof InfinityBigIntegerCellInventory infinityCell && ModCheckUtils.isECOLoading()
                && !StorageListingDelta.class.isAssignableFrom(DriveWatcher.class)) {
            return new InfinityCellDriveWatcher(infinityCell, activityCallback);
        }
        return original.call(cell, activityCallback);
    }
}
