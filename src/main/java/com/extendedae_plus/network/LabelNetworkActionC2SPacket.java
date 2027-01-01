package com.extendedae_plus.network;

import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.ae.wireless.LabelNetworkRegistry;
import com.extendedae_plus.menu.LabeledWirelessTransceiverMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S：标签无线收发器操作（设置/删除/断开）。
 */
public record LabelNetworkActionC2SPacket(BlockPos pos, String label, Action action) implements CustomPacketPayload {
    public enum Action { SET, DELETE, DISCONNECT }

    public static final Type<LabelNetworkActionC2SPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ExtendedAEPlus.MODID, "label_network_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LabelNetworkActionC2SPacket> STREAM_CODEC = StreamCodec.of(
            (buf, pkt) -> {
                buf.writeBlockPos(pkt.pos);
                buf.writeUtf(pkt.label == null ? "" : pkt.label, 128);
                buf.writeEnum(pkt.action);
            },
            buf -> new LabelNetworkActionC2SPacket(buf.readBlockPos(), buf.readUtf(128), buf.readEnum(Action.class))
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LabelNetworkActionC2SPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof LabeledWirelessTransceiverMenu menu)) return;
            var te = menu.getTarget(player, packet.pos);
            if (te == null) return;
            var level = player.serverLevel();
            switch (packet.action) {
                case SET -> te.applyLabel(packet.label);
                case DELETE -> {
                    String target = (packet.label == null || packet.label.isEmpty()) ? te.getLabelForDisplay() : packet.label;
                    if (target != null && !target.isEmpty()) {
                        LabelNetworkRegistry.get(level).removeNetwork(level, target, te.getPlacerId());
                    }
                }
                case DISCONNECT -> te.clearLabel();
            }
        });
    }
}
