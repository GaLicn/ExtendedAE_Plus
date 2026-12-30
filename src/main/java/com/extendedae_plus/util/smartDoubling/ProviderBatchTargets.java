package com.extendedae_plus.util.smartDoubling;

import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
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
import com.extendedae_plus.util.smartDoubling.ProcessingBatchData.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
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
            boolean blocking, Set<AEKey> blockingInputs, IPatternDetails pattern, long requested, boolean retainLayouts) {
        return capacity(provider, settings, limits, sides, findAdapter, blocking, blockingInputs, pattern,
                requested, retainLayouts, null);
    }

    public static Capacity capacity(BlockEntity provider, IConfigManager settings, ISmartDoublingHolder limits,
            Supplier<Set<Direction>> sides, Function<Direction, PatternProviderTarget> findAdapter,
            boolean blocking, Set<AEKey> blockingInputs, IPatternDetails pattern, long requested, boolean retainLayouts,
            @Nullable InputAdapter inputAdapter) {
        if (requested <= 0) {
            return Capacity.withoutLayout(0);
        }
        if (SmartDoublingMode.get(settings) != SmartDoublingMode.MACHINE_AWARE) {
            return Capacity.withoutLayout(1);
        }
        if (!(provider.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return Capacity.withoutLayout(-1);
        }
        var perCraft = inputs(pattern);
        if (perCraft == null && inputAdapter == null) {
            return Capacity.withoutLayout(-1);
        }
        int limit = limits.eap$getEffectiveSmartDoublingLimit(pattern);
        if (limit > 0) {
            requested = Math.min(requested, limit);
        }
        long best = 0;
        Candidate first = null;
        Map<Direction, Candidate> additional = null;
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
            var materials = perCraft;
            if (inputAdapter != null) {
                var plan = inputAdapter.plan(side, null);
                if (plan == null) continue;
                if (plan.transported().isEmpty()) {
                    best = Math.max(best, 1);
                    continue;
                }
                materials = transportedMaterials(plan);
                if (materials == null) continue;
            }
            var access = target.access(materials, () -> findAdapter.apply(side));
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
            var layout = access.layout(materials);
            long capacity = layout.maxCopies(requested, retainLayouts);
            if (capacity > 0 && target.isCurrent()) {
                best = Math.max(best, capacity);
                if (retainLayouts) {
                    var candidate = new Candidate(side, target, access, layout);
                    if (first == null) {
                        first = candidate;
                    } else {
                        if (additional == null) additional = new EnumMap<>(Direction.class);
                        additional.put(side, candidate);
                    }
                }
            }
            if (best == requested) break;
        }
        return first == null ? Capacity.withoutLayout(best) : new Capacity(best, provider, pattern, first, additional);
    }

    private record Candidate(Direction side, Target target,
            MachineInputStorage.Access access, MachineInputStorage layout) {}

    public static final class Capacity {
        private final long copies;
        private final @Nullable BlockEntity provider;
        private final @Nullable IPatternDetails pattern;
        private final @Nullable Candidate first;
        private final @Nullable Map<Direction, Candidate> additional;

        private Capacity(long copies, @Nullable BlockEntity provider, @Nullable IPatternDetails pattern,
                @Nullable Candidate first, @Nullable Map<Direction, Candidate> additional) {
            this.copies = copies;
            this.provider = provider;
            this.pattern = pattern;
            this.first = first;
            this.additional = additional;
        }

        public static Capacity withoutLayout(long copies) {
            return new Capacity(copies, null, null, null, null);
        }

        public long copies() {
            return copies;
        }

        private @Nullable Candidate candidate(BlockEntity provider, IPatternDetails pattern, Direction side) {
            if (first == null || this.provider != provider || this.pattern != pattern) return null;
            if (first.side == side) return first;
            return additional == null ? null : additional.get(side);
        }

        /** 仅在 CPU 调用供应器的同步派发期间开放本次容量计算结果。 */
        public boolean dispatch(BooleanSupplier send) {
            if (first == null) return send.getAsBoolean();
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

    private static @Nullable Materials inputs(IPatternDetails pattern) {
        List<GenericStack> sparse;
        if (pattern.getClass() == AEProcessingPattern.class) {
            sparse = ((AEProcessingPattern) pattern).getSparseInputs();
        } else if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE)) {
            sparse = AdvancedAEScaledPatternBridge.singleFaceInputs(pattern);
        } else {
            return null;
        }
        if (sparse == null) return null;
        var data = ProcessingBatchData.cached(pattern);
        return data == null ? ProcessingBatchData.collectMaterials(sparse) : data.materials;
    }

    static @Nullable Materials baseInputs(IPatternDetails pattern) {
        return inputs(basePattern(pattern));
    }

    private static IPatternDetails basePattern(IPatternDetails pattern) {
        return pattern instanceof ScaledProcessingPattern scaled ? scaled.getOriginal() : pattern;
    }

    public static @Nullable Dispatch prepare(BlockEntity provider, IConfigManager settings, Direction side,
            IPatternDetails pattern, KeyCounter[] held, PatternProviderTarget adapter) {
        return prepare(provider, settings, side, pattern, held, adapter, null);
    }

    public static @Nullable Dispatch prepare(BlockEntity provider, IConfigManager settings, Direction side,
            IPatternDetails pattern, KeyCounter[] held, PatternProviderTarget adapter, @Nullable InputAdapter inputAdapter) {
        if (SmartDoublingMode.get(settings) != SmartDoublingMode.MACHINE_AWARE) {
            return null;
        }
        if (inputAdapter != null && provider.getLevel() instanceof ServerLevel level) {
            return prepareAdaptedInputs(provider, level, side, held, adapter, inputAdapter);
        }
        long multiplier = pattern instanceof ScaledProcessingPattern scaled ? scaled.getMultiplier() : 1;
        var base = basePattern(pattern);
        var expected = inputs(base);
        if (expected == null || !(provider.getLevel() instanceof ServerLevel level)) {
            return null;
        }
        Map<AEKey, Long> remaining = new LinkedHashMap<>();
        for (var entry : expected.amounts().entrySet()) {
            if (entry.getValue() > Long.MAX_VALUE / multiplier) return Dispatch.REJECTED;
            remaining.put(entry.getKey(), entry.getValue() * multiplier);
        }
        var target = Target.find(level, provider.getBlockPos().relative(side), side.getOpposite());
        if (target == null) return Dispatch.REJECTED;
        var access = target.access(expected, () -> adapter);
        if (access == null) {
            // 同一供应器可同时连接普通库存与 ME 存储。放大批次只派给已核实容量的方向。
            return multiplier > 1 || !target.isCurrent() ? Dispatch.REJECTED : null;
        }
        // 验证 CPU 当前实际预留的材料，覆盖重复输入和较早版本保存的任务。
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
        var candidate = active == null ? null : active.candidate(provider, base, side);
        var layout = candidate != null && candidate.target.equals(target) && candidate.access.sameHandlers(access)
                ? candidate.layout : access.layout(expected);
        var dispatch = layout.plan(multiplier, target::isCurrent);
        return target.isCurrent() ? dispatch : Dispatch.REJECTED;
    }

    /** 单份容量计划和实际持有材料计划均由同一适配器生成。 */
    public interface InputAdapter {
        /**
         * held 为 null 时查询单份输入，否则验证当前 CPU 持有的完整批次。
         * 返回 null 表示该方向无法满足输入条件。
         */
        @Nullable ActualInputPlan plan(Direction side, @Nullable KeyCounter[] held);

        /** 供应器接管全部运输输入后，结算保留输入。 */
        void accepted(ActualInputPlan plan);
    }

    private static @Nullable Dispatch prepareAdaptedInputs(BlockEntity provider, ServerLevel level, Direction side,
            KeyCounter[] held, PatternProviderTarget adapter, InputAdapter inputAdapter) {
        var plan = inputAdapter.plan(side, held);
        if (plan == null || !plan.matchesHeld(held)) return Dispatch.REJECTED;
        var target = Target.find(level, provider.getBlockPos().relative(side), side.getOpposite());
        if (target == null || !target.isCurrent()) return Dispatch.REJECTED;

        var unit = inputAdapter.plan(side, null);
        Dispatch dispatch = Dispatch.EMPTY;
        if (!plan.transported().isEmpty()) {
            var materials = transportedMaterials(plan);
            if (materials == null) return Dispatch.REJECTED;
            var access = target.access(materials, () -> adapter);
            if (access == null) {
                // 未核实容量的库存仅允许原生单份输入，特殊输入不能交由原生入口重复运输。
                return unit != null && unit.transported().equals(plan.transported())
                        && plan.retained().isEmpty() && plan.required().isEmpty() ? null : Dispatch.REJECTED;
            }
            dispatch = access.layout(materials).plan(1, target::isCurrent);
            if (dispatch == Dispatch.REJECTED || !target.isCurrent()) return Dispatch.REJECTED;
        }

        var write = dispatch;
        var transportUnit = unit == null ? plan.transported() : unit.transported();
        return new Dispatch() {
            @Override
            public void commit(ObjLongConsumer<AEKey> remainder) {
                write.commit(remainder);
                inputAdapter.accepted(plan);
            }

            @Override
            public @Nullable PendingMachineBatch pendingBatch(IPatternDetails pattern) {
                return PendingMachineBatch.ofTransported(transportUnit);
            }
        };
    }

    private static @Nullable Materials transportedMaterials(ActualInputPlan plan) {
        for (var key : plan.transported().keySet()) {
            if (!ProcessingBatchData.supports(key)) return null;
        }
        return Materials.of(plan.transported());
    }

    /**
     * 根据调用方已经确定的实际材料数量，为当前相邻库存规划一次普通输入写入。
     *
     * <p>该入口只处理普通库存的容量规划与写入，不解释配置型、非消耗型或其他特殊输入的批次语义。
     * 调用方必须在调用前完成这些输入的适配。返回 {@code null} 表示目标未公开可核实的普通库存，
     * 应继续由原生供应器路径处理。</p>
     */
    public static @Nullable Dispatch prepareActualInputs(BlockEntity provider, IConfigManager settings,
            Direction side, Map<AEKey, Long> actual, PatternProviderTarget adapter) {
        if (actual == null || actual.isEmpty()) {
            return Dispatch.REJECTED;
        }
        try {
            return prepareActualInputs(provider, settings, side, ActualInputPlan.transportOnly(actual), adapter);
        } catch (IllegalArgumentException | ArithmeticException invalidPlan) {
            return Dispatch.REJECTED;
        }
    }

    /**
     * 根据适配器生成的实际输入计划规划普通库存写入。
     *
     * <p>主线仅处理计划中的普通运输输入。保留输入和存在性输入由创建计划的适配器在机器专用路径中处理，
     * 因此主线不需要识别具体机器、物品或配置槽。</p>
     */
    public static @Nullable Dispatch prepareActualInputs(BlockEntity provider, IConfigManager settings,
            Direction side, ActualInputPlan plan, PatternProviderTarget adapter) {
        if (SmartDoublingMode.get(settings) != SmartDoublingMode.MACHINE_AWARE
                || !(provider.getLevel() instanceof ServerLevel level)) {
            return null;
        }
        if (plan == null) {
            return Dispatch.REJECTED;
        }
        if (plan.transported().isEmpty()) {
            return Dispatch.EMPTY;
        }

        Map<AEKey, Long> amounts = new LinkedHashMap<>();
        for (var entry : plan.transported().entrySet()) {
            AEKey key = entry.getKey();
            Long amount = entry.getValue();
            if (key == null || amount == null || amount <= 0 || !ProcessingBatchData.supports(key)) {
                return Dispatch.REJECTED;
            }
            amounts.put(key, amount);
        }

        var materials = Materials.of(amounts);
        var target = Target.find(level, provider.getBlockPos().relative(side), side.getOpposite());
        if (target == null) {
            return Dispatch.REJECTED;
        }

        var access = target.access(materials, () -> adapter);
        if (access == null) {
            return target.isCurrent() ? null : Dispatch.REJECTED;
        }

        var dispatch = access.layout(materials).partialPlan(target::isCurrent);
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

        @Nullable MachineInputStorage.Access access(Materials materials, Supplier<PatternProviderTarget> adapter) {
            return isCurrent() ? MachineInputStorage.find(this, materials, adapter) : null;
        }
    }

    /** 空引用表示使用原生目标，拒绝标记表示本方向无法容纳已预留的批次。 */
    @FunctionalInterface
    public interface Dispatch {
        Dispatch EMPTY = remainder -> {};
        Dispatch REJECTED = remainder -> { throw new IllegalStateException("Rejected batch"); };

        void commit(ObjLongConsumer<AEKey> remainder);

        default @Nullable PendingMachineBatch pendingBatch(IPatternDetails pattern) {
            return PendingMachineBatch.of(pattern);
        }
    }

    /** 记录一次输入计划提交后的实际余量，供调用方执行退款或更新待派队列。 */
    public record DispatchResult(Map<AEKey, Long> requested, Map<AEKey, Long> remainder) {
        public static DispatchResult execute(Dispatch dispatch, Map<AEKey, Long> requested) {
            if (dispatch == null || dispatch == Dispatch.REJECTED) {
                throw new IllegalArgumentException("Cannot execute a rejected dispatch");
            }
            Map<AEKey, Long> remaining = new LinkedHashMap<>();
            dispatch.commit((key, amount) -> {
                if (key == null || amount <= 0) return;
                remaining.merge(key, amount, Math::addExact);
            });
            return new DispatchResult(Map.copyOf(requested), Map.copyOf(remaining));
        }

        public long accepted(AEKey key) {
            long total = requested.getOrDefault(key, 0L);
            return Math.max(0, total - remainder.getOrDefault(key, 0L));
        }

        public long acceptedCopies(Map<AEKey, Long> perBatch) {
            long copies = Long.MAX_VALUE;
            for (var entry : perBatch.entrySet()) {
                long amount = entry.getValue();
                if (amount <= 0) return 0;
                copies = Math.min(copies, accepted(entry.getKey()) / amount);
            }
            return copies == Long.MAX_VALUE ? 0 : copies;
        }
    }
}
