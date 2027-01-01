package com.extendedae_plus.hooks;

import appeng.block.crafting.CraftingUnitBlock;
import appeng.util.InteractionUtil;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.client.screen.FrequencyInputScreen;
import com.extendedae_plus.content.ae2.TagInventoryMEInterfaceBlockEntity;
import com.extendedae_plus.content.wireless.WirelessTransceiverBlockEntity;
import com.extendedae_plus.util.wireless.WirelessTeamUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.bus.api.EventPriority;
import org.jetbrains.annotations.Nullable;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = ExtendedAEPlus.MODID)
public final class WrenchHook {
    private static final Map<ServerPlayer, WeakReference<WirelessTransceiverBlockEntity>> FREQUENCY_EDIT_TARGETS =
            new WeakHashMap<>();

    private WrenchHook() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerUseBlockEvent(PlayerInteractEvent.RightClickBlock event) {
        // 1.21 NeoForge: 避免依赖 Event.Result，使用 isCanceled() 进行早退检查
        if (event.isCanceled() || event.getUseBlock() == TriState.FALSE || event.getUseItem() == TriState.FALSE) {
            return;
        }
        var player = event.getEntity();
        var level = event.getLevel();
        var hand = event.getHand();
        var hit = event.getHitVec();

        // 仅主手、非旁观者
        if (player.isSpectator() || hand != InteractionHand.MAIN_HAND) {
            return;
        }

        ItemStack stack = player.getItemInHand(hand);
        // 潜行且为扳手：拆解
        if (InteractionUtil.isInAlternateUseMode(player) && InteractionUtil.canWrenchDisassemble(stack)) {
            BlockEntity be = level.getBlockEntity(hit.getBlockPos());
            if (be instanceof WirelessTransceiverBlockEntity te) {
                if (level instanceof ServerLevel serverLevel
                        && !WirelessTeamUtil.canConfigure(serverLevel, te.getBlockPos(), player, te.getPlacerId())) return;
                var pos = hit.getBlockPos();
                BlockState state = level.getBlockState(pos);
                var block = state.getBlock();

                if (!level.isClientSide) {
                    var drops = Block.getDrops(state, (ServerLevel) level, pos, te, player, stack);
                    for (var item : drops) {
                        player.getInventory().placeItemBackInInventory(item);
                    }
                }

                level.playSound(player, hit.getBlockPos(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7F, 1.0F);

                block.playerWillDestroy(level, hit.getBlockPos(), state, player);
                level.removeBlock(hit.getBlockPos(), false);
                block.destroy(level, hit.getBlockPos(), state);

                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            }
            // 普通 BlockEntity 不会被 AE2 的扳手钩子识别，在这里补充标签库存接口的拆除入口。
            else if (be instanceof TagInventoryMEInterfaceBlockEntity) {
                var pos = hit.getBlockPos();
                BlockState state = level.getBlockState(pos);
                var block = state.getBlock();

                if (!level.isClientSide) {
                    var drops = Block.getDrops(state, (ServerLevel) level, pos, be, player, stack);
                    for (var item : drops) {
                        player.getInventory().placeItemBackInInventory(item);
                    }
                }

                level.playSound(player, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7F, 1.0F);
                block.playerWillDestroy(level, pos, state, player);
                level.removeBlock(pos, false);
                block.destroy(level, pos, state);

                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            }
            // AE2 并行处理器系列（CraftingUnitBlock）潜行扳手拆除：直接入背包
            else {
                var pos = hit.getBlockPos();
                BlockState state = level.getBlockState(pos);
                if (state.getBlock() instanceof CraftingUnitBlock) {
                    if (!level.isClientSide) {
                        var drops = Block.getDrops(state, (ServerLevel) level, pos, level.getBlockEntity(pos), player, stack);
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
                        && !WirelessTeamUtil.canConfigure(serverLevel, te.getBlockPos(), player, te.getPlacerId())) return;
                // 仅在服务端切换与同步，避免仅客户端生效导致看起来"无效果"
                if (!level.isClientSide) {
                    boolean newLocked = !te.isLocked();
                    te.setLocked(newLocked);
                    // 同步方块更新到客户端
                    var pos = hit.getBlockPos();
                    BlockState state = level.getBlockState(pos);
                    try {
                        level.sendBlockUpdated(pos, state, state, 3);
                    } catch (Throwable t) {
                        ExtendedAEPlus.LOGGER.debug("sendBlockUpdated failed: {}", t.toString());
                    }
                    // 提示玩家（服务端消息下发到客户端）
                    player.displayClientMessage(Component.translatable(
                            newLocked ? "extendedae_plus.wireless.locked" : "extendedae_plus.wireless.unlocked"
                    ), true);
                    // 轻微反馈音效
                    level.playSound(player, hit.getBlockPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, newLocked ? 0.6F : 0.9F);
                    ExtendedAEPlus.LOGGER.debug("Wrench toggle lock at {} -> {}", pos, newLocked);
                } else {
                    ExtendedAEPlus.LOGGER.debug("Client received wrench toggle intent (no-op on client)");
                }

                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        // 潜行左键触发：打开频率设置GUI
        if (event.isCanceled() || event.getUseBlock() == TriState.FALSE || event.getUseItem() == TriState.FALSE) {
            return;
        }
        
        var player = event.getEntity();
        var level = event.getLevel();
        var pos = event.getPos();
        
        // 非旁观者
        if (player.isSpectator() || event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START
                || !player.canInteractWithBlock(pos, 1.5) || !level.hasChunkAt(pos)) {
            return;
        }
        
        ItemStack stack = player.getMainHandItem();
        
        // 潜行 + 扳手：打开频率输入GUI
        if (InteractionUtil.isInAlternateUseMode(player) && InteractionUtil.canWrenchRotate(stack)) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof WirelessTransceiverBlockEntity te) {
                if (level instanceof ServerLevel serverLevel
                        && !WirelessTeamUtil.canConfigure(serverLevel, te.getBlockPos(), player, te.getPlacerId())) return;
                if (player instanceof ServerPlayer serverPlayer) {
                    FREQUENCY_EDIT_TARGETS.put(serverPlayer, new WeakReference<>(te));
                } else if (level.isClientSide) {
                    // 客户端：打开频率输入GUI
                    FrequencyInputScreen.open(pos, te.getFrequency());
                    ExtendedAEPlus.LOGGER.debug("Opening frequency input GUI for transceiver at {}", pos);
                }
                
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
                || !endpoint.getBlockPos().equals(pos) || !level.hasChunkAt(pos) || !player.canInteractWithBlock(pos, 1.5)
                || level.getBlockEntity(pos) != endpoint || !InteractionUtil.canWrenchRotate(player.getMainHandItem())
                || !WirelessTeamUtil.canConfigure(level, pos, player, endpoint.getPlacerId())) return null;
        return endpoint;
    }

}
