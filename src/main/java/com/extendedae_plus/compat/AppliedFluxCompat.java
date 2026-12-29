package com.extendedae_plus.compat;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageHelper;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.extendedae_plus.api.bridge.MirrorPatternProviderMasterBridge;
import com.extendedae_plus.content.ae2.MirrorPatternProviderBlockEntity;
import com.extendedae_plus.mixin.appflux.EnergyHandlerAccessor;
import com.glodblock.github.appflux.common.AFItemAndBlock;
import com.glodblock.github.appflux.common.me.energy.EnergyHandler;
import com.glodblock.github.appflux.common.me.key.FluxKey;
import com.glodblock.github.appflux.common.me.key.type.EnergyType;
import com.glodblock.github.appflux.common.me.service.IEnergyDistributor;
import com.glodblock.github.appflux.util.AFUtil;
import com.glodblock.github.appflux.util.helpers.INeighborListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.util.NonNullConsumer;

import java.util.function.Consumer;

/**
 * Applied Flux 能量存储兼容层。
 *
 * <p>AppFlux 是可选模组，调用方必须先确认 AppFlux 已加载，再进入本兼容类。</p>
 */
public final class AppliedFluxCompat {
    private AppliedFluxCompat() {
    }

    public static boolean hasInductionCard(MirrorPatternProviderMasterBridge master) {
        return master.eap$hasMirrorUpgrade(AFItemAndBlock.INDUCTION_CARD);
    }

    public static Consumer<MirrorPatternProviderMasterBridge> createMirrorEnergyDistributor(
            MirrorPatternProviderBlockEntity mirror) {
        var logic = mirror.getLogic();
        final EnergyHandler.SendAction[] actions;
        try {
            // AppFlux adds this field at runtime; resolve it once per mirror, never in the tick loop.
            var field = PatternProviderLogic.class.getDeclaredField("af_$actions");
            field.setAccessible(true);
            actions = (EnergyHandler.SendAction[]) field.get(logic);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot access Applied Flux pattern provider recipients", e);
        }
        var targets = new EnergyTarget[6];
        for (var side : Direction.values()) {
            targets[side.get3DDataValue()] = new EnergyTarget(mirror.getBlockPos().relative(side), side, actions);
        }
        return master -> {
            if (master == null) {
                for (var target : targets) {
                    target.clear();
                }
                return;
            }
            for (var target : targets) {
                target.refresh(mirror, (INeighborListener) logic, actions);
            }
            ((IEnergyDistributor) logic).distribute();
        };
    }

    private static final class EnergyTarget {
        private final BlockPos pos;
        private final Direction side;
        private final NonNullConsumer<LazyOptional<Object>> invalidator;
        private BlockEntity receiver;
        private IGrid ownGrid;
        private IGrid targetGrid;
        private boolean eligible;
        private LazyOptional<?>[] capabilities = new LazyOptional<?>[0];
        private boolean[] present = new boolean[0];

        private EnergyTarget(BlockPos pos, Direction side, EnergyHandler.SendAction[] actions) {
            this.pos = pos;
            this.side = side;
            // Another face may invalidate this capability during the same distribute() call.
            this.invalidator = ignored -> actions[side.get3DDataValue()] = null;
        }

        private void clear() {
            for (var capability : this.capabilities) {
                if (capability != null) {
                    capability.<Object>cast().removeListener(this.invalidator);
                }
            }
            if (this.capabilities.length != 0) {
                this.capabilities = new LazyOptional<?>[0];
                this.present = new boolean[0];
            }
            this.receiver = null;
            this.ownGrid = null;
            this.targetGrid = null;
            this.eligible = false;
        }

        private void refresh(MirrorPatternProviderBlockEntity mirror, INeighborListener listener,
                EnergyHandler.SendAction[] actions) {
            var level = mirror.getLevel();
            var target = level.hasChunkAt(this.pos) ? level.getBlockEntity(this.pos) : null;
            if (target != null && target.isRemoved()) {
                target = null;
            }
            var face = this.side.getOpposite();
            var grid = mirror.getMainNode().getGrid();
            var adjacentGrid = target == null ? null : AFUtil.getGrid(target, face);
            boolean canReceive = target != null && adjacentGrid != grid && AFUtil.isWhiteListTE(target, face);
            var handlers = EnergyHandlerAccessor.eap$getHandlers();
            int count = handlers.size() + 1;
            boolean changed = target != this.receiver || grid != this.ownGrid || adjacentGrid != this.targetGrid
                    || canReceive != this.eligible || this.capabilities.length != count;
            if (changed) {
                this.clear();
                this.receiver = target;
                this.ownGrid = grid;
                this.targetGrid = adjacentGrid;
                this.eligible = canReceive;
                this.capabilities = new LazyOptional<?>[count];
                this.present = new boolean[count];
            }
            if (canReceive) {
                for (int i = 0; i < count; i++) {
                    if (this.present[i] && this.capabilities[i].isPresent()) {
                        continue;
                    }
                    // Absent capabilities must be retried: empty optionals cannot signal their replacement.
                    var capability = i < handlers.size() ? handlers.get(i).getLeft() : ForgeCapabilities.ENERGY;
                    LazyOptional<Object> current = target.getCapability(capability, face).cast();
                    boolean available = current.isPresent();
                    changed |= this.present[i] || available;
                    this.capabilities[i] = current;
                    this.present[i] = available;
                    if (available) {
                        current.addListener(this.invalidator);
                    }
                }
            }
            if (changed) {
                listener.onChange(this.side);
            }
            if (!canReceive) {
                // AppFlux otherwise performs an unchecked block lookup when rebuilding a null action.
                actions[this.side.get3DDataValue()] = EnergyHandler.SendAction.NOOP;
            }
        }
    }

    /**
     * 尝试从 ME 网络中提取 FE，并将 FE 转换为实体加速器所需的 AE 数量。
     *
     * <p>先模拟提取，确认数量足够后才实际扣除，避免能源不足时部分扣除。
     * 1 AE 按 2 FE 换算，需求量向上取整。</p>
     */
    public static boolean tryExtractFE(
            IEnergyService energyService,
            MEStorage storage,
            double requiredPower,
            IActionSource source
    ) {
        if (energyService == null || storage == null || requiredPower <= 0) {
            return false;
        }

        long feRequired = toFE(requiredPower);
        if (feRequired <= 0) {
            return false;
        }

        try {
            FluxKey key = FluxKey.of(EnergyType.FE);
            long simulated = StorageHelper.poweredExtraction(
                    energyService,
                    storage,
                    key,
                    feRequired,
                    source,
                    Actionable.SIMULATE
            );
            if (simulated < feRequired) {
                return false;
            }

            long extracted = StorageHelper.poweredExtraction(
                    energyService,
                    storage,
                    key,
                    feRequired,
                    source,
                    Actionable.MODULATE
            );
            return extracted >= feRequired;
        } catch (Throwable ignored) {
            // AppFlux API 发生变化或未完整加载时，交由 AE 能量路径处理。
            return false;
        }
    }

    private static long toFE(double requiredPower) {
        double requiredFE = Math.ceil(requiredPower * 2.0D);
        if (!Double.isFinite(requiredFE) || requiredFE > Long.MAX_VALUE) {
            return 0;
        }
        return (long) requiredFE;
    }
}
