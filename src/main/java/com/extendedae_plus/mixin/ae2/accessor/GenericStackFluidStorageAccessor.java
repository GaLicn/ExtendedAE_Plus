package com.extendedae_plus.mixin.ae2.accessor;

import appeng.api.behaviors.GenericInternalInventory;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = GenericStackFluidStorage.class, remap = false)
public interface GenericStackFluidStorageAccessor {
    @Accessor("inv")
    GenericInternalInventory eap$getInventory();
}
