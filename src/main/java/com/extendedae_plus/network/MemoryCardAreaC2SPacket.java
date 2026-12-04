package com.extendedae_plus.network;

import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.ae.MemoryCardArea;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Map;
import java.util.WeakHashMap;

public record MemoryCardAreaC2SPacket(InteractionHand hand, BlockPos pos, boolean apply) implements CustomPacketPayload {
    public static final Type<MemoryCardAreaC2SPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ExtendedAEPlus.MODID, "memory_card_area"));
    public static final StreamCodec<FriendlyByteBuf, MemoryCardAreaC2SPacket> STREAM_CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeEnum(packet.hand());
                buf.writeBlockPos(packet.pos());
                buf.writeBoolean(packet.apply());
            },
            buf -> new MemoryCardAreaC2SPacket(buf.readEnum(InteractionHand.class), buf.readBlockPos(), buf.readBoolean()));
    private static final Map<ServerPlayer, Anchor> ANCHORS = new WeakHashMap<>();

    @Override
    public Type<MemoryCardAreaC2SPacket> type() {
        return TYPE;
    }

    public static void handle(MemoryCardAreaC2SPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                packet.handleOnServer(player);
            }
        });
    }

    private void handleOnServer(ServerPlayer player) {
        var anchor = ANCHORS.remove(player);
        var level = player.serverLevel();
        var card = player.getItemInHand(hand);
        var settings = MemoryCardArea.getSettings(card);
        if (settings == null || !MemoryCardArea.canUseCard(card, hand) || player.isSpectator() || player.isShiftKeyDown()
                || !MemoryCardArea.isLoaded(level, pos) || !player.canInteractWithBlock(pos, 1.0)) {
            return;
        }
        if (!apply) {
            ANCHORS.put(player, new Anchor(level.dimension(), pos, hand, card.copy()));
            return;
        }
        if (anchor == null || !level.dimension().equals(anchor.dimension()) || hand != anchor.hand()
                || !ItemStack.isSameItemSameComponents(card, anchor.card())) {
            return;
        }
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
            var heldCard = player.getItemInHand(hand);
            if (!ItemStack.isSameItemSameComponents(heldCard, anchor.card())) {
                break;
            }
            var targetPos = target.hit().getBlockPos();
            if (!target.isStillPresent(level) || !level.mayInteract(player, targetPos)) {
                continue;
            }
            var interaction = CommonHooks.onRightClickBlock(player, hand, targetPos, target.hit());
            if (interaction.isCanceled() || interaction.getUseBlock().isFalse() || interaction.getUseItem().isFalse()
                    || player.isShiftKeyDown() || player.level() != level || !target.isStillPresent(level)
                    || !ItemStack.isSameItemSameComponents(player.getItemInHand(hand), anchor.card())) {
                continue;
            }
            var state = level.getBlockState(targetPos);
            if (!state.getBlock().isEnabled(level.enabledFeatures())) {
                continue;
            }
            heldCard = player.getItemInHand(hand);
            var firstUse = heldCard.onItemUseFirst(new UseOnContext(player, hand, target.hit()));
            if (firstUse != InteractionResult.PASS) {
                if (firstUse.consumesAction()) {
                    applied++;
                }
                continue;
            }
            if (player.level() == level && !player.isShiftKeyDown() && target.isStillPresent(level)
                    && ItemStack.isSameItemSameComponents(player.getItemInHand(hand), anchor.card())
                    && level.getBlockState(targetPos).useItemOn(settings.forPaste(player.getItemInHand(hand)),
                            level, player, hand, target.hit()).consumesAction()) {
                applied++;
            }
        }
        var message = applied == 0 ? Component.translatable("extendedae_plus.memory_card_area.no_targets")
                : Component.translatable("extendedae_plus.memory_card_area.applied", applied);
        player.displayClientMessage(message, true);
    }

    private record Anchor(ResourceKey<Level> dimension, BlockPos pos, InteractionHand hand, ItemStack card) {
    }
}
