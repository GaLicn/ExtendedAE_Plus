package com.extendedae_plus.mixin.jei;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.integration.modules.itemlists.EncodingHelper;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.menu.me.common.MEStorageMenu;
import com.extendedae_plus.compat.jei.JeiRuntimeCompat;
import com.extendedae_plus.util.ModCheckUtils;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.neoforge.NeoForgeTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@Mixin(EncodingHelper.class)
public class EncodingHelperMixin {
    // getIngredientPriorities 由 AE2 的 EMI / JEI 集成共用；本注入仅在 JEI 专属集成启用时读取书签。
    @Inject(method = "getIngredientPriorities", at = @At("TAIL"), cancellable = true, remap = false)
    private static void epp$addJeiIngredientPriorities(MEStorageMenu menu, Comparator<GridInventoryEntry> comparator, CallbackInfoReturnable<Map<AEKey, Integer>> cir) {
        if (!ModCheckUtils.isJeiIntegrationEnabled()) {
            return;
        }
        Map<AEKey, Integer> result = cir.getReturnValue();
        if (result == null) {
            return;
        }
        AtomicInteger index = new AtomicInteger(Integer.MAX_VALUE);
        List<ITypedIngredient<?>> list = JeiRuntimeCompat.getBookmarkList();
        for (ITypedIngredient<?> ingredient : list) {
            ingredient.getIngredient(VanillaTypes.ITEM_STACK).ifPresent(itemStack -> result.put(AEItemKey.of(itemStack), index.getAndDecrement()));
            ingredient.getIngredient(NeoForgeTypes.FLUID_STACK).ifPresent(fluidStack -> result.put(AEFluidKey.of(fluidStack), index.getAndDecrement()));
        }
        cir.setReturnValue(result);
    }
}
