package com.extendedae_plus.mixin.ae2.accessor;

import appeng.api.storage.AEKeyFilter;
import appeng.helpers.externalstorage.GenericStackInv;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = GenericStackInv.class, remap = false)
public interface GenericStackInvAccessor {
    @Invoker("setFilter")
    void eap$setFilter(AEKeyFilter filter);
}
