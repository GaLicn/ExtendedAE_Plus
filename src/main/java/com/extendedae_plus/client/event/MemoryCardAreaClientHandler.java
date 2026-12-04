package com.extendedae_plus.client.event;

import appeng.api.implementations.items.IMemoryCard;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.ae.MemoryCardArea;
import com.extendedae_plus.network.MemoryCardAreaC2SPacket;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;

@EventBusSubscriber(modid = ExtendedAEPlus.MODID, value = Dist.CLIENT)
public final class MemoryCardAreaClientHandler {
    private static final double OUTLINE_INFLATE = 0.004;
    private static Anchor anchor;
    private static Preview preview;
    private static boolean useHeld;

    private MemoryCardAreaClientHandler() {
    }

    @SubscribeEvent
    public static void onUse(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        var minecraft = Minecraft.getInstance();
        var hand = getSelectionHand(minecraft);
        if (hand == null && !useHeld) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (useHeld || minecraft.player == null || hand == null) {
            return;
        }
        useHeld = true;
        var card = minecraft.player.getItemInHand(hand);
        if (MemoryCardArea.getSettings(card) == null) {
            minecraft.player.displayClientMessage(Component.translatable("extendedae_plus.memory_card_area.empty"), true);
            return;
        }
        var pos = getPointedBlock(minecraft);
        if (pos == null) {
            return;
        }
        if (!matchesAnchor(minecraft, hand, card)) {
            anchor = new Anchor(minecraft.level, pos, hand, card.copy());
            preview = null;
            PacketDistributor.sendToServer(new MemoryCardAreaC2SPacket(hand, pos, false));
            minecraft.player.displayClientMessage(Component.translatable("extendedae_plus.memory_card_area.anchor"), true);
            return;
        }
        if (!MemoryCardArea.isWithinLimit(anchor.pos(), pos)) {
            minecraft.player.displayClientMessage(Component.translatable("extendedae_plus.memory_card_area.too_large",
                    MemoryCardArea.MAX_EDGE), true);
            return;
        }
        PacketDistributor.sendToServer(new MemoryCardAreaC2SPacket(hand, pos, true));
        anchor = null;
        preview = null;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var minecraft = Minecraft.getInstance();
        if (!minecraft.options.keyUse.isDown()) {
            useHeld = false;
        }
        var hand = getMemoryCardHand(minecraft);
        if (hand == null || minecraft.level == null || minecraft.player == null) {
            anchor = null;
            preview = null;
            return;
        }
        var card = minecraft.player.getItemInHand(hand);
        if (!matchesAnchor(minecraft, hand, card)) {
            anchor = null;
        }
        var settings = MemoryCardArea.getSettings(card);
        var controlDown = isControlDown(minecraft);
        if (!controlDown && anchor == null) {
            if (preview == null || preview.level() != minecraft.level || !preview.settings().equals(settings)) {
                preview = null;
            }
            return;
        }
        if (!controlDown && preview != null && preview.level() == minecraft.level
                && preview.settings().equals(settings)) {
            return;
        }
        var last = getPointedBlock(minecraft);
        if (last == null && anchor != null) {
            last = anchor.pos();
        }
        if (settings == null || last == null) {
            preview = null;
            return;
        }
        var first = anchor == null ? last : anchor.pos();
        if (!MemoryCardArea.isWithinLimit(first, last)) {
            last = first;
        }
        var gameTime = minecraft.level.getGameTime();
        if (preview != null && preview.first().equals(first) && preview.last().equals(last)
                && preview.level() == minecraft.level && preview.settings().equals(settings)
                && gameTime - preview.gameTime() < 5) {
            return;
        }
        var bounds = new AABB(Vec3.atLowerCornerOf(first), Vec3.atLowerCornerOf(last)).expandTowards(1, 1, 1);
        preview = new Preview(minecraft.level, first, last, settings, gameTime, bounds,
                MemoryCardArea.findTargets(minecraft.level, first, last, settings));
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        if (!(event.getItemStack().getItem() instanceof IMemoryCard)) {
            return;
        }
        var tooltip = event.getToolTip();
        if (MemoryCardArea.getSettings(event.getItemStack()) == null) {
            tooltip.add(Component.translatable("extendedae_plus.memory_card_area.tooltip.empty")
                    .withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("extendedae_plus.memory_card_area.tooltip.select")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("extendedae_plus.memory_card_area.tooltip.persist")
                .withStyle(ChatFormatting.GRAY));
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || preview == null) {
            return;
        }
        var minecraft = Minecraft.getInstance();
        var hand = getMemoryCardHand(minecraft);
        if (hand == null || minecraft.player == null || preview.level() != minecraft.level
                || !preview.settings().equals(MemoryCardArea.getSettings(minecraft.player.getItemInHand(hand)))) {
            return;
        }
        var poseStack = event.getPoseStack();
        var camera = event.getCamera().getPosition();
        var buffers = minecraft.renderBuffers().bufferSource();
        var lines = RenderType.lines();
        var consumer = buffers.getBuffer(lines);
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        if (anchor != null) {
            LevelRenderer.renderLineBox(poseStack, consumer, preview.bounds().inflate(OUTLINE_INFLATE * 2),
                    0.35F, 0.72F, 1.0F, 0.65F);
        }
        if (preview.targets().size() <= MemoryCardArea.MAX_TARGETS) {
            for (var target : preview.targets()) {
                var bounds = target.bounds().inflate(OUTLINE_INFLATE);
                LevelRenderer.renderLineBox(poseStack, consumer, bounds, 0.16F, 0.52F, 1.0F, 1.0F);
            }
        }
        poseStack.popPose();
        buffers.endBatch(lines);
    }

    private static boolean matchesAnchor(Minecraft minecraft, InteractionHand hand, ItemStack card) {
        return anchor != null && anchor.level() == minecraft.level && anchor.hand() == hand
                && ItemStack.isSameItemSameComponents(anchor.card(), card);
    }

    @Nullable
    private static BlockPos getPointedBlock(Minecraft minecraft) {
        return minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                ? hit.getBlockPos() : null;
    }

    @Nullable
    private static InteractionHand getSelectionHand(Minecraft minecraft) {
        return isControlDown(minecraft) ? getMemoryCardHand(minecraft) : null;
    }

    private static boolean isControlDown(Minecraft minecraft) {
        var window = minecraft.getWindow().getWindow();
        return InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_CONTROL)
                || InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    @Nullable
    private static InteractionHand getMemoryCardHand(Minecraft minecraft) {
        var player = minecraft.player;
        if (player == null || player.isSpectator() || player.isShiftKeyDown() || minecraft.screen != null) {
            return null;
        }
        var connection = minecraft.getConnection();
        if (connection == null || !NetworkRegistry.hasChannel(connection, MemoryCardAreaC2SPacket.TYPE.id())) {
            return null;
        }
        if (MemoryCardArea.canUseCard(player.getMainHandItem(), InteractionHand.MAIN_HAND)) {
            return InteractionHand.MAIN_HAND;
        }
        return MemoryCardArea.canUseCard(player.getOffhandItem(), InteractionHand.OFF_HAND)
                ? InteractionHand.OFF_HAND : null;
    }

    private record Anchor(ClientLevel level, BlockPos pos, InteractionHand hand, ItemStack card) {
    }

    private record Preview(ClientLevel level, BlockPos first, BlockPos last, MemoryCardArea.CardSettings settings,
            long gameTime, AABB bounds,
            List<MemoryCardArea.Target> targets) {
    }
}
