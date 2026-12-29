package com.extendedae_plus.mixin.ae2.accessor;

import appeng.api.behaviors.GenericInternalInventory;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = GenericStackItemStorage.class, remap = false)
public interface GenericStackItemStorageAccessor {
    @Accessor("inv")
    GenericInternalInventory eap$getInventory();
}
