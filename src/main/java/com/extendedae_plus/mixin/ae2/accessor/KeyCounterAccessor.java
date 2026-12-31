package com.extendedae_plus.mixin.ae2.accessor;

import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = KeyCounter.class, remap = false)
public interface KeyCounterAccessor {
    @Accessor("lists")
    Reference2ObjectMap<Object, ?> eap$getVariantIndexes();
}
