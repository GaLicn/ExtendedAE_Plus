package com.extendedae_plus.util.smartDoubling;

import appeng.api.AECapabilities;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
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
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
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

    public static long capacity(BlockEntity provider, IConfigManager settings, ISmartDoublingHolder limits,
            Supplier<Set<Direction>> sides, Function<Direction, PatternProviderTarget> findAdapter,
            boolean blocking, Set<AEKey> blockingInputs, IPatternDetails pattern, long requested) {
        if (requested <= 0) {
            return 0;
        }
        if (SmartDoublingMode.get(settings) != SmartDoublingMode.MACHINE_AWARE) {
            return 1;
        }
        if (!(provider.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return -1;
        }
        Map<AEItemKey, Long> perCraft = inputs(pattern);
        if (perCraft == null) {
            return -1;
        }
        int limit = limits.eap$getEffectiveSmartDoublingLimit(pattern);
        if (limit > 0) {
            requested = Math.min(requested, limit);
        }
        long best = -1;
        for (Direction side : sides.get()) {
            var target = provider.getBlockPos().relative(side);
            if (!level.hasChunkAt(target)) {
                continue;
            }
            Direction face = side.getOpposite();
            var machine = ICraftingMachine.of(level, target, face);
            if (machine != null && machine.acceptsPlans()) {
                // 专用机器按原生契约整批接受或拒绝，其他侧面的物品库存仍需独立计算。
                best = Math.max(best, 1);
                continue;
            }
            var handler = itemHandler(level, target, face);
            if (handler == null) {
                if (findAdapter.apply(side) != null) {
                    best = Math.max(best, Math.min(1, requested));
                }
                continue;
            }
            if (blocking) {
                var adapter = findAdapter.apply(side);
                if (adapter == null || blocked(adapter, settings, blockingInputs, pattern)) {
                    best = Math.max(0, best);
                    continue;
                }
            }
            best = Math.max(best, ItemBatchLayout.maxCopies(handler, perCraft, requested));
            if (best == requested) break;
        }
        return best;
    }

    private static boolean blocked(PatternProviderTarget adapter, IConfigManager settings, Set<AEKey> inputs,
            IPatternDetails pattern) {
        if (settings.getSetting(EAPSettings.ADVANCED_BLOCKING) == YesNo.YES
                && SmartBlockingMatcher.matchesAllInputs(adapter, pattern)) {
            return false;
        }
        return adapter.containsPatternInput(inputs);
    }

    private static @Nullable IItemHandler itemHandler(ServerLevel level, BlockPos target, Direction face) {
        // AE2 和 AdvancedAE 均优先选用 ME 存储接口。此类目标只公开总量，不能按旁路物品库存分配。
        if (level.getCapability(AECapabilities.ME_STORAGE, target, face) != null) {
            return null;
        }
        return level.getCapability(Capabilities.ItemHandler.BLOCK, target, face);
    }

    private static @Nullable Map<AEItemKey, Long> inputs(IPatternDetails pattern) {
        List<GenericStack> sparse;
        if (pattern.getClass() == AEProcessingPattern.class) {
            sparse = ((AEProcessingPattern) pattern).getSparseInputs();
        } else if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE)) {
            sparse = AdvancedAEScaledPatternBridge.singleFaceInputs(pattern);
        } else {
            return null;
        }
        if (sparse == null) return null;
        Map<AEItemKey, Long> inputs = new LinkedHashMap<>();
        for (var stack : sparse) {
            if (stack == null) {
                continue;
            }
            if (!(stack.what() instanceof AEItemKey key) || stack.amount() <= 0) {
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

    public static @Nullable Dispatch prepare(BlockEntity provider, IConfigManager settings, Direction side,
            IPatternDetails pattern, KeyCounter[] held) {
        if (SmartDoublingMode.get(settings) != SmartDoublingMode.MACHINE_AWARE) {
            return null;
        }
        IPatternDetails base = pattern;
        long multiplier = 1;
        if (pattern instanceof ScaledProcessingPattern scaled) {
            multiplier = scaled.getMultiplier();
            base = scaled.getOriginal();
        }
        Map<AEItemKey, Long> expected = inputs(base);
        if (expected == null || !(provider.getLevel() instanceof ServerLevel level)) {
            return null;
        }
        var handler = itemHandler(level, provider.getBlockPos().relative(side), side.getOpposite());
        if (handler == null) {
            // 多面供应器可能同时连接透明物品库存和 ME 存储。只有可验证的物品面可接收放大的批次。
            return multiplier > 1 ? Dispatch.REJECTED : null;
        }
        Map<AEItemKey, Long> totals = new LinkedHashMap<>();
        for (var entry : expected.entrySet()) {
            if (entry.getValue() > Long.MAX_VALUE / multiplier) {
                return Dispatch.REJECTED;
            }
            totals.put(entry.getKey(), entry.getValue() * multiplier);
        }
        // 验证 CPU 当前实际预留的材料，覆盖重复输入和较早版本保存的任务。
        Map<AEItemKey, Long> remaining = new LinkedHashMap<>(totals);
        for (var input : held) {
            for (var entry : input) {
                if (!(entry.getKey() instanceof AEItemKey key)) {
                    return Dispatch.REJECTED;
                }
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
        var layout = ItemBatchLayout.plan(handler, totals);
        return layout == null ? Dispatch.REJECTED : new Dispatch(handler, layout);
    }

    /** 空引用表示使用原生目标，拒绝标记表示本方向无法容纳已预留的批次。 */
    public record Dispatch(IItemHandler handler, ItemBatchLayout layout) {
        public static final Dispatch REJECTED = new Dispatch(null, null);
    }
}
