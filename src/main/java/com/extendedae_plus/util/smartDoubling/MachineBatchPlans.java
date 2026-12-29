package com.extendedae_plus.util.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.crafting.CraftingPlan;
import appeng.me.service.CraftingService;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.compat.NeoECOAECompat;
import com.extendedae_plus.config.ModConfig;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.mixin.ae2.accessor.CraftingProviderListAccessor;
import com.google.common.collect.ImmutableList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@EventBusSubscriber(modid = ExtendedAEPlus.MODID)
public final class MachineBatchPlans {
    private static final ThreadLocal<ICraftingSimulationRequester> CONFIRM_REQUESTER = new ThreadLocal<>();
    private static final Map<MinecraftServer, ArrayDeque<Preview>> PREVIEWS =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private static final int MAX_PREVIEW_STEPS_PER_TICK = 64;
    private static final long PREVIEW_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(2);

    private MachineBatchPlans() {}

    /** 仅标记确认界面发起的本次计算，保留请求对象及共装模组的调用链。 */
    public static Future<ICraftingPlan> fromConfirmMenu(ICraftingSimulationRequester requester,
            Supplier<Future<ICraftingPlan>> start) {
        var previous = CONFIRM_REQUESTER.get();
        CONFIRM_REQUESTER.set(requester);
        try {
            return start.get();
        } finally {
            if (previous == null) CONFIRM_REQUESTER.remove();
            else CONFIRM_REQUESTER.set(previous);
        }
    }

    /** 配方树计算结束后释放计算线程，仅将需要读取机器的收尾步骤交给服务端。 */
    public static FutureTask<ICraftingPlan> calculation(Callable<ICraftingPlan> calculation,
            CraftingService service, ServerLevel level, ICraftingSimulationRequester requester) {
        boolean estimateAutomatic = CONFIRM_REQUESTER.get() != requester;
        return new Calculation(calculation, service, level.getServer(), estimateAutomatic);
    }

    @SubscribeEvent
    public static void finishPreviews(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var server = event.getServer();
        var queue = PREVIEWS.get(server);
        if (queue == null) return;
        long start = System.nanoTime();
        for (int steps = 0; steps < MAX_PREVIEW_STEPS_PER_TICK && !queue.isEmpty(); steps++) {
            var preview = queue.removeFirst();
            if (!preview.step()) queue.addLast(preview);
            // 单次能力调用不可分割；到达预算后保留下一次探测供后续 tick 执行。
            if (System.nanoTime() - start >= PREVIEW_BUDGET_NANOS) break;
        }
        if (queue.isEmpty()) PREVIEWS.remove(server);
    }

    @SubscribeEvent
    public static void cancelPreviews(ServerStoppedEvent event) {
        var queue = PREVIEWS.remove(event.getServer());
        if (queue != null) queue.forEach(preview -> preview.calculation.cancel(false));
    }

    private static final class Calculation extends FutureTask<ICraftingPlan> {
        private final CraftingService service;
        private final MinecraftServer server;
        private final boolean estimateAutomatic;

        Calculation(Callable<ICraftingPlan> calculation, CraftingService service, MinecraftServer server,
                boolean estimateAutomatic) {
            super(calculation);
            this.service = service;
            this.server = server;
            this.estimateAutomatic = estimateAutomatic;
        }

        @Override
        protected void set(ICraftingPlan plan) {
            try {
                if (!(plan instanceof CraftingPlan)
                        || (ModCheckUtils.isLoaded("neoecoae") && NeoECOAECompat.hasPlanDiagnostics(plan))
                        || plan.patternTimes().entrySet().stream()
                                .noneMatch(entry -> needsSizing(entry.getKey(), entry.getValue()))) {
                    super.set(plan);
                    return;
                }
                server.execute(() -> finishOnServer(plan));
            } catch (RuntimeException | Error failure) {
                setException(failure);
            }
        }

        private void finishOnServer(ICraftingPlan plan) {
            if (isCancelled()) return;
            try {
                if (estimateAutomatic) {
                    PREVIEWS.computeIfAbsent(server, ignored -> new ArrayDeque<>()).addLast(new Preview(this, plan));
                } else {
                    super.set(sizeForConfirmation(plan, service));
                }
            } catch (RuntimeException | Error failure) {
                setException(failure);
            }
        }

        private void complete(ICraftingPlan plan, Map<IPatternDetails, Long> batches) {
            super.set(withBatches(plan, batches));
        }

        private void fail(Throwable failure) {
            setException(failure);
        }
    }

    private static final class Preview {
        private final Calculation calculation;
        private final ICraftingPlan plan;
        private final Iterator<Map.Entry<IPatternDetails, Long>> entries;
        private final Map<IPatternDetails, Long> batches = new LinkedHashMap<>();
        private PatternSizing sizing;
        private Iterator<ICraftingProvider> providers;

        Preview(Calculation calculation, ICraftingPlan plan) {
            this.calculation = calculation;
            this.plan = plan;
            this.entries = plan.patternTimes().entrySet().iterator();
        }

        boolean step() {
            if (calculation.isCancelled()) return true;
            try {
                if (sizing == null) {
                    if (!entries.hasNext()) {
                        calculation.complete(plan, batches);
                        return true;
                    }
                    var entry = entries.next();
                    var pattern = entry.getKey();
                    long total = entry.getValue();
                    if (!needsSizing(pattern, total)) {
                        batches.merge(pattern, total, Math::addExact);
                        return false;
                    }
                    sizing = new PatternSizing(pattern, total, true);
                    // 注册列表可能在两次服务端 tick 之间变更。
                    providers = ImmutableList.copyOf(registeredProviders(calculation.service, pattern)).iterator();
                }
                if (providers.hasNext()) sizing.visit(providers.next());
                if (!providers.hasNext()) {
                    sizing.addGroups(batches);
                    sizing = null;
                    providers = null;
                }
                return false;
            } catch (RuntimeException | Error failure) {
                calculation.fail(failure);
                return true;
            }
        }
    }

    private static boolean needsSizing(IPatternDetails pattern, long total) {
        return total > 1 && PatternScaler.isProcessingTask(pattern) && !PatternScaler.hasInputOutputOverlap(pattern);
    }

    private static ICraftingPlan sizeForConfirmation(ICraftingPlan plan, CraftingService service) {
        Map<IPatternDetails, Long> batches = new LinkedHashMap<>();
        for (var entry : plan.patternTimes().entrySet()) {
            IPatternDetails pattern = entry.getKey();
            long total = entry.getValue();
            if (needsSizing(pattern, total)) {
                var sizing = new PatternSizing(pattern, total, false);
                for (var provider : registeredProviders(service, pattern)) {
                    if (!sizing.visit(provider)) break;
                }
                sizing.addGroups(batches);
            } else {
                batches.merge(pattern, total, Math::addExact);
            }
        }
        return withBatches(plan, batches);
    }

    private static ICraftingPlan withBatches(ICraftingPlan plan, Map<IPatternDetails, Long> batches) {
        if (batches.equals(plan.patternTimes())) return plan;
        return new CraftingPlan(plan.finalOutput(), plan.bytes(), plan.simulation(), plan.multiplePaths(),
                plan.usedItems(), plan.emittedItems(), plan.missingItems(), batches);
    }

    private static Iterable<ICraftingProvider> registeredProviders(CraftingService service, IPatternDetails pattern) {
        var providers = service.getProviders(pattern);
        return providers instanceof CraftingProviderListAccessor registered
                ? registered.eap$getRegisteredProviders() : providers;
    }

    private static final class PatternSizing {
        private final IPatternDetails pattern;
        private final long total;
        private final boolean estimateAutomatic;
        private final Set<ICraftingProvider> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        private long ceiling;
        private long best = 1;
        private int available;
        private int legacyCount;
        private int largestLimit;
        private boolean unlimited;

        PatternSizing(IPatternDetails pattern, long total, boolean estimateAutomatic) {
            this.pattern = pattern;
            this.total = total;
            this.estimateAutomatic = estimateAutomatic;
        }

        boolean visit(ICraftingProvider provider) {
            if (!seen.add(provider)) return true;
            if (provider instanceof ISmartDoublingHolder holder
                    && holder.eap$getSmartDoublingMode() == SmartDoublingMode.LEGACY) {
                legacyCount++;
                int limit = legacyLimit(holder, pattern);
                largestLimit = Math.max(largestLimit, limit);
                unlimited |= limit == 0;
                if (estimateAutomatic && !provider.isBusy()) available++;
                return true;
            }
            if (!estimateAutomatic) return false;
            if (provider.isBusy()) return true;
            long capacity = 1;
            if (provider instanceof IMachineBatchProvider machine) {
                if (ceiling == 0) ceiling = AdaptiveBatchPreparation.representableLimit(pattern, total);
                capacity = machine.eap$currentBatchCapacity(pattern, ceiling);
            }
            if (capacity != 0) {
                best = Math.max(best, capacity);
                available++;
            }
            return true;
        }

        void addGroups(Map<IPatternDetails, Long> batches) {
            boolean roundRobin = ModConfig.INSTANCE.providerRoundRobinEnable;
            if (legacyCount > 0 && legacyCount == seen.size()) {
                long limit = AdaptiveBatchPreparation.representableLimit(pattern, total, unlimited ? 0 : largestLimit);
                if (unlimited && roundRobin && limit >= 1 + (total - 1) / legacyCount) {
                    long count = Math.min(total, legacyCount);
                    long extra = total % count;
                    if (extra > 0) addGroup(batches, pattern, total / count + 1, extra, true);
                    addGroup(batches, pattern, total / count, count - extra, true);
                } else {
                    addFullAndTail(batches, pattern, total, limit, true);
                }
                return;
            }
            long copies = available > 1 && roundRobin ? Math.min(best, 1 + (total - 1) / available) : best;
            addFullAndTail(batches, pattern, total, copies, false);
        }
    }

    /** 旧版普通处理样板优先采用供应器上的限额，只有未设置时才读取全局倍率。 */
    static int legacyLimit(ISmartDoublingHolder holder, IPatternDetails pattern) {
        int local = holder.eap$getEffectiveSmartDoublingLimit(pattern);
        return local > 0 ? local : ModConfig.INSTANCE.smartScalingMaxMultiplier;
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
