package com.extendedae_plus.util.smartDoubling;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.util.smartDoubling.AdaptiveBatchInventoryCache.InputTemplate;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** 根据 CPU 实际取得的一份材料，计算可预留的完整份数。 */
public final class AdaptiveBatchPreparation {
    private AdaptiveBatchPreparation() {}

    static long availableCopies(IPatternDetails pattern, long limit, Map<AEKey, Long> perCraftInputs,
            ICraftingInventory inventory, Level level, Supplier<Map<IPatternDetails, Long>> taskCrafts) {
        if (perCraftInputs.isEmpty()) return 1;
        return availableCrafts(pattern, limit, perCraftInputs, taskCrafts, inventory, level);
    }

    /** 首份材料已被提取，追加份数仅使用扣除其他任务预留量后的库存。 */
    public static long availableCrafts(IPatternDetails pattern, long limit, Map<AEKey, Long> perCraftInputs,
            Map<IPatternDetails, Long> taskCrafts, ICraftingInventory inventory, Level level) {
        return availableCrafts(pattern, limit, perCraftInputs, () -> taskCrafts, inventory, level);
    }

    private static long availableCrafts(IPatternDetails pattern, long limit, Map<AEKey, Long> perCraftInputs,
            Supplier<Map<IPatternDetails, Long>> taskCrafts, ICraftingInventory inventory, Level level) {
        if (limit <= 1) return 1;
        AdaptiveBatchInventoryCache inventoryCache = new AdaptiveBatchInventoryCache(inventory, level);
        long multiplier = limitBatchByInventory(limit, inventoryCache, perCraftInputs, Map.of());
        if (multiplier <= 1) return 1;
        var remainingTasks = taskCrafts.get();
        if (remainingTasks.size() > 1) {
            Map<AEKey, Long> reservedInputs = collectOtherTaskInputs(
                    remainingTasks, pattern, inventoryCache);
            if (!reservedInputs.isEmpty()) {
                multiplier = limitBatchByInventory(multiplier, inventoryCache, perCraftInputs, reservedInputs);
            }
        }
        return multiplier;
    }

    static @Nullable PreparedBatch reserve(IPatternDetails pattern, long multiplier,
            Map<AEKey, Long> perCraftInputs, KeyCounter[] oneCraftInputs, KeyCounter expectedOutputs,
            KeyCounter expectedContainerItems, ICraftingInventory inventory, boolean legacy) {
        KeyCounter[] scaledInputs;
        KeyCounter scaledOutputs;
        KeyCounter scaledContainerItems;
        try {
            scaledInputs = scaleInputs(oneCraftInputs, multiplier);
            scaledOutputs = scaleCounter(expectedOutputs, multiplier);
            scaledContainerItems = scaleCounter(expectedContainerItems, multiplier);
        } catch (ArithmeticException overflow) {
            return null;
        }

        IPatternDetails scaledPattern = legacy ? PatternScaler.legacyBatch(pattern, multiplier, multiplier)
                : PatternScaler.createScaled(pattern, multiplier);
        if (scaledPattern == null || !reserveAdditionalInputs(inventory, perCraftInputs, multiplier - 1L)) {
            return null;
        }

        return new PreparedBatch(scaledPattern, scaledInputs, scaledOutputs, scaledContainerItems, multiplier);
    }

    public static long representableLimit(IPatternDetails pattern, long remainingCrafts) {
        int configuredLimit = ModConfigs.SMART_SCALING_MAX_MULTIPLIER.get();
        return representableLimit(pattern, remainingCrafts, configuredLimit);
    }

    static long representableLimit(IPatternDetails pattern, long remainingCrafts, int configuredLimit) {
        long limit = configuredLimit > 0 ? Math.min(remainingCrafts, configuredLimit) : remainingCrafts;
        var data = ProcessingBatchData.cached(pattern);
        long max = data == null ? calculateRepresentableLimit(pattern) : data.maxMultiplier;
        return Math.max(1L, Math.min(limit, max));
    }

    static long calculateRepresentableLimit(IPatternDetails pattern) {
        long limit = Long.MAX_VALUE;
        for (var input : pattern.getInputs()) {
            if (input == null || input.getMultiplier() <= 0L) {
                continue;
            }
            var possibleInputs = input.getPossibleInputs();
            if (possibleInputs == null) {
                continue;
            }
            for (var possible : possibleInputs) {
                if (possible == null || possible.amount() <= 0L) {
                    continue;
                }
                limit = Math.min(limit, Long.MAX_VALUE / possible.amount() / input.getMultiplier());
            }
        }

        for (var output : pattern.getOutputs()) {
            if (output != null && output.amount() > 0L) {
                limit = Math.min(limit, Long.MAX_VALUE / output.amount());
            }
        }
        return limit;
    }

    private static long limitBatchByInventory(long initialLimit, AdaptiveBatchInventoryCache inventoryCache,
            Map<AEKey, Long> perCraftInputs, Map<AEKey, Long> reservedInputs) {
        long limit = initialLimit;
        if (limit <= 1L) {
            return 1L;
        }

        for (var entry : perCraftInputs.entrySet()) {
            long available = inventoryCache.getAvailableAmount(entry.getKey());
            available = Math.max(0L, available - reservedInputs.getOrDefault(entry.getKey(), 0L));
            long additionalCopies = available / entry.getValue();
            long maxFromKey = additionalCopies >= limit - 1L ? limit : additionalCopies + 1L;
            limit = Math.min(limit, maxFromKey);
            if (limit <= 1L) {
                return 1L;
            }
        }
        return Math.max(1L, limit);
    }

    private static Map<AEKey, Long> collectOtherTaskInputs(Map<IPatternDetails, Long> taskCrafts,
            IPatternDetails activePattern, AdaptiveBatchInventoryCache inventoryCache) {
        Map<AEKey, Long> reserved = new LinkedHashMap<>();
        for (var task : taskCrafts.entrySet()) {
            if (task.getKey() == activePattern || task.getValue() <= 0L) {
                continue;
            }

            for (var input : task.getKey().getInputs()) {
                if (input == null || input.getMultiplier() <= 0L) {
                    continue;
                }

                long remainingOperations = saturatingMultiply(input.getMultiplier(), task.getValue());
                for (InputTemplate template : inventoryCache.getValidTemplates(input)) {
                    if (remainingOperations <= 0L || template.amount() <= 0L) {
                        break;
                    }

                    long alreadyReserved = reserved.getOrDefault(template.key(), 0L);
                    long available = inventoryCache.getAvailableAmount(template.key());
                    long availableForTask = Math.max(0L, available - alreadyReserved);
                    long operations = Math.min(remainingOperations, availableForTask / template.amount());
                    if (operations <= 0L) {
                        continue;
                    }

                    long amount = operations * template.amount();
                    reserved.merge(template.key(), amount, AdaptiveBatchPreparation::saturatingAdd);
                    remainingOperations -= operations;
                }
            }
        }
        return reserved;
    }

    static Map<AEKey, Long> aggregateInputs(KeyCounter[] inputHolder) {
        Map<AEKey, Long> result = new LinkedHashMap<>();
        try {
            for (var counter : inputHolder) {
                if (counter == null) continue;
                for (var entry : counter) {
                    if (entry.getKey() != null && entry.getLongValue() > 0L) {
                        result.merge(entry.getKey(), entry.getLongValue(), Math::addExact);
                    }
                }
            }
        } catch (ArithmeticException overflow) {
            return Map.of();
        }
        return result;
    }

    /** 复制经槽位、材料键及数量核实的单份线性输入。 */
    public static @Nullable KeyCounter[] copyLinearInputs(IPatternDetails pattern, KeyCounter[] singleInputs,
            long copies) {
        var expected = pattern.getInputs();
        if (expected.length != singleInputs.length || expected.length == 0) return null;
        try {
            for (int i = 0; i < expected.length; i++) {
                var options = expected[i].getPossibleInputs();
                if (options.length != 1 || singleInputs[i] == null) return null;
                var entries = singleInputs[i].iterator();
                if (!entries.hasNext()) return null;
                var entry = entries.next();
                if (entries.hasNext() || !options[0].what().equals(entry.getKey())
                        || options[0].amount() <= 0 || expected[i].getMultiplier() <= 0
                        || entry.getLongValue() != Math.multiplyExact(options[0].amount(), expected[i].getMultiplier())) {
                    return null;
                }
            }
            return scaleInputs(singleInputs, copies);
        } catch (ArithmeticException overflow) {
            return null;
        }
    }

    private static KeyCounter[] scaleInputs(KeyCounter[] inputHolder, long multiplier) {
        KeyCounter[] result = new KeyCounter[inputHolder.length];
        for (int i = 0; i < inputHolder.length; i++) {
            KeyCounter target = result[i] = new KeyCounter();
            for (var entry : inputHolder[i]) {
                target.add(entry.getKey(), Math.multiplyExact(entry.getLongValue(), multiplier));
            }
        }
        return result;
    }

    private static KeyCounter scaleCounter(KeyCounter source, long multiplier) {
        KeyCounter result = new KeyCounter();
        for (var entry : source) {
            result.add(entry.getKey(), Math.multiplyExact(entry.getLongValue(), multiplier));
        }
        return result;
    }

    public static boolean reserveAdditionalInputs(ICraftingInventory inventory,
            Map<AEKey, Long> perCraftInputs, long copies) {
        KeyCounter extracted = new KeyCounter();
        try {
            for (var entry : perCraftInputs.entrySet()) {
                long amount = Math.multiplyExact(entry.getValue(), copies);
                long taken = inventory.extract(entry.getKey(), amount, Actionable.MODULATE);
                if (taken > 0L) {
                    extracted.add(entry.getKey(), taken);
                }
                if (taken != amount) {
                    CraftingCpuHelper.reinjectPatternInputs(inventory, new KeyCounter[]{extracted});
                    return false;
                }
            }
        } catch (ArithmeticException overflow) {
            CraftingCpuHelper.reinjectPatternInputs(inventory, new KeyCounter[]{extracted});
            return false;
        }
        return true;
    }

    private static long saturatingMultiply(long left, long right) {
        if (left <= 0L || right <= 0L) {
            return 0L;
        }
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    private static long saturatingAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    public record PreparedBatch(IPatternDetails pattern, KeyCounter[] inputs, KeyCounter outputs,
            KeyCounter containerItems, long multiplier) {}
}
