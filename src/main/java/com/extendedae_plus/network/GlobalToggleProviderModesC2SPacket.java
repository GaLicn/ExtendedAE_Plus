package com.extendedae_plus.network;

import appeng.api.config.Setting;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.networking.IGrid;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.util.IConfigManager;
import appeng.api.util.IConfigurableObject;
import appeng.helpers.patternprovider.PatternContainer;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.api.config.EAPSettings;
import com.extendedae_plus.api.config.SmartDoublingMode;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * C2S 包：全局批量切换样板供应器的三种模式
 *  - 普通阻挡模式（AE2 原生 BLOCKING_MODE）
 *  - 高级阻挡模式
 *  - 智能翻倍模式
 * <p>
 * 包体包含三个操作码（每个 1 byte）以及控制器方块位置，用于定位所属 ME 网络。
 */
public class GlobalToggleProviderModesC2SPacket implements CustomPacketPayload {

    public static final Type<GlobalToggleProviderModesC2SPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ExtendedAEPlus.MODID, "global_toggle_provider_modes"));

    public static final StreamCodec<FriendlyByteBuf, GlobalToggleProviderModesC2SPacket> STREAM_CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeByte(packet.blockingModeOperation.id);
                buf.writeByte(packet.advancedBlockingOperation.id);
                buf.writeByte(packet.smartDoublingOperation.id);
                buf.writeBlockPos(packet.controllerBlockPos);
            },
            buf -> new GlobalToggleProviderModesC2SPacket(
                    Operation.byId(buf.readByte()),
                    Operation.byId(buf.readByte()),
                    Operation.byId(buf.readByte()),
                    buf.readBlockPos())
    );

    private final Operation blockingModeOperation;
    private final Operation advancedBlockingOperation;
    private final Operation smartDoublingOperation;

    /**
     * 发起请求的玩家的控制器位置，用于获取对应的 IGrid
     */
    private final BlockPos controllerBlockPos;

    public GlobalToggleProviderModesC2SPacket(Operation blockingModeOperation,
                                              Operation advancedBlockingOperation,
                                              Operation smartDoublingOperation,
                                              BlockPos controllerBlockPos) {
        this.blockingModeOperation = blockingModeOperation;
        this.advancedBlockingOperation = advancedBlockingOperation;
        this.smartDoublingOperation = smartDoublingOperation;
        this.controllerBlockPos = controllerBlockPos;
    }

    public static void handle(final GlobalToggleProviderModesC2SPacket message, final IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                message.handleOnServer(player);
            }
        });
    }

    public void handleOnServer(ServerPlayer player) {
        var level = player.serverLevel();
        var blockEntity = level.getBlockEntity(controllerBlockPos);

        if (!(blockEntity instanceof IInWorldGridNodeHost gridNodeHost)) return;

        var gridNode = gridNodeHost.getGridNode(null);
        if (gridNode == null) return;

        IGrid grid = gridNode.getGrid();
        if (grid == null) return;

        int affectedCount = applyToAllPatternProviders(grid, this);
        player.displayClientMessage(
                Component.translatable("extendedae_plus.message.global_toggle_applied", affectedCount),
                true);
    }

    private static int applyToAllPatternProviders(IGrid grid, GlobalToggleProviderModesC2SPacket message) {
        Set<IConfigManager> handled = Collections.newSetFromMap(new IdentityHashMap<>());
        int affected = 0;
        // AE2 按节点宿主的具体类建索引，按实现接口筛选可覆盖方块、面板和第三方供应器。
        for (var machineClass : grid.getMachineClasses()) {
            if (!PatternContainer.class.isAssignableFrom(machineClass)
                    || !IConfigurableObject.class.isAssignableFrom(machineClass)) {
                continue;
            }
            for (var machine : grid.getMachines(machineClass)) {
                var manager = ((IConfigurableObject) machine).getConfigManager();
                if (handled.add(manager) && message.applyTo(manager)) {
                    affected++;
                }
            }
        }
        return affected;
    }

    private boolean applyTo(IConfigManager manager) {
        boolean changed = applySwitch(manager, Settings.BLOCKING_MODE, blockingModeOperation);
        changed |= applySwitch(manager, EAPSettings.ADVANCED_BLOCKING, advancedBlockingOperation);
        if (smartDoublingOperation != Operation.NOOP && manager.hasSetting(EAPSettings.SMART_DOUBLING)) {
            var current = SmartDoublingMode.get(manager);
            var next = switch (smartDoublingOperation) {
                case TOGGLE_DOUBLING_MODE -> switch (current) {
                    case OFF -> SmartDoublingMode.OFF;
                    case LEGACY -> SmartDoublingMode.MACHINE_AWARE;
                    case MACHINE_AWARE -> SmartDoublingMode.LEGACY;
                };
                default -> calculateTargetState(current != SmartDoublingMode.OFF, smartDoublingOperation)
                        ? SmartDoublingMode.MACHINE_AWARE : SmartDoublingMode.OFF;
            };
            if (current != next) {
                SmartDoublingMode.set(manager, next);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean applySwitch(IConfigManager manager, Setting<YesNo> setting, Operation operation) {
        if (operation == Operation.NOOP || !manager.hasSetting(setting)) {
            return false;
        }
        var current = manager.getSetting(setting);
        var next = calculateTargetState(current == YesNo.YES, operation) ? YesNo.YES : YesNo.NO;
        if (current == next) {
            return false;
        }
        manager.putSetting(setting, next);
        return true;
    }

    private static boolean calculateTargetState(boolean currentValue, Operation operation) {
        return switch (operation) {
            case SET_TRUE -> true;
            case SET_FALSE -> false;
            case TOGGLE -> !currentValue;
            case NOOP, TOGGLE_DOUBLING_MODE -> currentValue;
        };
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /**
     * 操作类型枚举（对应客户端发来的 1 byte）
     */
    public enum Operation {
        NOOP((byte) 0),      // 不执行任何操作
        SET_TRUE((byte) 1),  // 强制开启
        SET_FALSE((byte) 2), // 强制关闭
        TOGGLE((byte) 3),    // 切换当前状态
        TOGGLE_DOUBLING_MODE((byte) 6);

        public final byte id;

        Operation(byte id) {
            this.id = id;
        }

        static Operation byId(byte id) {
            return switch (id) {
                case 1 -> SET_TRUE;
                case 2 -> SET_FALSE;
                case 3 -> TOGGLE;
                case 6 -> TOGGLE_DOUBLING_MODE;
                default -> NOOP;
            };
        }
    }
}
