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

/** 按任务进度对象记录本轮尚未发配的供应器，跨 CPU 调度间隔保留均分份额。 */
public final class AdaptiveBatchLimitTracker {
    private final Map<Object, Set<ICraftingProvider>> rounds = new WeakHashMap<>();

    long share(Object task, IPatternDetails pattern, ICraftingProvider selected, long remaining, CraftingService service) {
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
                        || machine.eap$currentBatchCapacity(pattern, 1) != 0))) {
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
