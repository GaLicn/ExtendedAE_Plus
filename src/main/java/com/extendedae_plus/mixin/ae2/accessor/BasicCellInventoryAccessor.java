package com.extendedae_plus.mixin.ae2.accessor;

import appeng.api.stacks.AEKey;
import appeng.me.cells.BasicCellInventory;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = BasicCellInventory.class, remap = false)
public interface BasicCellInventoryAccessor {
    @Invoker("getCellItems")
    Object2LongMap<AEKey> eap$getCellItems();
}
