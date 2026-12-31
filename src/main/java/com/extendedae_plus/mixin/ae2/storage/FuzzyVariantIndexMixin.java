package com.extendedae_plus.mixin.ae2.storage;

import com.extendedae_plus.api.storage.FuzzyVariantIndex;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = "appeng.api.stacks.VariantCounter$FuzzyVariantMap", remap = false)
public abstract class FuzzyVariantIndexMixin implements FuzzyVariantIndex {
}
