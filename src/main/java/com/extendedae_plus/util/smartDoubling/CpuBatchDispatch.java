package com.extendedae_plus.util.smartDoubling;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ICraftingInventory;
import appeng.me.service.CraftingService;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.config.ModConfigs;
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
    private Map<AEKey, Long> amounts;
    private long available;
    private long copies = 1;

    private CpuBatchDispatch(IPatternDetails pattern, KeyCounter[] singleInputs, KeyCounter outputs,
            KeyCounter containers, ICraftingInventory inventory, Object task, long remaining, Level level,
            Supplier<Map<IPatternDetails, Long>> reservations) {
        this.pattern = pattern;
        this.singleInputs = singleInputs;
        this.outputs = outputs;
        this.containers = containers;
        this.inventory = inventory;
        this.task = task;
        this.level = level;
        this.reservations = reservations;
        this.remaining = remaining;
    }

    public static <T> @Nullable CpuBatchDispatch start(IPatternDetails pattern, @Nullable KeyCounter[] inputs,
            KeyCounter outputs, KeyCounter containers, ICraftingInventory inventory, Level level,
            Map<IPatternDetails, T> tasks, ToLongFunction<T> progress, @Nullable AEKey finalOutput) {
        if (inputs == null || !PatternScaler.isProcessingTask(pattern)) return null;
        T task = tasks.get(pattern);
        if (task == null) return null;
        long remaining = progress.applyAsLong(task);
        if (remaining <= 1) return null;
        Supplier<Map<IPatternDetails, Long>> reservations = Map::of;
        if (PatternScaler.hasInputOutputOverlap(pattern)) {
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
        return new CpuBatchDispatch(pattern, inputs, outputs, containers, inventory, task, remaining, level, reservations);
    }

    public boolean select(ICraftingProvider provider, CraftingService service, AdaptiveBatchLimitTracker rounds) {
        if (!(provider instanceof IMachineBatchProvider machine)) {
            copies = 1;
            return true;
        }
        long ceiling = rounds.share(task, pattern, provider, remaining, service);
        long capacity = machine.eap$currentBatchCapacity(pattern, ceiling);
        copies = 1;
        if (capacity > 1) {
            if (amounts == null) {
                amounts = AdaptiveBatchPreparation.aggregateInputs(singleInputs);
                long limit = AdaptiveBatchPreparation.representableLimit(pattern, remaining);
                available = AdaptiveBatchPreparation.availableCopies(pattern, limit, amounts, inventory, level, reservations.get());
            }
            copies = Math.min(available, capacity);
        }
        return capacity != 0;
    }

    /** 按可支付的完整份数缩批，交由 AE2 按最终批量再次校验和扣费。 */
    public double power(double perCraft, IEnergyService energy) {
        if (copies > 1 && perCraft > 0) {
            double requested = perCraft * copies;
            double supplied = energy.extractAEPower(requested, Actionable.SIMULATE, PowerMultiplier.CONFIG);
            if (supplied < requested - 0.01) {
                copies = Math.clamp((long) ((supplied + 0.01) / perCraft), 1, copies);
            }
        }
        return perCraft * copies;
    }

    public boolean push(BiPredicate<IPatternDetails, KeyCounter[]> send) {
        if (copies <= 1) return send.test(pattern, singleInputs);
        var batch = AdaptiveBatchPreparation.reserve(pattern, copies, amounts, singleInputs, outputs, containers, inventory);
        if (batch == null) return false;
        if (!send.test(batch.pattern(), batch.inputs())) {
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

    public long copies() {
        return copies;
    }

    public void accepted(AdaptiveBatchLimitTracker rounds, ICraftingProvider provider) {
        rounds.accepted(task, provider, copies == remaining);
    }
}
