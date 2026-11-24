package com.extendedae_plus.util.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.crafting.CraftingPlan;
import appeng.me.service.CraftingService;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.mixin.ae2.accessor.CraftingProviderListAccessor;
import net.minecraft.server.level.ServerLevel;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

public final class MachineBatchPlans {
    private MachineBatchPlans() {}

    /** 配方树计算结束后释放计算线程，仅将需要读取机器的收尾步骤交给服务端。 */
    public static FutureTask<ICraftingPlan> calculation(Callable<ICraftingPlan> calculation,
            CraftingService service, ServerLevel level) {
        return new FutureTask<>(calculation) {
            @Override
            protected void set(ICraftingPlan plan) {
                try {
                    if (plan.patternTimes().entrySet().stream().noneMatch(entry -> needsSizing(entry.getKey(), entry.getValue()))) {
                        super.set(plan);
                        return;
                    }
                    level.getServer().execute(() -> finishOnServer(plan));
                } catch (RuntimeException | Error failure) {
                    setException(failure);
                }
            }

            private void finishOnServer(ICraftingPlan plan) {
                if (isCancelled()) return;
                try {
                    super.set(size(plan, service));
                } catch (RuntimeException | Error failure) {
                    setException(failure);
                }
            }
        };
    }

    private static boolean needsSizing(IPatternDetails pattern, long total) {
        return total > 1 && PatternScaler.isProcessingTask(pattern) && !PatternScaler.hasInputOutputOverlap(pattern);
    }

    private static ICraftingPlan size(ICraftingPlan plan, CraftingService service) {
        Map<IPatternDetails, Long> batches = new LinkedHashMap<>();
        for (var entry : plan.patternTimes().entrySet()) {
            IPatternDetails pattern = entry.getKey();
            long total = entry.getValue();
            long copies = needsSizing(pattern, total) ? plannedCopies(service, pattern, total) : 1;
            if (copies <= 1) {
                batches.merge(pattern, total, Math::addExact);
                continue;
            }
            batches.merge(PatternScaler.createScaled(pattern, copies), total / copies, Math::addExact);
            long tail = total % copies;
            if (tail > 0) {
                batches.merge(tail == 1 ? pattern : PatternScaler.createScaled(pattern, tail), 1L, Math::addExact);
            }
        }
        return new CraftingPlan(plan.finalOutput(), plan.bytes(), plan.simulation(), plan.multiplePaths(),
                plan.usedItems(), plan.emittedItems(), plan.missingItems(), batches);
    }

    private static long plannedCopies(CraftingService service, IPatternDetails pattern, long total) {
        long ceiling = AdaptiveBatchPreparation.representableLimit(pattern, total);
        long best = 1;
        int available = 0;
        var providers = service.getProviders(pattern);
        if (providers instanceof CraftingProviderListAccessor registered) {
            providers = registered.eap$getRegisteredProviders();
        }
        Set<ICraftingProvider> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var provider : providers) {
            if (!seen.add(provider) || provider.isBusy()) continue;
            long capacity = provider instanceof IMachineBatchProvider machine
                    ? machine.eap$currentBatchCapacity(pattern, ceiling) : 1;
            if (capacity == 0) continue;
            best = Math.max(best, capacity);
            available++;
        }
        if (available > 1 && ModConfigs.PROVIDER_ROUND_ROBIN_ENABLE.get()) {
            best = Math.min(best, Math.ceilDiv(total, available));
        }
        return best;
    }
}
