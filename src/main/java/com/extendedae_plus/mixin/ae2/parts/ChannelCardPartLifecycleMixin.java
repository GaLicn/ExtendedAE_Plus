package com.extendedae_plus.mixin.ae2.parts;

import appeng.parts.AEBasePart;
import com.extendedae_plus.api.bridge.IInterfaceWirelessLinkBridge;
import com.extendedae_plus.util.wireless.ChannelCardConnectionController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 根据部件进出世界的生命周期恢复或解除频道订阅。 */
@Mixin(value = AEBasePart.class, remap = false)
public abstract class ChannelCardPartLifecycleMixin {
    @Inject(method = "addToWorld", at = @At("TAIL"))
    private void eap$loadChannelCardController(CallbackInfo ci) {
        if (this instanceof IInterfaceWirelessLinkBridge bridge) {
            var controller = bridge.eap$getChannelCardController();
            if (controller != null) {
                var part = (AEBasePart) (Object) this;
                ChannelCardConnectionController.register(part.getBlockEntity(), controller);
                controller.onLoaded();
            }
        }
    }

    @Inject(method = "removeFromWorld", at = @At("HEAD"))
    private void eap$unloadChannelCardController(CallbackInfo ci) {
        if (this instanceof IInterfaceWirelessLinkBridge bridge) {
            var controller = bridge.eap$getChannelCardController();
            if (controller != null) {
                controller.onUnloaded();
                var part = (AEBasePart) (Object) this;
                ChannelCardConnectionController.unregister(part.getBlockEntity(), controller);
            }
        }
    }
}
