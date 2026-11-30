package com.extendedae_plus.util.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.me.service.CraftingService;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.mixin.ae2.accessor.CraftingProviderListAccessor;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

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

    long share(Object task, IPatternDetails pattern, ICraftingProvider selected, long remaining, CraftingService service,
            Predicate<IMachineBatchProvider> canReceiveOne) {
        if (!ModConfigs.PROVIDER_ROUND_ROBIN_ENABLE.get()) return remaining;
        Set<ICraftingProvider> pending = rounds.get(task);
        if (pending == null || !pending.contains(selected)) {
            if (!(service.getProviders(pattern) instanceof CraftingProviderListAccessor registered)
                    || registered.eap$getRegisteredProviders().size() <= 1) {
                rounds.remove(task);
                return remaining;
            }
            pending = Collections.newSetFromMap(new IdentityHashMap<>());
            for (var provider : registered.eap$getRegisteredProviders()) {
                if (provider == selected || (!provider.isBusy() && (!(provider instanceof IMachineBatchProvider machine)
                        || canReceiveOne.test(machine)))) {
                    pending.add(provider);
                }
            }
            rounds.put(task, pending);
        }
        return Math.ceilDiv(remaining, Math.max(1, pending.size()));
    }

    void accepted(Object task, ICraftingProvider provider, boolean finished) {
        Set<ICraftingProvider> pending = rounds.get(task);
        if (pending != null) {
            pending.remove(provider);
            if (finished || pending.isEmpty()) rounds.remove(task);
        }
    }
}
