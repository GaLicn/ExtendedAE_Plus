package com.extendedae_plus.mixin.ae2;

import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;
import com.extendedae_plus.content.wireless.WirelessTransceiverBlockEntity;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GridConnection.class, remap = false)
public abstract class GridConnectionMixin {
    @Inject(method = "create", at = @At("HEAD"))
    private static void eap$releaseWirelessConnection(IGridNode first, IGridNode second, Direction direction,
            CallbackInfoReturnable<GridConnection> cir) {
        if (direction == null) {
            return;
        }
        // AE2 对同一节点对只允许一条连接，实体连接建立前需释放对应的自有无线连接。
        if (first.getOwner() instanceof WirelessTransceiverBlockEntity transceiver && transceiver.isMasterMode()) {
            transceiver.releaseForPhysicalConnection(first, second);
        } else if (second.getOwner() instanceof WirelessTransceiverBlockEntity transceiver && transceiver.isMasterMode()) {
            transceiver.releaseForPhysicalConnection(first, second);
        }
    }
}
