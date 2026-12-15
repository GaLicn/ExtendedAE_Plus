package com.extendedae_plus.mixin.ae2.storage;

import appeng.api.stacks.AEKey;
import com.extendedae_plus.util.storage.InfinityNetworkListing;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "appeng.api.stacks.VariantCounter", remap = false)
public abstract class VariantCounterListingMixin {
    @Shadow public abstract void set(AEKey key, long amount);

    @ModifyExpressionValue(method = "add", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/AEKey2LongMap;addTo(Lappeng/api/stacks/AEKey;J)J"))
    private long eap$limitNetworkAmount(long previous, AEKey key, long amount) {
        if (amount > 0 && previous > Long.MAX_VALUE - amount && InfinityNetworkListing.isListingIndex(this, key)) {
            set(key, Long.MAX_VALUE);
        }
        return previous;
    }
}
