package com.extendedae_plus.compat.neoecoae;

import appeng.me.storage.DriveWatcher;
import cn.dancingsnow.neoecoae.storage.StorageListingDelta;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import org.jetbrains.annotations.Nullable;

final class LegacyInfinityCellDriveWatcher extends InfinityCellDriveWatcher implements StorageListingDelta {
    private LegacyInfinityCellDriveWatcher(InfinityBigIntegerCellInventory cell, Runnable activityCallback) {
        super(cell, activityCallback);
    }

    static @Nullable DriveWatcher wrap(InfinityBigIntegerCellInventory cell, Runnable activityCallback) {
        return StorageListingDelta.class.isAssignableFrom(DriveWatcher.class)
                ? null : new LegacyInfinityCellDriveWatcher(cell, activityCallback);
    }
}
