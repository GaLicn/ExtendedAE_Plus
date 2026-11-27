package com.extendedae_plus.mixin.ae2.accessor;

import appeng.api.behaviors.GenericInternalInventory;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 读取 AE2 标准能力适配器实际使用的库存，以识别物品与流体共用的槽位。 */
@Mixin(value = {GenericStackItemStorage.class, GenericStackFluidStorage.class}, remap = false)
public interface GenericStorageAccessor {
    @Accessor("inv")
    GenericInternalInventory eap$getInventory();
}
