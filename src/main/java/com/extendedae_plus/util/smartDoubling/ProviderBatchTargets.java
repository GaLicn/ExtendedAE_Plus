package com.extendedae_plus.util.smartDoubling;

import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.util.IConfigManager;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.api.config.EAPSettings;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.crafting.ScaledProcessingPattern;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.compat.AdvancedAEScaledPatternBridge;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.pattern.SmartBlockingMatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.ObjLongConsumer;
import java.util.function.Supplier;

public final class ProviderBatchTargets {
    private ProviderBatchTargets() {}

    /** 自定义推送入口可将材料送往远端，仅继承原生入口的供应器可根据相邻库存计算容量。 */
    private static final ClassValue<Class<?>> DISPATCH_OWNER = new ClassValue<>() {
        @Override
        protected Class<?> computeValue(Class<?> type) {
            try {
                return type.getMethod("pushPattern", IPatternDetails.class, KeyCounter[].class).getDeclaringClass();
            } catch (NoSuchMethodException ignored) {
                return Void.class;
            }
        }
    };

    public static boolean usesItemDispatch(Class<?> type, Class<?> providerClass) {
        return type == providerClass || DISPATCH_OWNER.get(type) == providerClass;
    }

    private static final ThreadLocal<Capacity> ACTIVE_CAPACITY = new ThreadLocal<>();

    public static Capacity capacity(BlockEntity provider, IConfigManager settings, ISmartDoublingHolder limits,
            Supplier<Set<Direction>> sides, Function<Direction, PatternProviderTarget> findAdapter,
            boolean blocking, Set<AEKey> blockingInputs, IPatternDetails pattern, long requested) {
        if (requested <= 0) {
            return Capacity.withoutLayout(0);
        }
        if (SmartDoublingMode.get(settings) != SmartDoublingMode.MACHINE_AWARE) {
            return Capacity.withoutLayout(1);
        }
        if (!(provider.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return Capacity.withoutLayout(-1);
        }
        Map<AEKey, Long> perCraft = inputs(pattern);
        if (perCraft == null) {
            return Capacity.withoutLayout(-1);
        }
        int limit = limits.eap$getEffectiveSmartDoublingLimit(pattern);
        if (limit > 0) {
            requested = Math.min(requested, limit);
        }
        long best = 0;
        Candidate candidate = null;
        for (Direction side : sides.get()) {
            var target = Target.find(level, provider.getBlockPos().relative(side), side.getOpposite());
            if (target == null) {
                continue;
            }
            var machine = ICraftingMachine.of(level, target.pos, target.face);
            if (machine != null && machine.acceptsPlans()) {
                // 专用机器按原生契约整批接受或拒绝，其他侧面的物品库存仍需独立计算。
                best = Math.max(best, 1);
                continue;
            }
            var access = target.access(perCraft);
            if (access == null) {
                if (findAdapter.apply(side) != null) {
                    best = Math.max(best, Math.min(1, requested));
                }
                continue;
            }
            if (blocking) {
                var adapter = findAdapter.apply(side);
                if (adapter == null || blocked(adapter, settings, blockingInputs, pattern)) {
                    continue;
                }
            }
            var layout = access.layout(perCraft);
            long capacity = layout.maxCopies(requested);
            if (capacity > 0 && capacity >= best && target.isCurrent()) {
                best = capacity;
                candidate = new Candidate(provider, pattern, target, access, layout);
            }
            if (best == requested) break;
        }
        return new Capacity(best, candidate);
    }

    private record Candidate(BlockEntity provider, IPatternDetails pattern, Target target,
            MachineInputStorage.Access access, MachineInputStorage layout) {}

    public static final class Capacity {
        private final long copies;
        private final @Nullable Candidate candidate;

        private Capacity(long copies, @Nullable Candidate candidate) {
            this.copies = copies;
            this.candidate = candidate;
        }

        public static Capacity withoutLayout(long copies) {
            return new Capacity(copies, null);
        }

        public long copies() {
            return copies;
        }

        /** 仅在 CPU 调用供应器的同步派发期间开放本次容量计算结果。 */
        public boolean dispatch(BooleanSupplier send) {
            if (candidate == null) return send.getAsBoolean();
            var previous = ACTIVE_CAPACITY.get();
            ACTIVE_CAPACITY.set(this);
            try {
                return send.getAsBoolean();
            } finally {
                if (previous == null) ACTIVE_CAPACITY.remove();
                else ACTIVE_CAPACITY.set(previous);
            }
        }
    }

    private static boolean blocked(PatternProviderTarget adapter, IConfigManager settings, Set<AEKey> inputs,
            IPatternDetails pattern) {
        if (settings.getSetting(EAPSettings.ADVANCED_BLOCKING) == YesNo.YES
                && SmartBlockingMatcher.matchesAllInputs(adapter, pattern)) {
            return false;
        }
        return adapter.containsPatternInput(inputs);
    }

    private static @Nullable Map<AEKey, Long> inputs(IPatternDetails pattern) {
        List<GenericStack> sparse;
        if (pattern.getClass() == AEProcessingPattern.class) {
            sparse = ((AEProcessingPattern) pattern).getSparseInputs();
        } else if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE)) {
            sparse = AdvancedAEScaledPatternBridge.singleFaceInputs(pattern);
        } else {
            return null;
        }
        if (sparse == null) return null;
        Map<AEKey, Long> inputs = new LinkedHashMap<>();
        for (var stack : sparse) {
            if (stack == null) {
                continue;
            }
            var key = stack.what();
            if (!(key instanceof AEItemKey || key instanceof AEFluidKey) || stack.amount() <= 0) {
                return null;
            }
            long previous = inputs.getOrDefault(key, 0L);
            if (Long.MAX_VALUE - previous < stack.amount()) {
                return null;
            }
            inputs.put(key, previous + stack.amount());
        }
        return inputs.isEmpty() ? null : inputs;
    }

    static @Nullable Map<AEKey, Long> baseInputs(IPatternDetails pattern) {
        return inputs(basePattern(pattern));
    }

    private static IPatternDetails basePattern(IPatternDetails pattern) {
        return pattern instanceof ScaledProcessingPattern scaled ? scaled.getOriginal() : pattern;
    }

    public static @Nullable Dispatch prepare(BlockEntity provider, IConfigManager settings, Direction side,
            IPatternDetails pattern, KeyCounter[] held) {
        if (SmartDoublingMode.get(settings) != SmartDoublingMode.MACHINE_AWARE) {
            return null;
        }
        long multiplier = pattern instanceof ScaledProcessingPattern scaled ? scaled.getMultiplier() : 1;
        var base = basePattern(pattern);
        Map<AEKey, Long> expected = inputs(base);
        if (expected == null || !(provider.getLevel() instanceof ServerLevel level)) {
            return null;
        }
        Map<AEKey, Long> totals = new LinkedHashMap<>();
        for (var entry : expected.entrySet()) {
            if (entry.getValue() > Long.MAX_VALUE / multiplier) return Dispatch.REJECTED;
            totals.put(entry.getKey(), entry.getValue() * multiplier);
        }
        var target = Target.find(level, provider.getBlockPos().relative(side), side.getOpposite());
        if (target == null) return Dispatch.REJECTED;
        var access = target.access(expected);
        if (access == null) {
            // 同一供应器可同时连接普通库存与 ME 存储。放大批次只派给已核实容量的方向。
            return multiplier > 1 || !target.isCurrent() ? Dispatch.REJECTED : null;
        }
        // 验证 CPU 当前实际预留的材料，覆盖重复输入和较早版本保存的任务。
        Map<AEKey, Long> remaining = new LinkedHashMap<>(totals);
        for (var input : held) {
            for (var entry : input) {
                var key = entry.getKey();
                long amount = entry.getLongValue();
                long needed = remaining.getOrDefault(key, 0L);
                if (amount < 0 || amount > needed) {
                    return Dispatch.REJECTED;
                }
                if (amount == needed) {
                    remaining.remove(key);
                } else {
                    remaining.put(key, needed - amount);
                }
            }
        }
        if (!remaining.isEmpty()) {
            return Dispatch.REJECTED;
        }
        if (!target.isCurrent()) return Dispatch.REJECTED;
        var active = ACTIVE_CAPACITY.get();
        var candidate = active == null ? null : active.candidate;
        var layout = candidate != null && candidate.provider == provider && candidate.pattern == base
                && candidate.target.equals(target) && candidate.access.sameHandlers(access)
                ? candidate.layout : access.layout(expected);
        var dispatch = layout.plan(multiplier, target::isCurrent);
        return target.isCurrent() ? dispatch : Dispatch.REJECTED;
    }

    /** 库存能力可能在机器的写入回调中失效，身份只在本次写入期间有效。 */
    record Target(ServerLevel level, BlockPos pos, Direction face, @Nullable BlockEntity entity, BlockState state) {
        static @Nullable Target find(ServerLevel level, BlockPos pos, Direction face) {
            if (!level.hasChunkAt(pos)) return null;
            var state = level.getBlockState(pos);
            return state.isAir() ? null : new Target(level, pos, face, level.getBlockEntity(pos), state);
        }

        boolean isCurrent() {
            return level.hasChunkAt(pos) && level.getBlockEntity(pos) == entity
                    && (entity == null ? level.getBlockState(pos) == state : !entity.isRemoved());
        }

        @Nullable MachineInputStorage.Access access(Map<AEKey, Long> materials) {
            return isCurrent() ? MachineInputStorage.find(level, pos, face, materials) : null;
        }
    }

    /** 空引用表示使用原生目标，拒绝标记表示本方向无法容纳已预留的批次。 */
    @FunctionalInterface
    public interface Dispatch {
        Dispatch REJECTED = remainder -> { throw new IllegalStateException("Rejected batch"); };

        void commit(ObjLongConsumer<AEKey> remainder);
    }
}
