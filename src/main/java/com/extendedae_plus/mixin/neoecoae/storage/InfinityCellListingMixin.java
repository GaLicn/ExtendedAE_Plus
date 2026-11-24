package com.extendedae_plus.mixin.neoecoae.storage;

import appeng.api.stacks.AEKey;
import cn.dancingsnow.neoecoae.storage.StorageListingDelta;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

@Mixin(value = InfinityBigIntegerCellInventory.class, remap = false)
public abstract class InfinityCellListingMixin implements StorageListingDelta {
    @Shadow public abstract Object getListingIdentity();
    @Shadow public abstract long getListingVersion();
    @Shadow public abstract long getListedAmount(AEKey key);
    @Shadow public abstract boolean visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor);

    @Override
    public Object neoecoae$listingIdentity() {
        return this.getListingIdentity();
    }

    @Override
    public long neoecoae$listingVersion() {
        return this.getListingVersion();
    }

    @Override
    public long neoecoae$listedAmount(AEKey key) {
        return this.getListedAmount(key);
    }

    @Override
    public boolean neoecoae$visitListingChanges(long since, long current, Consumer<AEKey> visitor) {
        return this.visitListingChanges(since, current, (key, amount) -> visitor.accept(key));
    }

    @Override
    public boolean neoecoae$visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor) {
        return this.visitListingChanges(since, current, visitor);
    }
}
