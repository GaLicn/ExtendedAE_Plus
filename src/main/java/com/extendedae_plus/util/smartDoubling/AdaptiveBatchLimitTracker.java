package com.extendedae_plus.util.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** 按任务进度对象记录本轮尚未发配的供应器，跨 CPU 调度间隔保留均分份额。 */
public final class AdaptiveBatchLimitTracker {
    private final Map<Object, Set<ICraftingProvider>> rounds = new WeakHashMap<>();
    private final Map<Object, CycleLimit> legacyCycles = new WeakHashMap<>();

    private record CycleLimit(long limit, int successes) {}

    long legacyCycleLimit(Object task, long remaining) {
        var learned = legacyCycles.get(task);
        return learned == null ? remaining : Math.min(remaining, learned.limit());
    }

    /** 旧版回流批次遭拒后减半，在当前上限连续成功十六次后重新探测。 */
    void recordLegacyCycle(Object task, long copies, boolean accepted) {
        var learned = legacyCycles.get(task);
        if (!accepted) {
            if (copies > 1) {
                long reduced = Math.max(1, copies / 2);
                legacyCycles.put(task, new CycleLimit(learned == null ? reduced : Math.min(reduced, learned.limit()), 0));
            }
        } else if (learned != null && copies == learned.limit()) {
            if (learned.successes() < 15) {
                legacyCycles.put(task, new CycleLimit(copies, learned.successes() + 1));
            } else if (copies >= Long.MAX_VALUE / 2) {
                legacyCycles.remove(task);
            } else {
                legacyCycles.put(task, new CycleLimit(copies * 2, 0));
            }
        }
    }

    @Nullable Set<ICraftingProvider> pendingProviders(Object task) {
        return rounds.get(task);
    }

    void rememberProviders(Object task, @Nullable Set<ICraftingProvider> pending) {
        if (pending == null) rounds.remove(task);
        else rounds.put(task, pending);
    }

    /** 一次 CPU 取料期间的候选状态，实际推送前失效。 */
    static final class Candidates {
        final Set<ICraftingProvider> pending = Collections.newSetFromMap(new IdentityHashMap<>());
        private @Nullable Set<ICraftingProvider> excluded;
        private @Nullable ICraftingProvider selectedOnly;

        Candidates(List<ICraftingProvider> registered, IPatternDetails pattern, ICraftingProvider selected) {
            for (var provider : registered) {
                if (provider == selected) {
                    // 当前供应器直接按实际批量报价，仅在重新均分时检查它的单份容量。
                    selectedOnly = provider;
                    pending.add(provider);
                } else if (!pending.contains(provider) && !isExcluded(provider)) {
                    if (canReceiveOne(provider, pattern)) pending.add(provider);
                    else exclude(provider);
                }
            }
        }

        void select(IPatternDetails pattern, ICraftingProvider selected) {
            if (selectedOnly != null && (isExcluded(selectedOnly) || !canReceiveOne(selectedOnly, pattern))) {
                pending.remove(selectedOnly);
                exclude(selectedOnly);
            }
            // 已注册但未通过单份探测的供应器，仍须计入当前批量的均分人数。
            selectedOnly = isExcluded(selected) ? selected : null;
            if (selectedOnly != null) pending.add(selectedOnly);
        }

        private boolean isExcluded(ICraftingProvider provider) {
            return excluded != null && excluded.contains(provider);
        }

        private void exclude(ICraftingProvider provider) {
            if (excluded == null) excluded = Collections.newSetFromMap(new IdentityHashMap<>());
            excluded.add(provider);
        }

        private static boolean canReceiveOne(ICraftingProvider provider, IPatternDetails pattern) {
            return !provider.isBusy() && (!(provider instanceof IMachineBatchProvider machine)
                    || machine.eap$currentBatchCapacity(pattern, 1) != 0);
        }
    }

    void accepted(Object task, ICraftingProvider provider, boolean finished) {
        Set<ICraftingProvider> pending = rounds.get(task);
        if (pending != null) {
            pending.remove(provider);
            if (finished || pending.isEmpty()) rounds.remove(task);
        }
    }
}
