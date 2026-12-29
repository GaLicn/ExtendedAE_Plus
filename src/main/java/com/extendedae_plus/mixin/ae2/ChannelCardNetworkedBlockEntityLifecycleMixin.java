package com.extendedae_plus.mixin.ae2;

import appeng.blockentity.grid.AENetworkedBlockEntity;
import com.extendedae_plus.api.bridge.InterfaceChannelCardOwner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 在方块实体的 AE2 节点创建后恢复订阅，在销毁节点前关闭订阅。 */
@Mixin(value = AENetworkedBlockEntity.class, remap = false)
public abstract class ChannelCardNetworkedBlockEntityLifecycleMixin {
    @Inject(method = "onReady", at = @At("TAIL"))
    private void eap$loadChannelControllers(CallbackInfo ci) {
        if (this instanceof InterfaceChannelCardOwner owner) {
            owner.eap$loadChannelCardControllers();
        }
    }

    @Inject(method = {"onChunkUnloaded", "setRemoved"}, at = @At("HEAD"))
    private void eap$unloadChannelControllers(CallbackInfo ci) {
        if (this instanceof InterfaceChannelCardOwner owner) {
            owner.eap$unloadChannelCardControllers();
        }
    }
}
