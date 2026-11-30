package com.extendedae_plus.mixin.neoecoae.storage;

import cn.dancingsnow.neoecoae.storage.StorageListingDelta;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = InfinityBigIntegerCellInventory.class, remap = false)
public abstract class LegacyInfinityCellListingApiMixin implements StorageListingDelta {}
