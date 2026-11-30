package com.extendedae_plus.compat.neoecoae;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.storage.DriveWatcher;
import cn.dancingsnow.neoecoae.grid.storage.listing.StorageListingDelta;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import com.extendedae_plus.api.storage.InfinityCellView;
import com.extendedae_plus.mixin.ExtendedAEPlusMixinPlugin;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

public abstract class InfinityCellDriveWatcher extends DriveWatcher implements InfinityCellView {
    private boolean listingFiltered;

    public static @Nullable DriveWatcher create(InfinityBigIntegerCellInventory cell, Runnable activityCallback) {
        return ExtendedAEPlusMixinPlugin.usesModernNeoECOAEListing()
                ? Modern.wrap(cell, activityCallback)
                : LegacyInfinityCellDriveWatcher.wrap(cell, activityCallback);
    }

    private static final class Modern extends InfinityCellDriveWatcher implements StorageListingDelta {
        private Modern(InfinityBigIntegerCellInventory cell, Runnable activityCallback) {
            super(cell, activityCallback);
        }

        private static @Nullable DriveWatcher wrap(InfinityBigIntegerCellInventory cell, Runnable activityCallback) {
            return StorageListingDelta.class.isAssignableFrom(DriveWatcher.class)
                    ? null : new Modern(cell, activityCallback);
        }
    }

    InfinityCellDriveWatcher(InfinityBigIntegerCellInventory cell, Runnable activityCallback) {
        super(cell, activityCallback);
    }

    @Override
    public void setExtractFiltering(boolean filterOnExtraction, boolean filterAvailableContents) {
        super.setExtractFiltering(filterOnExtraction, filterAvailableContents);
        this.listingFiltered = filterAvailableContents;
    }

    @Override
    public boolean eap$hasUnfilteredCellListing() {
        return !this.listingFiltered;
    }

    @Nullable
    private InfinityBigIntegerCellInventory getListingCell() {
        return this.eap$hasUnfilteredCellListing() && this.getCell() instanceof InfinityBigIntegerCellInventory cell
                ? cell : null;
    }

    public Object neoecoae$listingIdentity() {
        var cell = this.getListingCell();
        return cell == null ? this : cell.getListingIdentity();
    }

    public long neoecoae$listingVersion() {
        var cell = this.getListingCell();
        return cell == null ? Long.MIN_VALUE : cell.getListingVersion();
    }

    public long neoecoae$listedAmount(AEKey key) {
        var cell = this.getListingCell();
        if (cell != null) {
            return cell.getListedAmount(key);
        }
        var listing = new KeyCounter();
        this.getAvailableStacks(listing);
        return listing.get(key);
    }

    public boolean neoecoae$visitListingChanges(long since, long current, Consumer<AEKey> visitor) {
        return this.neoecoae$visitListingChanges(since, current, (key, amount) -> visitor.accept(key));
    }

    public boolean neoecoae$visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor) {
        var cell = this.getListingCell();
        return cell != null && cell.visitListingChanges(since, current, visitor);
    }
}
