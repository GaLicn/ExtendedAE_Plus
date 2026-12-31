package com.extendedae_plus.network.provider;

import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.networking.IGrid;
import appeng.api.util.IConfigManager;
import appeng.api.util.IConfigurableObject;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import com.extendedae_plus.api.advancedBlocking.IAdvancedBlocking;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.compat.AdvancedAEPatternProviderCompat;
import com.extendedae_plus.content.controller.NetworkPatternControllerBlockEntity;
import com.extendedae_plus.util.ModCheckUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * C2S：全网批量切换样板供应器的三种模式：
 * - 阻挡模式（AE2 内置 BLOCKING_MODE 设置）
 * - 高级阻挡模式（IAdvancedBlocking mixin）
 * - 智能翻倍模式（ISmartDoublingHolder mixin）
 *
 * 负载为三个操作码（各1字节），分别对应：blocking、advancedBlocking、smartDoubling。
 */
public class GlobalToggleProviderModesC2SPacket {
    public enum Op {
        NOOP((byte) 0),
        SET_TRUE((byte) 1),
        SET_FALSE((byte) 2),
        TOGGLE((byte) 3),
        TOGGLE_DOUBLING_MODE((byte) 6);
        public final byte id;
        Op(byte id) { this.id = id; }
        public static Op byId(byte id) {
            return switch (id) {
                case 1 -> SET_TRUE;
                case 2 -> SET_FALSE;
                case 3 -> TOGGLE;
                case 6 -> TOGGLE_DOUBLING_MODE;
                default -> NOOP;
            };
        }
    }

    private final Op opBlocking;
    private final Op opAdvancedBlocking;
    private final Op opSmartDoubling;
    private final BlockPos controllerPos;

    public GlobalToggleProviderModesC2SPacket(Op opBlocking, Op opAdvancedBlocking, Op opSmartDoubling, BlockPos controllerPos) {
        this.opBlocking = opBlocking;
        this.opAdvancedBlocking = opAdvancedBlocking;
        this.opSmartDoubling = opSmartDoubling;
        this.controllerPos = controllerPos;
    }

    public static void encode(GlobalToggleProviderModesC2SPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.opBlocking.id);
        buf.writeByte(msg.opAdvancedBlocking.id);
        buf.writeByte(msg.opSmartDoubling.id);
        buf.writeBlockPos(msg.controllerPos);
    }

    public static GlobalToggleProviderModesC2SPacket decode(FriendlyByteBuf buf) {
        Op b = Op.byId(buf.readByte());
        Op ab = Op.byId(buf.readByte());
        Op sd = Op.byId(buf.readByte());
        BlockPos pos = buf.readBlockPos();
        return new GlobalToggleProviderModesC2SPacket(b, ab, sd, pos);
    }

    public static void handle(GlobalToggleProviderModesC2SPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        var ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player != null) {
                msg.handleOnServer(player);
            }
        });
        ctx.setPacketHandled(true);
    }

    public void handleOnServer(ServerPlayer player) {
        // 从控制方块实体的 AE2 节点确定 AE 网络上下文
        var level = player.serverLevel();
        var be = level.getBlockEntity(controllerPos);
        if (!(be instanceof NetworkPatternControllerBlockEntity controller)) return;
        var node = controller.getGridNode(null);
        if (node == null) return;
        IGrid grid = node.getGrid();
        if (grid == null) return;

        int affected = applyToAllProviders(grid, this);
        player.displayClientMessage(
                Component.translatable("extendedae_plus.chat.pattern_provider.global_toggle_applied", affected), true);
    }

    private static int applyToAllProviders(IGrid grid, GlobalToggleProviderModesC2SPacket message) {
        int affected = 0;
        for (var provider : providers(grid).values()) {
            if (message.applyTo(provider)) {
                affected++;
            }
        }
        return affected;
    }

    static Map<ISmartDoublingHolder, Provider> providers(IGrid grid) {
        Map<ISmartDoublingHolder, Provider> providers = new IdentityHashMap<>();
        // AE2 按节点宿主的具体类建立索引，包括供应器方块、面板和第三方实现。
        for (var machineClass : grid.getMachineClasses()) {
            if (!PatternContainer.class.isAssignableFrom(machineClass)) continue;
            for (var machine : grid.getMachines(machineClass)) {
                var provider = fromMachine(machine);
                if (provider != null) {
                    providers.putIfAbsent(provider.logic, provider);
                }
            }
        }
        return providers;
    }

    private static @Nullable Provider fromMachine(Object machine) {
        if (machine instanceof PatternProviderLogicHost host && host.getLogic() instanceof ISmartDoublingHolder logic) {
            return new Provider(logic, host.getConfigManager(), host::saveChanges);
        }
        if (machine instanceof PatternContainer container && machine instanceof IConfigurableObject host
                && ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE)) {
            var logic = AdvancedAEPatternProviderCompat.getBatchLimits(container);
            if (logic != null) {
                return new Provider(logic, host.getConfigManager(), () -> {
                    if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE)) {
                        AdvancedAEPatternProviderCompat.saveChanges(container);
                    }
                });
            }
        }
        return null;
    }

    record Provider(ISmartDoublingHolder logic, IConfigManager settings, Runnable saveChanges) {}

    private boolean applyTo(Provider provider) {
        boolean changed = false;
        var settings = provider.settings;
        if (opBlocking != Op.NOOP && settings.hasSetting(Settings.BLOCKING_MODE)) {
            boolean current = settings.getSetting(Settings.BLOCKING_MODE) == YesNo.YES;
            boolean target = computeTarget(current, opBlocking);
            if (current != target) {
                settings.putSetting(Settings.BLOCKING_MODE, target ? YesNo.YES : YesNo.NO);
                changed = true;
            }
        }
        if (opAdvancedBlocking != Op.NOOP && provider.logic instanceof IAdvancedBlocking advanced) {
            boolean current = advanced.eap$getAdvancedBlocking();
            boolean target = computeTarget(current, opAdvancedBlocking);
            if (current != target) {
                advanced.eap$setAdvancedBlocking(target);
                changed = true;
            }
        }
        if (opSmartDoubling != Op.NOOP) {
            var current = provider.logic.eap$getSmartDoublingMode();
            var target = switch (opSmartDoubling) {
                case TOGGLE_DOUBLING_MODE -> switch (current) {
                    case OFF -> SmartDoublingMode.OFF;
                    case LEGACY -> SmartDoublingMode.MACHINE_AWARE;
                    case MACHINE_AWARE -> SmartDoublingMode.LEGACY;
                };
                default -> computeTarget(current != SmartDoublingMode.OFF, opSmartDoubling)
                        ? SmartDoublingMode.MACHINE_AWARE : SmartDoublingMode.OFF;
            };
            if (current != target) {
                provider.logic.eap$setSmartDoublingMode(target);
                changed = true;
            }
        }
        if (changed) {
            provider.saveChanges.run();
        }
        return changed;
    }

    private static boolean computeTarget(boolean current, Op op) {
        return switch (op) {
            case SET_TRUE -> true;
            case SET_FALSE -> false;
            case TOGGLE -> !current;
            case NOOP, TOGGLE_DOUBLING_MODE -> current;
        };
    }
}
