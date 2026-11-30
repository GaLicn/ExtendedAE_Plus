package com.extendedae_plus.mixin.neoecoae.storage;

import appeng.api.stacks.AEKey;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

@Mixin(value = InfinityBigIntegerCellInventory.class, remap = false)
public abstract class InfinityCellListingMixin {
    @Shadow public abstract Object getListingIdentity();
    @Shadow public abstract long getListingVersion();
    @Shadow public abstract long getListedAmount(AEKey key);
    @Shadow public abstract boolean visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor);

    public Object neoecoae$listingIdentity() {
        return this.getListingIdentity();
    }

    public long neoecoae$listingVersion() {
        return this.getListingVersion();
    }

    public long neoecoae$listedAmount(AEKey key) {
        return this.getListedAmount(key);
    }

    public boolean neoecoae$visitListingChanges(long since, long current, Consumer<AEKey> visitor) {
        return this.visitListingChanges(since, current, (key, amount) -> visitor.accept(key));
    }

    public boolean neoecoae$visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor) {
        return this.visitListingChanges(since, current, visitor);
    }
}
