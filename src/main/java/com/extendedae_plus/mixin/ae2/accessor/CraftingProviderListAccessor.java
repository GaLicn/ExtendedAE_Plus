package com.extendedae_plus.mixin.ae2.accessor;

import appeng.api.networking.crafting.ICraftingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** 读取已注册的供应器，容量查询不消耗 AE2 的轮询迭代器。 */
@Mixin(targets = "appeng.me.service.helpers.NetworkCraftingProviders$CraftingProviderList", remap = false)
public interface CraftingProviderListAccessor {
    @Accessor("providers")
    List<ICraftingProvider> eap$getRegisteredProviders();
}
