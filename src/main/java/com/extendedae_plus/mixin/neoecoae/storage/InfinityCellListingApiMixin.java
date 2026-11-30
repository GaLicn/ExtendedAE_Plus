package com.extendedae_plus.mixin.neoecoae.storage;

import cn.dancingsnow.neoecoae.grid.storage.listing.StorageListingDelta;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = InfinityBigIntegerCellInventory.class, remap = false)
public abstract class InfinityCellListingApiMixin implements StorageListingDelta {}
