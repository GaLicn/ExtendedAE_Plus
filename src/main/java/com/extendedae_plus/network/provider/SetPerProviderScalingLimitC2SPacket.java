package com.extendedae_plus.network.provider;

import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.IPatternProviderMenuDoublingSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record SetPerProviderScalingLimitC2SPacket(int limit) {
    public static void encode(SetPerProviderScalingLimitC2SPacket message, FriendlyByteBuf buffer) {
        buffer.writeInt(message.limit);
    }

    public static SetPerProviderScalingLimitC2SPacket decode(FriendlyByteBuf buffer) {
        return new SetPerProviderScalingLimitC2SPacket(buffer.readInt());
    }

    public static void handle(SetPerProviderScalingLimitC2SPacket message, Supplier<NetworkEvent.Context> contextSupplier) {
        var context = contextSupplier.get();
        context.enqueueWork(() -> {
            var player = context.getSender();
            if (player == null || !(player.containerMenu instanceof IPatternProviderMenuDoublingSync menu)) return;

            var holder = menu.eap$getSmartDoublingHolder();
            if (holder != null && holder.eap$getSmartDoublingMode() == SmartDoublingMode.LEGACY) {
                holder.eap$setProviderSmartDoublingLimit(message.limit);
            }
        });
        context.setPacketHandled(true);
    }
}
