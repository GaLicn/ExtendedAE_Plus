package com.extendedae_plus.mixin.emi;

import appeng.integration.modules.emi.EmiEncodePatternHandler;
import appeng.integration.modules.jeirei.EncodingHelper;
import appeng.menu.me.items.PatternEncodingTermMenu;
import com.extendedae_plus.util.uploadPattern.RecipeTypeNameConfig;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import net.minecraft.world.item.crafting.Recipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 捕获经 EMI 样板转移处理器提交的配方，并记录供应器筛选所需的工艺关键字。
 */
@Mixin(value = EmiEncodePatternHandler.class, remap = false)
public abstract class EmiEncodePatternSearchKeyMixin {

    @Inject(
            method = "transferRecipe(Lappeng/menu/me/items/PatternEncodingTermMenu;"
                    + "Lnet/minecraft/world/item/crafting/Recipe;"
                    + "Ldev/emi/emi/api/recipe/EmiRecipe;Z)"
                    + "Lappeng/integration/modules/emi/AbstractRecipeHandler$Result;",
            at = @At("HEAD"),
            require = 0)
    private void eap$captureProcessingName(PatternEncodingTermMenu menu,
                                           Recipe<?> recipe,
                                           EmiRecipe emiRecipe,
                                           boolean doTransfer,
                                           CallbackInfoReturnable<?> cir) {
        if (!doTransfer) {
            return;
        }

        if (EncodingHelper.isSupportedCraftingRecipe(recipe)) {
            RecipeTypeNameConfig.presetCraftingProviderSearchKey();
            return;
        }

        String name = null;
        EmiRecipeCategory category = emiRecipe == null ? null : emiRecipe.getCategory();
        if (category != null && category.getId() != null) {
            var displayName = category.getName();
            name = RecipeTypeNameConfig.resolveRecipeTypeSearchKey(
                    category.getId(), displayName == null ? null : displayName.getString());
        }

        if (name == null || name.isBlank()) {
            name = recipe != null
                    ? RecipeTypeNameConfig.mapRecipeTypeToSearchKey(recipe)
                    : RecipeTypeNameConfig.deriveSearchKeyFromUnknownRecipe(emiRecipe);
        }
        if ((name == null || name.isBlank()) && recipe != null) {
            name = RecipeTypeNameConfig.deriveSearchKeyFromUnknownRecipe(recipe);
        }
        if (name != null && !name.isBlank()) {
            RecipeTypeNameConfig.setLastProcessingName(name);
        }
    }
}
