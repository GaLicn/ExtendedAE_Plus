package com.extendedae_plus.mixin.ae2.accessor;

import appeng.me.storage.MEInventoryHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = MEInventoryHandler.class, remap = false)
public interface MEInventoryHandlerAccessor {
    @Accessor("filterAvailableContents")
    boolean eap$filtersAvailableContents();
}
