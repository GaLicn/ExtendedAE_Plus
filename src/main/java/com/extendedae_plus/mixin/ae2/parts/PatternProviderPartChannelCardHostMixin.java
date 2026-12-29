package com.extendedae_plus.mixin.ae2.parts;

import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.parts.crafting.PatternProviderPart;
import com.extendedae_plus.api.bridge.IInterfaceWirelessLinkBridge;
import com.extendedae_plus.util.wireless.ChannelCardConnectionController;
import com.glodblock.github.extendedae.common.parts.PartExPatternProvider;
import org.spongepowered.asm.mixin.Mixin;

/** 让样板供应器部件本身参与统一部件生命周期。 */
@Mixin(value = {PatternProviderPart.class, PartExPatternProvider.class}, remap = false)
public abstract class PatternProviderPartChannelCardHostMixin implements IInterfaceWirelessLinkBridge {
    @Override
    public ChannelCardConnectionController eap$getChannelCardController() {
        var logic = ((PatternProviderLogicHost) this).getLogic();
        return logic instanceof IInterfaceWirelessLinkBridge bridge ? bridge.eap$getChannelCardController() : null;
    }
}
