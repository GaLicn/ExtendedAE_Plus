package com.extendedae_plus.mixin.jei.accessor;

import mezz.jei.gui.overlay.ingredients.IngredientGrid;
import mezz.jei.gui.overlay.ingredients.IngredientGridWithNavigation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(value = IngredientGridWithNavigation.class, remap = false)
public interface IngredientGridWithNavigationAccessor {
    @Accessor("ingredientGrid")
    IngredientGrid eap$getIngredientGrid();
}
