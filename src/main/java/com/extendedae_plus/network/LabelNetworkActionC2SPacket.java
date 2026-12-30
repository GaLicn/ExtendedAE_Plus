package com.extendedae_plus.network;

import com.extendedae_plus.ae.wireless.LabelNetworkRegistry;
import com.extendedae_plus.menu.LabeledWirelessTransceiverMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 标签无线收发器菜单中的绑定、删除与断开操作。 */
public class LabelNetworkActionC2SPacket {
    public enum Action {
        SET, DELETE, DISCONNECT
    }

    private final BlockPos pos;
    private final String label;
    private final Action action;

    public LabelNetworkActionC2SPacket(BlockPos pos, String label, Action action) {
        this.pos = pos;
        this.label = label;
        this.action = action;
    }

    public static void encode(LabelNetworkActionC2SPacket packet, FriendlyByteBuf buf) {
        buf.writeBlockPos(packet.pos);
        buf.writeUtf(packet.label == null ? "" : packet.label, 128);
        buf.writeEnum(packet.action);
    }

    public static LabelNetworkActionC2SPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        String label = buf.readUtf(128);
        Action action = buf.readEnum(Action.class);
        return new LabelNetworkActionC2SPacket(pos, label, action);
    }

    public static void handle(LabelNetworkActionC2SPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player == null || !(player.containerMenu instanceof LabeledWirelessTransceiverMenu menu)) return;
            var te = menu.getTarget(player, packet.pos);
            if (te == null) return;

            switch (packet.action) {
                case SET -> te.applyLabel(packet.label);
                case DELETE -> {
                    String target = packet.label == null || packet.label.isEmpty() ? te.getLabelForDisplay() : packet.label;
                    var level = player.serverLevel();
                    LabelNetworkRegistry.get(level).removeNetwork(level, target, te.getPlacerId());
                }
                case DISCONNECT -> te.clearLabel();
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
