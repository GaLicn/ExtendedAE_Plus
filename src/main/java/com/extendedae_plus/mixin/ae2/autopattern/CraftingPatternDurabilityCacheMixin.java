package com.extendedae_plus.mixin.ae2.autopattern;

import appeng.api.stacks.AEItemKey;
import appeng.crafting.pattern.AECraftingPattern;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.component.DataComponents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AECraftingPattern.class, remap = false)
public abstract class CraftingPatternDurabilityCacheMixin {
    @WrapOperation(method = {"getTestResult", "setTestResult"}, at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/AEItemKey;hasComponents()Z"), require = 0)
    private boolean eap$skipItemOnlyCacheForDurability(AEItemKey key, Operation<Boolean> original) {
        return key.get(DataComponents.DAMAGE) != null || original.call(key);
    }
}
