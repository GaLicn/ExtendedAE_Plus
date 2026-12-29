package com.extendedae_plus.mixin.ae2.parts;

import appeng.helpers.InterfaceLogicHost;
import appeng.parts.misc.InterfacePart;
import com.extendedae_plus.api.bridge.IInterfaceWirelessLinkBridge;
import com.extendedae_plus.util.wireless.ChannelCardConnectionController;
import com.glodblock.github.extendedae.common.parts.PartExInterface;
import org.spongepowered.asm.mixin.Mixin;

/** 让接口部件本身参与统一部件生命周期，避免只移除部件时连接残留。 */
@Mixin(value = {InterfacePart.class, PartExInterface.class}, remap = false)
public abstract class InterfacePartChannelCardHostMixin implements IInterfaceWirelessLinkBridge {
    @Override
    public ChannelCardConnectionController eap$getChannelCardController() {
        var logic = ((InterfaceLogicHost) this).getInterfaceLogic();
        return logic instanceof IInterfaceWirelessLinkBridge bridge ? bridge.eap$getChannelCardController() : null;
    }
}
