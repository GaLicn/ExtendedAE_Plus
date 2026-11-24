package com.extendedae_plus.util.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.crafting.CraftingPlan;
import appeng.me.service.CraftingService;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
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
            if (needsSizing(pattern, total)) {
                addProcessingBatches(batches, service, pattern, total);
            } else {
                batches.merge(pattern, total, Math::addExact);
            }
        }
        return new CraftingPlan(plan.finalOutput(), plan.bytes(), plan.simulation(), plan.multiplePaths(),
                plan.usedItems(), plan.emittedItems(), plan.missingItems(), batches);
    }

    private static void addProcessingBatches(Map<IPatternDetails, Long> batches, CraftingService service,
            IPatternDetails pattern, long total) {
        long ceiling = AdaptiveBatchPreparation.representableLimit(pattern, total);
        long best = 1;
        int available = 0;
        int legacyCount = 0;
        int largestLimit = 0;
        boolean unlimited = false;
        var providers = service.getProviders(pattern);
        if (providers instanceof CraftingProviderListAccessor registered) {
            providers = registered.eap$getRegisteredProviders();
        }
        Set<ICraftingProvider> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var provider : providers) {
            if (!seen.add(provider)) continue;
            if (provider instanceof ISmartDoublingHolder holder
                    && holder.eap$getSmartDoublingMode() == SmartDoublingMode.LEGACY) {
                legacyCount++;
                int limit = legacyLimit(holder, pattern);
                largestLimit = Math.max(largestLimit, limit);
                unlimited |= limit == 0;
                if (!provider.isBusy()) available++;
                continue;
            }
            if (provider.isBusy()) continue;
            long capacity = provider instanceof IMachineBatchProvider machine
                    ? machine.eap$currentBatchCapacity(pattern, ceiling) : 1;
            if (capacity == 0) continue;
            best = Math.max(best, capacity);
            available++;
        }
        boolean roundRobin = ModConfigs.PROVIDER_ROUND_ROBIN_ENABLE.get();
        if (legacyCount > 0 && legacyCount == seen.size()) {
            long limit = AdaptiveBatchPreparation.representableLimit(pattern, total, unlimited ? 0 : largestLimit);
            if (unlimited && roundRobin && limit >= Math.ceilDiv(total, legacyCount)) {
                long count = Math.min(total, legacyCount);
                long extra = total % count;
                if (extra > 0) addGroup(batches, pattern, total / count + 1, extra, true);
                addGroup(batches, pattern, total / count, count - extra, true);
            } else {
                addFullAndTail(batches, pattern, total, limit, true);
            }
            return;
        }
        if (available > 1 && roundRobin) {
            best = Math.min(best, Math.ceilDiv(total, available));
        }
        addFullAndTail(batches, pattern, total, best, false);
    }

    /** 旧版普通处理样板优先采用供应器上的限额，只有未设置时才读取全局倍率。 */
    static int legacyLimit(ISmartDoublingHolder holder, IPatternDetails pattern) {
        int local = holder.eap$getEffectiveSmartDoublingLimit(pattern);
        return local > 0 ? local : ModConfigs.SMART_SCALING_MAX_MULTIPLIER.get();
    }

    private static void addFullAndTail(Map<IPatternDetails, Long> batches, IPatternDetails pattern, long total,
            long copies, boolean legacy) {
        addGroup(batches, pattern, copies, total / copies, legacy);
        long tail = total % copies;
        if (tail > 0) addGroup(batches, pattern, tail, 1, legacy);
    }

    private static void addGroup(Map<IPatternDetails, Long> batches, IPatternDetails pattern, long size,
            long count, boolean legacy) {
        IPatternDetails group = pattern;
        if (legacy) group = PatternScaler.legacyBatch(pattern, size, size);
        else if (size > 1) group = PatternScaler.createScaled(pattern, size);
        batches.merge(group, count, Math::addExact);
    }
}
