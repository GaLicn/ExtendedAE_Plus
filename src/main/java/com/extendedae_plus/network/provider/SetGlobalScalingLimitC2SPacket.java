package com.extendedae_plus.network.provider;

import appeng.api.networking.IGrid;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.content.controller.NetworkPatternControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * C2S: 设置网络中所有样板供应器的翻倍限制值
 */
public class SetGlobalScalingLimitC2SPacket {
    private final int limit;
    private final BlockPos controllerPos;

    public SetGlobalScalingLimitC2SPacket(int limit, BlockPos controllerPos) {
        this.limit = Math.max(0, limit);
        this.controllerPos = controllerPos;
    }

    public static void encode(SetGlobalScalingLimitC2SPacket msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.limit);
        buf.writeBlockPos(msg.controllerPos);
    }

    public static SetGlobalScalingLimitC2SPacket decode(FriendlyByteBuf buf) {
        int limit = buf.readInt();
        BlockPos pos = buf.readBlockPos();
        return new SetGlobalScalingLimitC2SPacket(limit, pos);
    }

    public static void handle(SetGlobalScalingLimitC2SPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        var ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) return;

            var level = player.serverLevel();
            var be = level.getBlockEntity(msg.controllerPos);
            if (!(be instanceof NetworkPatternControllerBlockEntity controller)) return;
            var node = controller.getGridNode(null);
            if (node == null) return;
            IGrid grid = node.getGrid();
            if (grid == null) return;

            int affected = applyToAllProviders(grid, msg.limit);
            player.displayClientMessage(Component.translatable("extendedae_plus.chat.pattern_provider.global_scaling_limit_applied", affected, msg.limit), true);
        });
        ctx.setPacketHandled(true);
    }

    private static int applyToAllProviders(IGrid grid, int limit) {
        var providers = GlobalToggleProviderModesC2SPacket.providers(grid);
        for (var logic : providers.keySet()) {
            logic.eap$setProviderSmartDoublingLimit(limit);
        }
        return providers.size();
    }
}
