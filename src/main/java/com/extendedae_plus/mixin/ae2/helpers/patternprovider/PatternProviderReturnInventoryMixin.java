package com.extendedae_plus.mixin.ae2.helpers.patternprovider;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.helpers.patternprovider.PatternProviderReturnInventory;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = PatternProviderReturnInventory.class, remap = false)
public abstract class PatternProviderReturnInventoryMixin {
    @WrapOperation(method = "injectIntoNetwork", at = @At(value = "NEW", ordinal = 0,
            target = "(Lappeng/api/stacks/AEKey;J)Lappeng/api/stacks/GenericStack;"))
    private GenericStack eap$reuseBlockedReturn(AEKey key, long amount, Operation<GenericStack> original,
            @Local GenericStack stock) {
        return amount == stock.amount() && key.equals(stock.what()) ? stock : original.call(key, amount);
    }
}
