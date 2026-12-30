package com.extendedae_plus.hooks;

import appeng.block.crafting.CraftingUnitBlock;
import appeng.util.InteractionUtil;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.client.screen.FrequencyInputScreen;
import com.extendedae_plus.content.wireless.WirelessTransceiverBlockEntity;
import com.extendedae_plus.util.wireless.WirelessTeamUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

@Mod.EventBusSubscriber(modid = ExtendedAEPlus.MODID)
public final class WrenchHook {
    private static final Map<ServerPlayer, WeakReference<WirelessTransceiverBlockEntity>> FREQUENCY_EDIT_TARGETS =
            new WeakHashMap<>();

    private WrenchHook() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerUseBlockEvent(PlayerInteractEvent.RightClickBlock event) {
        if (event.getUseBlock() == Event.Result.DENY || event.getUseItem() == Event.Result.DENY) {
            return;
        }
        var player = event.getEntity();
        var level = event.getLevel();
        var hand = event.getHand();
        var hit = event.getHitVec();

        // 仅主手、非旁观者
        if (player.isSpectator() || hand != InteractionHand.MAIN_HAND
                || !level.hasChunkAt(hit.getBlockPos()) || !player.canReach(hit.getBlockPos(), 1.5)) {
            return;
        }

        ItemStack stack = player.getItemInHand(hand);
        // 潜行且为扳手：拆解
        if (InteractionUtil.isInAlternateUseMode(player) && InteractionUtil.canWrenchDisassemble(stack)) {
            BlockEntity be = level.getBlockEntity(hit.getBlockPos());
            if (be instanceof WirelessTransceiverBlockEntity te) {
                var pos = hit.getBlockPos();
                if (level instanceof ServerLevel serverLevel
                        && !WirelessTeamUtil.canConfigure(serverLevel, pos, player, te.getPlacerId())) return;
                BlockState state = level.getBlockState(pos);
                var block = state.getBlock();

                if (level instanceof ServerLevel serverLevel) {
                    var drops = Block.getDrops(state, serverLevel, pos, te, player, stack);
                    for (var item : drops) {
                        player.getInventory().placeItemBackInInventory(item);
                    }
                    level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7F, 1.0F);
                    block.playerWillDestroy(level, pos, state, player);
                    level.removeBlock(pos, false);
                    block.destroy(level, pos, state);
                }

                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            }
            // AE2 并行处理器系列（CraftingUnitBlock）潜行扳手拆除：直接入背包
            else {
                var pos = hit.getBlockPos();
                BlockState state = level.getBlockState(pos);
                if (state.getBlock() instanceof CraftingUnitBlock) {
                    if (level instanceof ServerLevel serverLevel) {
                        var drops = Block.getDrops(state, serverLevel, pos, level.getBlockEntity(pos), player, stack);
                        for (var item : drops) {
                            player.getInventory().placeItemBackInInventory(item);
                        }
                    }

                    level.playSound(player, hit.getBlockPos(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7F, 1.0F);

                    state.getBlock().playerWillDestroy(level, pos, state, player);
                    level.removeBlock(pos, false);
                    state.getBlock().destroy(level, pos, state);

                    event.setCanceled(true);
                    event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
                }
            }
        } else if (!InteractionUtil.isInAlternateUseMode(player) && InteractionUtil.canWrenchRotate(stack)) {
            // 未潜行 + 扳手：切换锁定状态
            BlockEntity be = level.getBlockEntity(hit.getBlockPos());
            if (be instanceof WirelessTransceiverBlockEntity te) {
                if (level instanceof ServerLevel serverLevel
                        && !WirelessTeamUtil.canConfigure(serverLevel, hit.getBlockPos(), player, te.getPlacerId())) return;
                if (!level.isClientSide) {
                    boolean newLocked = !te.isLocked();
                    te.setLocked(newLocked);
                    String translationKey = newLocked ? "extendedae_plus.chat.wireless_transceiver.locked_status"
                            : "extendedae_plus.chat.wireless_transceiver.unlocked_status";
                    player.displayClientMessage(Component.translatable(translationKey), true);
                    level.playSound(null, hit.getBlockPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F,
                            newLocked ? 0.6F : 0.9F);
                }

                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        var player = event.getEntity();
        var level = event.getLevel();
        var pos = event.getPos();

        if (player.isSpectator() || event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START
                || event.getResult() == Event.Result.DENY || event.getUseBlock() == Event.Result.DENY
                || event.getUseItem() == Event.Result.DENY || !player.canReach(pos, 1.5) || !level.hasChunkAt(pos)) {
            return;
        }

        ItemStack stack = player.getMainHandItem();
        // 潜行 + 扳手 + 无线收发器：打开频率输入界面
        if (InteractionUtil.isInAlternateUseMode(player) && InteractionUtil.canWrenchRotate(stack)) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof WirelessTransceiverBlockEntity te) {
                if (player instanceof ServerPlayer serverPlayer) {
                    var serverLevel = serverPlayer.serverLevel();
                    if (!WirelessTeamUtil.canConfigure(serverLevel, pos, player, te.getPlacerId())) return;
                    FREQUENCY_EDIT_TARGETS.put(serverPlayer, new WeakReference<>(te));
                } else if (level.isClientSide) {
                    openFrequencyInputScreen(pos, te.getFrequency());
                }
                // 轻微反馈音效
                level.playSound(player, pos, SoundEvents.UI_BUTTON_CLICK.get(), SoundSource.BLOCKS, 0.5F, 1.0F);

                event.setCanceled(true);
            }
        }
    }

    /** 频率输入框仅可提交到服务端扳手交互记录的设备。 */
    public static @Nullable WirelessTransceiverBlockEntity takeFrequencyEditTarget(ServerPlayer player, BlockPos pos) {
        var reference = FREQUENCY_EDIT_TARGETS.remove(player);
        var endpoint = reference == null ? null : reference.get();
        var level = player.serverLevel();
        if (endpoint == null || endpoint.isEndpointRemoved() || endpoint.getServerLevel() != level
                || !endpoint.getBlockPos().equals(pos) || !level.hasChunkAt(pos) || !player.canReach(pos, 1.5)
                || level.getBlockEntity(pos) != endpoint || !InteractionUtil.canWrenchRotate(player.getMainHandItem())
                || !WirelessTeamUtil.canConfigure(level, pos, player, endpoint.getPlacerId())) return null;
        return endpoint;
    }

    @OnlyIn(Dist.CLIENT)
    private static void openFrequencyInputScreen(BlockPos pos, long currentFrequency) {
        Minecraft.getInstance().setScreen(new FrequencyInputScreen(pos, currentFrequency));
    }
}
