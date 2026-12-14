package com.extendedae_plus.network.provider;

import com.extendedae_plus.api.smartDoubling.IPatternProviderMenuDoublingSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record ToggleSmartDoublingC2SPacket(boolean backwards) {
    public ToggleSmartDoublingC2SPacket() {
        this(false);
    }

    public static void encode(ToggleSmartDoublingC2SPacket message, FriendlyByteBuf buffer) {
        buffer.writeBoolean(message.backwards);
    }

    public static ToggleSmartDoublingC2SPacket decode(FriendlyByteBuf buffer) {
        return new ToggleSmartDoublingC2SPacket(buffer.readBoolean());
    }

    public static void handle(ToggleSmartDoublingC2SPacket message, Supplier<NetworkEvent.Context> contextSupplier) {
        var context = contextSupplier.get();
        context.enqueueWork(() -> {
            var player = context.getSender();
            if (player != null) message.handleOnServer(player);
        });
        context.setPacketHandled(true);
    }

    public void handleOnServer(ServerPlayer player) {
        if (!(player.containerMenu instanceof IPatternProviderMenuDoublingSync menu)) return;

        var holder = menu.eap$getSmartDoublingHolder();
        if (holder != null) {
            holder.eap$setSmartDoublingMode(holder.eap$getSmartDoublingMode().cycle(this.backwards));
        }
    }
}
