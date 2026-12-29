package com.extendedae_plus.network;

import com.extendedae_plus.ae.MemoryCardArea;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.network.NetworkEvent;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

public record MemoryCardAreaC2SPacket(InteractionHand hand, BlockPos pos, boolean apply) {
    private static final Map<ServerPlayer, Anchor> ANCHORS = new WeakHashMap<>();

    public static void encode(MemoryCardAreaC2SPacket packet, FriendlyByteBuf buf) {
        buf.writeEnum(packet.hand());
        buf.writeBlockPos(packet.pos());
        buf.writeBoolean(packet.apply());
    }

    public static MemoryCardAreaC2SPacket decode(FriendlyByteBuf buf) {
        return new MemoryCardAreaC2SPacket(buf.readEnum(InteractionHand.class), buf.readBlockPos(), buf.readBoolean());
    }

    public static void handle(MemoryCardAreaC2SPacket packet, Supplier<NetworkEvent.Context> context) {
        var ctx = context.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player != null) packet.handleOnServer(player);
        });
        ctx.setPacketHandled(true);
    }

    public void handleOnServer(ServerPlayer player) {
        var anchor = ANCHORS.remove(player);
        var level = player.serverLevel();
        var card = player.getItemInHand(hand);
        var settings = MemoryCardArea.getSettings(card);
        if (settings == null || !MemoryCardArea.canUseCard(card, hand) || player.isSpectator() || player.isShiftKeyDown()
                || !MemoryCardArea.isLoaded(level, pos) || !player.canReach(pos, 1.0)) return;
        if (!apply) {
            ANCHORS.put(player, new Anchor(level.dimension(), pos, hand, card.copy()));
            return;
        }
        if (anchor == null || !level.dimension().equals(anchor.dimension()) || hand != anchor.hand()
                || !ItemStack.isSameItemSameTags(card, anchor.card())) return;
        if (!MemoryCardArea.isWithinLimit(anchor.pos(), pos)) {
            player.displayClientMessage(Component.translatable("extendedae_plus.memory_card_area.too_large",
                    MemoryCardArea.MAX_EDGE), true);
            return;
        }

        var targets = MemoryCardArea.findTargets(level, anchor.pos(), pos, settings);
        if (targets.size() > MemoryCardArea.MAX_TARGETS) {
            player.displayClientMessage(Component.translatable("extendedae_plus.memory_card_area.too_many_targets",
                    MemoryCardArea.MAX_TARGETS), true);
            return;
        }
        int applied = 0;
        for (var target : targets) {
            if (!ItemStack.isSameItemSameTags(player.getItemInHand(hand), anchor.card())) break;
            var targetPos = target.hit().getBlockPos();
            if (!target.isStillPresent(level) || !level.mayInteract(player, targetPos)) continue;
            var interaction = ForgeHooks.onRightClickBlock(player, hand, targetPos, target.hit());
            if (interaction.isCanceled() || interaction.getUseBlock() == Event.Result.DENY
                    || interaction.getUseItem() == Event.Result.DENY || player.isShiftKeyDown() || player.level() != level
                    || !target.isStillPresent(level) || !ItemStack.isSameItemSameTags(player.getItemInHand(hand), anchor.card())) continue;
            if (!level.getBlockState(targetPos).getBlock().isEnabled(level.enabledFeatures())) continue;
            var firstUse = player.getItemInHand(hand).onItemUseFirst(new UseOnContext(player, hand, target.hit()));
            if (firstUse != InteractionResult.PASS) {
                if (firstUse.consumesAction()) applied++;
                continue;
            }
            if (player.level() == level && !player.isShiftKeyDown() && target.isStillPresent(level)
                    && ItemStack.isSameItemSameTags(player.getItemInHand(hand), anchor.card())
                    && MemoryCardArea.useTarget(level, player, hand, target, anchor.card())) applied++;
        }
        var message = applied == 0 ? Component.translatable("extendedae_plus.memory_card_area.no_targets")
                : Component.translatable("extendedae_plus.memory_card_area.applied", applied);
        player.displayClientMessage(message, true);
    }

    private record Anchor(ResourceKey<Level> dimension, BlockPos pos, InteractionHand hand, ItemStack card) {}
}
