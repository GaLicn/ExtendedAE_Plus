package com.extendedae_plus.mixin.emi;

import com.gregtechceu.gtceu.integration.emi.recipe.Ae2PatternTerminalHandler;
import com.extendedae_plus.util.uploadPattern.RecipeTypeNameConfig;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 捕获 GTCEu 自有 AE2 样板终端处理器提交的 EMI 配方分类。
 */
@Mixin(value = Ae2PatternTerminalHandler.class, remap = false)
public abstract class GTCEuPatternTerminalHandlerMixin {

    @Inject(
            method = "craft(Ldev/emi/emi/api/recipe/EmiRecipe;"
                    + "Ldev/emi/emi/api/recipe/handler/EmiCraftContext;)Z",
            at = @At("HEAD"),
            require = 1)
    private void eap$captureProcessingName(EmiRecipe emiRecipe,
                                          EmiCraftContext<?> context,
                                          CallbackInfoReturnable<Boolean> cir) {
        EmiRecipeCategory category = emiRecipe == null ? null : emiRecipe.getCategory();
        String displayName = category == null || category.getName() == null
                ? null
                : category.getName().getString();
        String name = category == null
                ? null
                : RecipeTypeNameConfig.resolveRecipeTypeSearchKey(category.getId(), displayName);
        if (name == null || name.isBlank()) {
            name = RecipeTypeNameConfig.deriveSearchKeyFromUnknownRecipe(emiRecipe);
        }
        if (name != null && !name.isBlank()) {
            RecipeTypeNameConfig.setLastProcessingName(name);
        }
    }
}
