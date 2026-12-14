package com.extendedae_plus.mixin.jei;

import com.extendedae_plus.client.InputEvents;
import com.extendedae_plus.client.ModKeybindings;
import com.extendedae_plus.compat.jei.JeiRuntimeCompat;
import com.extendedae_plus.mixin.jei.accessor.BookmarkOverlayAccessor;
import com.extendedae_plus.mixin.jei.accessor.IngredientGridWithNavigationAccessor;
import com.extendedae_plus.util.ModCheckUtils;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.common.gui.JeiTooltip;
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay;
import mezz.jei.gui.overlay.elements.IElement;
import mezz.jei.gui.overlay.ingredients.IngredientGrid;
import mezz.jei.gui.overlay.ingredients.IngredientGridTooltipHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(value = IngredientGrid.class, remap = false)
public abstract class IngredientGridMixin {
    @WrapOperation(method = "drawTooltip", at = @At(value = "INVOKE", target =
            "Lmezz/jei/gui/overlay/elements/IElement;getTooltip(Lmezz/jei/common/gui/JeiTooltip;"
                    + "Lmezz/jei/gui/overlay/ingredients/IngredientGridTooltipHelper;"
                    + "Lmezz/jei/api/ingredients/IIngredientRenderer;Lmezz/jei/api/ingredients/IIngredientHelper;)V"))
    private <T> void eap$appendBookmarkKeyHints(IElement<T> element, JeiTooltip tooltip,
            IngredientGridTooltipHelper tooltipHelper, IIngredientRenderer<T> renderer, IIngredientHelper<T> helper,
            Operation<Void> original) {
        original.call(element, tooltip, tooltipHelper, renderer, helper);
        if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI) || !eap$isBookmarkGrid()) {
            return;
        }

        var hints = new JeiTooltip();
        var ingredient = element.getTypedIngredient();
        var pull = ModKeybindings.JEI_PULL_KEY;
        var craft = ModKeybindings.JEI_CRAFT_KEY;
        if ((!pull.isUnbound() || !craft.isUnbound()) && !JeiRuntimeCompat.isCheatModeEnabled()
                && JeiRuntimeCompat.toGenericStack(ingredient) != null) {
            eap$addKeyHint(hints, pull, pull.getName());
            eap$addKeyHint(hints, craft, craft.getName());
        }
        var createPattern = ModKeybindings.CREATE_PATTERN_KEY;
        eap$addKeyHint(hints, createPattern, createPattern.getName());

        var search = ModKeybindings.FILL_SEARCH_KEY;
        if (InputEvents.supportsSearch(Minecraft.getInstance().screen) && !search.isUnbound()) {
            boolean supportsModSearch = !JeiRuntimeCompat.getTypedIngredientSearchText(ingredient, true).isEmpty();
            if (supportsModSearch && (search.getKeyModifier() == KeyModifier.ALT || KeyModifier.ALT.matches(search.getKey()))) {
                eap$addKeyHint(hints, search, "tooltip.extendedae_plus.jei_bookmark_mod_search");
            } else {
                eap$addKeyHint(hints, search, search.getName());
                if (supportsModSearch) {
                    Component modSearchKey = KeyModifier.ALT.getCombinedName(search.getKey(), search::getTranslatedKeyMessage);
                    eap$addKeyHint(hints, modSearchKey, "tooltip.extendedae_plus.jei_bookmark_mod_search");
                }
            }
        }
        tooltip.addIngredientTooltipFooter(hints);
    }

    @Unique
    private boolean eap$isBookmarkGrid() {
        var runtime = JeiRuntimeCompat.getRuntime();
        if (runtime == null || !(runtime.getBookmarkOverlay() instanceof BookmarkOverlay overlay)) {
            return false;
        }
        var contents = ((BookmarkOverlayAccessor) overlay).eap$getContents();
        return ((IngredientGridWithNavigationAccessor) (Object) contents).eap$getIngredientGrid() == (Object) this;
    }

    @Unique
    private static void eap$addKeyHint(JeiTooltip tooltip, KeyMapping binding, String action) {
        if (!binding.isUnbound()) {
            eap$addKeyHint(tooltip, binding.getTranslatedKeyMessage(), action);
        }
    }

    @Unique
    private static void eap$addKeyHint(JeiTooltip tooltip, Component key, String action) {
        tooltip.add(Component.translatable("tooltip.extendedae_plus.jei_bookmark_key_hint",
                key.copy().withStyle(ChatFormatting.YELLOW), Component.translatable(action)).withStyle(ChatFormatting.GRAY));
    }
}
