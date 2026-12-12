package com.extendedae_plus.mixin.emi;

import appeng.menu.me.items.PatternEncodingTermMenu;
import com.extendedae_plus.init.ModNetwork;
import com.extendedae_plus.network.provider.RequestProvidersListC2SPacket;
import com.extendedae_plus.util.Logger;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.handler.EmiRecipeHandler;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.registry.EmiRecipeFiller;
import com.extendedae_plus.util.uploadPattern.RecipeTypeNameConfig;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 记录 EMI 最终选择的样板编码处理器，定位 GTOCore 与 AE2 的处理器竞争。 */
@Mixin(value = EmiRecipeFiller.class, remap = false)
public abstract class EmiRecipeFillerMixin {

    @Inject(method = "getFirstValidHandler", at = @At("RETURN"), remap = false)
    private static void eap$logSelectedHandler(EmiRecipe recipe, AbstractContainerScreen<?> screen,
                                                CallbackInfoReturnable<EmiRecipeHandler<?>> cir) {
        EmiRecipeHandler<?> handler = cir.getReturnValue();
        Logger.EAP$LOGGER.info("[UploadDebug] EMI selected handler: recipeClass={}, recipeId={}, category={}, screen={}, handler={}",
                recipe == null ? null : recipe.getClass().getName(),
                eap$getRecipeId(recipe),
                eap$getCategory(recipe),
                screen == null ? null : screen.getClass().getName(),
                handler == null ? null : handler.getClass().getName());
    }

    @Inject(method = "performFill", at = @At("HEAD"), remap = false)
    private static void eap$captureBeforeFill(EmiRecipe recipe, AbstractContainerScreen<?> screen,
                                               EmiCraftContext.Type type, EmiCraftContext.Destination destination,
                                               int amount, CallbackInfoReturnable<Boolean> cir) {
        if (recipe == null || screen == null) {
            return;
        }

        EmiRecipeHandler<?> handler = EmiRecipeFiller.getFirstValidHandler(recipe, screen);
        // 不再按处理器类名过滤：GTO 0.6.0-dev-33 起 GTOCore 移除 GTAe2PatternTerminalHandler，
        // 样板转移改由 GTCEu 的 Ae2PatternTerminalHandler 接管。仅保留终端类型判定，
        // 以同时兼容 GTOCore、GTCEu 与 AE2 原生处理器。
        if (!(screen.getMenu() instanceof PatternEncodingTermMenu)) {
            return;
        }

        Object category = eap$getCategory(recipe);
        // 处理器入口和填充器入口可能分别触发，合成配方始终固定使用 crafting。
        String key = eap$isCraftingRecipe(recipe)
                ? RecipeTypeNameConfig.resolveSearchKeyAlias(RecipeTypeNameConfig.DEFAULT_CRAFTING_SEARCH_KEY)
                : eap$resolveCategorySearchKey(recipe, category);
        if (key != null && !key.isBlank()) {
            RecipeTypeNameConfig.setLastProcessingName(key);
            // 转移时刷新供应器缓存：打开终端时的首次回填可能尚未到达，编码时唯一匹配会因此落空。
            ModNetwork.CHANNEL.sendToServer(new RequestProvidersListC2SPacket(true));
        }
        Logger.EAP$LOGGER.info("[UploadDebug] EMI fill capture: recipeClass={}, recipeId={}, category={}, handler={}, key='{}', type={}, destination={}, amount={}",
                recipe.getClass().getName(), eap$getRecipeId(recipe), eap$getCategory(recipe),
                handler == null ? null : handler.getClass().getName(), key, type, destination, amount);
    }

    private static Object eap$getRecipeId(EmiRecipe recipe) {
        try {
            return recipe == null ? null : recipe.getId();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object eap$getCategory(EmiRecipe recipe) {
        try {
            return recipe == null ? null : recipe.getCategory().getId();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String eap$resolveCategorySearchKey(EmiRecipe recipe, Object category) {
        try {
            String title = recipe.getCategory().getName().getString();
            var categoryId = recipe.getCategory().getId();
            return RecipeTypeNameConfig.resolveRecipeTypeSearchKey(categoryId, title);
        } catch (Throwable ignored) {
            return category == null ? null : category.toString();
        }
    }

    private static boolean eap$isCraftingRecipe(EmiRecipe recipe) {
        String recipeClass = recipe.getClass().getName();
        return recipeClass.endsWith(".EmiShapedRecipe")
                || recipeClass.endsWith(".EmiShapelessRecipe");
    }
}
