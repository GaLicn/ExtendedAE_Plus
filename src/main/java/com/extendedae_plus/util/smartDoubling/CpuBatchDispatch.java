package com.extendedae_plus.util.smartDoubling;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import appeng.me.service.CraftingService;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.crafting.ScaledProcessingPattern;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.mixin.ae2.accessor.CraftingProviderListAccessor;
import com.extendedae_plus.util.smartDoubling.AdaptiveBatchLimitTracker.Candidates;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/** 一次 CPU 取料到供应器确认期间的临时状态。额外原料仅在实际发配时扣除。 */
public final class CpuBatchDispatch {
    private final IPatternDetails pattern;
    private final KeyCounter[] singleInputs;
    private final KeyCounter outputs;
    private final KeyCounter containers;
    private final ICraftingInventory inventory;
    private final Object task;
    private final Level level;
    private final Supplier<Map<IPatternDetails, Long>> reservations;
    private final long remaining;
    private final long fixedSize;
    private final boolean feedback;
    private Map<AEKey, Long> amounts;
    private long available;
    private long copies = 1;
    private boolean legacy;
    private @Nullable ProviderBatchTargets.Capacity capacity;
    private @Nullable Candidates candidates;

    private CpuBatchDispatch(IPatternDetails pattern, KeyCounter[] singleInputs, KeyCounter outputs,
            KeyCounter containers, ICraftingInventory inventory, Object task, long remaining, Level level,
            Supplier<Map<IPatternDetails, Long>> reservations, long fixedSize, boolean feedback) {
        this.pattern = pattern;
        this.singleInputs = singleInputs;
        this.outputs = outputs;
        this.containers = containers;
        this.inventory = inventory;
        this.task = task;
        this.level = level;
        this.reservations = reservations;
        this.remaining = remaining;
        this.fixedSize = fixedSize;
        this.feedback = feedback;
    }

    public static <T> @Nullable CpuBatchDispatch start(IPatternDetails pattern, @Nullable KeyCounter[] inputs,
            KeyCounter outputs, KeyCounter containers, ICraftingInventory inventory, Level level,
            Map<IPatternDetails, T> tasks, ToLongFunction<T> progress, @Nullable AEKey finalOutput) {
        if (inputs == null) return null;
        T task = tasks.get(pattern);
        if (task == null) return null;
        long fixedSize = 0;
        if (pattern instanceof ScaledProcessingPattern scaled && scaled.getLegacyBatchSize() > 0) {
            fixedSize = scaled.getLegacyBatchSize();
            pattern = scaled.getOriginal();
        }
        if (!PatternScaler.isProcessingTask(pattern)) return null;
        long remaining = progress.applyAsLong(task);
        if (remaining <= 1 && fixedSize == 0) return null;
        Supplier<Map<IPatternDetails, Long>> reservations = Map::of;
        boolean feedback = PatternScaler.hasInputOutputOverlap(pattern);
        if (feedback) {
            if (!ModConfigs.SMART_SCALING_CYCLE_BATCHING_ENABLE.get()
                    || PatternScaler.hasFinalOutputFeedback(pattern, finalOutput)) return null;
            if (tasks.size() > 1) {
                reservations = () -> {
                    Map<IPatternDetails, Long> reserved = new LinkedHashMap<>();
                    tasks.forEach((details, value) -> reserved.put(details, progress.applyAsLong(value)));
                    return reserved;
                };
            }
        }
        return new CpuBatchDispatch(pattern, inputs, outputs, containers, inventory, task, remaining, level,
                reservations, fixedSize, feedback);
    }

    public boolean select(ICraftingProvider provider, CraftingService service, IEnergyService energy,
            AdaptiveBatchLimitTracker rounds) {
        copies = 1;
        legacy = false;
        capacity = null;
        if (provider instanceof ISmartDoublingHolder holder) {
            var mode = holder.eap$getSmartDoublingMode();
            if (mode == SmartDoublingMode.OFF) return true;
            if (mode == SmartDoublingMode.LEGACY) {
                legacy = true;
                return selectLegacy(holder, provider, service, energy, rounds);
            }
        }
        if (!(provider instanceof IMachineBatchProvider machine)) return true;
        long ceiling = share(provider, service, rounds);
        ceiling = AdaptiveBatchPreparation.representableLimit(pattern, ceiling);
        capacity = machine.eap$quoteBatch(pattern, ceiling);
        long limit = capacity.copies();
        if (limit > 1) copies = Math.min(availableCopies(), limit);
        return limit != 0;
    }

    private boolean selectLegacy(ISmartDoublingHolder holder, ICraftingProvider provider, CraftingService service,
            IEnergyService energy, AdaptiveBatchLimitTracker rounds) {
        if (feedback) {
            long limit = AdaptiveBatchPreparation.representableLimit(pattern, rounds.legacyCycleLimit(task, remaining));
            int local = holder.eap$getEffectiveSmartDoublingLimit(pattern);
            if (local > 0) limit = Math.min(limit, local);
            copies = limit > 1 ? Math.min(limit, availableCopies()) : 1;
        } else {
            int limit = MachineBatchPlans.legacyLimit(holder, pattern);
            long target = fixedSize > 0 ? Math.min(fixedSize, remaining) : remaining;
            if (fixedSize == 0 && limit == 0) {
                target = share(provider, service, rounds);
            }
            copies = AdaptiveBatchPreparation.representableLimit(pattern, target, limit);
            if (copies > 1 && availableCopies() < copies) return false;
        }
        // AE2 遇到供电不足会结束本次供应器遍历。预先跳过无法支付的旧批次，其他供应器仍可接单。
        if (copies <= 1) return true;
        double required = CraftingCpuHelper.calculatePatternPower(singleInputs) * copies;
        return energy.extractAEPower(required, Actionable.SIMULATE, PowerMultiplier.CONFIG) >= required - 0.01;
    }

    private long share(ICraftingProvider selected, CraftingService service, AdaptiveBatchLimitTracker rounds) {
        if (!ModConfigs.PROVIDER_ROUND_ROBIN_ENABLE.get()) return remaining;
        var pending = rounds.pendingProviders(task);
        if (pending == null || !pending.contains(selected)) {
            if (candidates != null && candidates.pending == pending) {
                candidates.select(pattern, selected);
            } else {
                if (!(service.getProviders(pattern) instanceof CraftingProviderListAccessor registered)) {
                    rounds.rememberProviders(task, null);
                    return remaining;
                }
                var providers = registered.eap$getRegisteredProviders();
                if (providers.size() <= 1) {
                    rounds.rememberProviders(task, null);
                    return remaining;
                }
                candidates = new Candidates(providers, pattern, selected);
                pending = candidates.pending;
                rounds.rememberProviders(task, pending);
            }
        }
        return Math.ceilDiv(remaining, Math.max(1, pending.size()));
    }

    private long availableCopies() {
        if (amounts == null) {
            amounts = AdaptiveBatchPreparation.aggregateInputs(singleInputs);
            available = AdaptiveBatchPreparation.availableCopies(pattern, remaining, amounts, inventory, level,
                    reservations.get());
        }
        return available;
    }

    /** 按可支付的完整份数缩批，交由 AE2 按最终批量再次校验和扣费。 */
    public double power(double perCraft, IEnergyService energy) {
        if (!legacy && copies > 1 && perCraft > 0) {
            double requested = perCraft * copies;
            double supplied = energy.extractAEPower(requested, Actionable.SIMULATE, PowerMultiplier.CONFIG);
            if (supplied < requested - 0.01) {
                copies = Math.clamp((long) ((supplied + 0.01) / perCraft), 1, copies);
            }
        }
        return perCraft * copies;
    }

    public boolean push(BiPredicate<IPatternDetails, KeyCounter[]> send) {
        if (copies <= 1) return send(send, pattern, singleInputs);
        var batch = AdaptiveBatchPreparation.reserve(pattern, copies, amounts, singleInputs, outputs, containers,
                inventory, legacy);
        if (batch == null) return false;
        if (!send(send, batch.pattern(), batch.inputs())) {
            // 首份仍由 AE2 持有，拒绝的额外份数必须在尝试下一台供应器前归还。
            amounts.forEach((key, amount) -> inventory.insert(key, amount * (copies - 1), Actionable.MODULATE));
            return false;
        }
        outputs.clear();
        outputs.addAll(batch.outputs());
        containers.clear();
        containers.addAll(batch.containerItems());
        return true;
    }

    private boolean send(BiPredicate<IPatternDetails, KeyCounter[]> dispatch, IPatternDetails details,
            KeyCounter[] inputs) {
        // 供应器实际推送可能改变其他目标的状态，即使推送最终被拒绝。
        candidates = null;
        return capacity == null ? dispatch.test(details, inputs)
                : capacity.dispatch(() -> dispatch.test(details, inputs));
    }

    public long copies() {
        return copies;
    }

    public void recordResult(AdaptiveBatchLimitTracker rounds, ICraftingProvider provider, boolean accepted) {
        if (legacy && feedback) rounds.recordLegacyCycle(task, copies, accepted);
        if (accepted) rounds.accepted(task, provider, copies == remaining);
    }
}
