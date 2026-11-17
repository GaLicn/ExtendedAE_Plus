package com.extendedae_plus.mixin.ae2.autopattern;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ICraftingInventory;
import appeng.me.service.CraftingService;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingAwarePattern;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.mixin.ae2.accessor.ExecutingCraftingJobAccessor;
import com.extendedae_plus.mixin.ae2.accessor.ExecutingCraftingJobTaskProgressAccessor;
import com.extendedae_plus.util.smartDoubling.AdaptiveBatchInventoryCache;
import com.extendedae_plus.util.smartDoubling.PatternScaler;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** 在 CPU 当前库存边界合并自回收样板的可行执行次数。 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicSmartDoublingMixin {
    @Shadow @Nullable private ExecutingCraftingJob job;

    @Unique private IPatternDetails eap$activePattern;
    @Unique private IPatternDetails eap$executionPattern;
    @Unique private long eap$batchMultiplier = 1L;
    @Unique private ExecutingCraftingJob eap$batchOwner;
    @Unique private Map<IPatternDetails, Long> eap$batchLimits = new IdentityHashMap<>();
    @Unique private Map<IPatternDetails, Integer> eap$batchSuccesses = new IdentityHashMap<>();
    @Unique private static final int eap$batchProbeSuccessThreshold = 16;

    @Inject(method = "executeCrafting", at = @At("HEAD"))
    private void eap$resetBatchContext(int maxPatterns, CraftingService craftingService,
            IEnergyService energyService, Level level, CallbackInfoReturnable<Integer> cir) {
        if (this.job != this.eap$batchOwner) {
            this.eap$batchOwner = this.job;
            this.eap$batchLimits.clear();
            this.eap$batchSuccesses.clear();
        }
        this.eap$clearBatchContext();
    }

    @Inject(method = "executeCrafting", at = @At("RETURN"))
    private void eap$clearBatchContext(int maxPatterns, CraftingService craftingService,
            IEnergyService energyService, Level level, CallbackInfoReturnable<Integer> cir) {
        this.eap$clearBatchContext();
    }

    @WrapOperation(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/execution/CraftingCpuHelper;extractPatternInputs(Lappeng/api/crafting/IPatternDetails;Lappeng/crafting/inv/ICraftingInventory;Lnet/minecraft/world/level/Level;Lappeng/api/stacks/KeyCounter;Lappeng/api/stacks/KeyCounter;)[Lappeng/api/stacks/KeyCounter;"))
    private KeyCounter[] eap$extractAdaptiveBatch(IPatternDetails details, ICraftingInventory sourceInventory,
            Level level, KeyCounter expectedOutputs, KeyCounter expectedContainerItems,
            Operation<KeyCounter[]> original) {
        this.eap$activePattern = details;
        this.eap$executionPattern = details;
        this.eap$batchMultiplier = 1L;

        KeyCounter[] oneCraftInputs = original.call(
                details, sourceInventory, level, expectedOutputs, expectedContainerItems);
        if (oneCraftInputs == null || this.job == null
                || !(details instanceof ISmartDoublingAwarePattern aware)
                || !aware.eap$allowScaling()) {
            return oneCraftInputs;
        }

        var jobAccessor = (ExecutingCraftingJobAccessor) (Object) this.job;
        ExecutingCraftingJobTaskProgressAccessor progress = jobAccessor.eap$getTasks().get(details);
        if (progress == null || progress.eap$getValue() <= 1L
                || !PatternScaler.hasInputOutputOverlap(details)) {
            return oneCraftInputs;
        }

        var finalOutput = jobAccessor.eap$getFinalOutput();
        if (finalOutput != null && PatternScaler.hasFinalOutputFeedback(details, finalOutput.what())) {
            return oneCraftInputs;
        }

        Map<AEKey, Long> perCraftInputs = this.eap$aggregateInputs(oneCraftInputs);
        if (perCraftInputs.isEmpty()) {
            return oneCraftInputs;
        }

        AdaptiveBatchInventoryCache inventoryCache = new AdaptiveBatchInventoryCache(sourceInventory, level);
        long remainingCrafts = progress.eap$getValue();
        long batchLimit = this.eap$getBatchLimit(details, aware, remainingCrafts);
        long availableMultiplier = this.eap$limitBatchByInventory(
                batchLimit, inventoryCache, perCraftInputs, Map.of());
        if (availableMultiplier <= 1L) {
            return oneCraftInputs;
        }

        Map<AEKey, Long> reservedInputs = jobAccessor.eap$getTasks().size() <= 1
                ? Map.of()
                : this.eap$collectOtherTaskInputs(jobAccessor, details, inventoryCache);
        long multiplier = reservedInputs.isEmpty()
                ? availableMultiplier
                : this.eap$limitBatchByInventory(
                        availableMultiplier, inventoryCache, perCraftInputs, reservedInputs);

        KeyCounter[] scaledInputs;
        KeyCounter scaledOutputs;
        KeyCounter scaledContainerItems;
        try {
            scaledInputs = this.eap$scaleInputs(oneCraftInputs, multiplier);
            scaledOutputs = this.eap$scaleCounter(expectedOutputs, multiplier);
            scaledContainerItems = this.eap$scaleCounter(expectedContainerItems, multiplier);
        } catch (ArithmeticException overflow) {
            return oneCraftInputs;
        }

        IPatternDetails scaledPattern = PatternScaler.createScaled(details, multiplier);
        if (scaledPattern == null
                || !this.eap$reserveAdditionalInputs(sourceInventory, perCraftInputs, multiplier - 1L)) {
            return oneCraftInputs;
        }

        expectedOutputs.clear();
        expectedOutputs.addAll(scaledOutputs);
        expectedContainerItems.clear();
        expectedContainerItems.addAll(scaledContainerItems);
        this.eap$executionPattern = scaledPattern;
        this.eap$batchMultiplier = multiplier;
        return scaledInputs;
    }

    @WrapOperation(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"))
    private boolean eap$pushAdaptiveBatch(ICraftingProvider provider, IPatternDetails details,
            KeyCounter[] inputHolder, Operation<Boolean> original) {
        IPatternDetails executionPattern = details;
        if (details == this.eap$activePattern && this.eap$batchMultiplier > 1L) {
            executionPattern = this.eap$executionPattern;
        }
        boolean accepted = original.call(provider, executionPattern, inputHolder);
        if (details == this.eap$activePattern) {
            if (accepted) {
                this.eap$recordAcceptedBatch(details, this.eap$batchMultiplier);
            } else if (this.eap$batchMultiplier > 1L) {
                this.eap$recordRejectedBatch(details, this.eap$batchMultiplier);
            }
        }
        return accepted;
    }

    @ModifyExpressionValue(method = "executeCrafting", at = @At(value = "FIELD",
            target = "Lappeng/crafting/execution/ExecutingCraftingJob$TaskProgress;value:J",
            opcode = Opcodes.GETFIELD, ordinal = 1))
    private long eap$subtractLogicalBatchSize(long currentValue) {
        return currentValue - (this.eap$batchMultiplier - 1L);
    }

    @Unique
    private long eap$getBatchLimit(IPatternDetails pattern, ISmartDoublingAwarePattern aware,
            long remainingCrafts) {
        if (remainingCrafts <= 1L) {
            return 1L;
        }

        long limit = remainingCrafts;
        int patternLimit = aware.eap$getMultiplierLimit();
        if (patternLimit > 0) {
            limit = Math.min(limit, patternLimit);
        }
        int configuredLimit = ModConfigs.SMART_SCALING_MAX_MULTIPLIER.get();
        if (configuredLimit > 0) {
            limit = Math.min(limit, configuredLimit);
        }
        limit = Math.min(limit, this.eap$batchLimits.getOrDefault(pattern, Long.MAX_VALUE));
        limit = this.eap$limitRepresentableMultiplier(pattern, limit);
        return Math.max(1L, limit);
    }

    @Unique
    private long eap$limitBatchByInventory(long initialLimit, AdaptiveBatchInventoryCache inventoryCache,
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

    /** 估算其他待执行样板按当前库存实际候选可提取的输入量。 */
    @Unique
    private Map<AEKey, Long> eap$collectOtherTaskInputs(ExecutingCraftingJobAccessor jobAccessor,
            IPatternDetails activePattern, AdaptiveBatchInventoryCache inventoryCache) {
        Map<AEKey, Long> reserved = new LinkedHashMap<>();

        for (var task : jobAccessor.eap$getTasks().entrySet()) {
            if (task.getKey() == activePattern) {
                continue;
            }

            long remainingCrafts = task.getValue().eap$getValue();
            if (remainingCrafts <= 0L) {
                continue;
            }

            for (var input : task.getKey().getInputs()) {
                if (input == null || input.getMultiplier() <= 0L) {
                    continue;
                }

                long remainingOperations = this.eap$saturatingMultiply(input.getMultiplier(), remainingCrafts);
                for (var template : inventoryCache.getValidTemplates(input)) {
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
                    reserved.merge(template.key(), amount, this::eap$saturatingAdd);
                    remainingOperations -= operations;
                }
            }
        }

        return reserved;
    }

    @Unique
    private void eap$recordRejectedBatch(IPatternDetails pattern, long multiplier) {
        long reducedLimit = Math.max(1L, multiplier / 2L);
        long currentLimit = this.eap$batchLimits.getOrDefault(pattern, Long.MAX_VALUE);
        this.eap$batchLimits.put(pattern, Math.min(currentLimit, reducedLimit));
        this.eap$batchSuccesses.remove(pattern);
    }

    /** 在连续接受当前上限的批次后再探测更高倍率，以限制针对该上限的重复拒绝。 */
    @Unique
    private void eap$recordAcceptedBatch(IPatternDetails pattern, long multiplier) {
        Long currentLimit = this.eap$batchLimits.get(pattern);
        if (currentLimit == null) {
            return;
        }

        if (multiplier > currentLimit) {
            this.eap$batchLimits.put(pattern, multiplier);
            this.eap$batchSuccesses.remove(pattern);
            return;
        }
        if (multiplier < currentLimit) {
            return;
        }

        int successes = this.eap$batchSuccesses.getOrDefault(pattern, 0) + 1;
        if (successes < eap$batchProbeSuccessThreshold) {
            this.eap$batchSuccesses.put(pattern, successes);
            return;
        }

        long nextLimit = currentLimit > Long.MAX_VALUE / 2L ? Long.MAX_VALUE : currentLimit * 2L;
        if (nextLimit == Long.MAX_VALUE) {
            this.eap$batchLimits.remove(pattern);
        } else {
            this.eap$batchLimits.put(pattern, nextLimit);
        }
        this.eap$batchSuccesses.remove(pattern);
    }

    @Unique
    private long eap$saturatingMultiply(long left, long right) {
        if (left <= 0L || right <= 0L) {
            return 0L;
        }
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    @Unique
    private long eap$saturatingAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    @Unique
    private long eap$limitRepresentableMultiplier(IPatternDetails pattern, long limit) {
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
                long max = Long.MAX_VALUE / possible.amount() / input.getMultiplier();
                limit = Math.min(limit, max);
            }
        }

        for (var output : pattern.getOutputs()) {
            if (output != null && output.amount() > 0L) {
                limit = Math.min(limit, Long.MAX_VALUE / output.amount());
            }
        }
        return limit;
    }

    @Unique
    private Map<AEKey, Long> eap$aggregateInputs(KeyCounter[] inputHolder) {
        Map<AEKey, Long> result = new LinkedHashMap<>();
        try {
            for (var counter : inputHolder) {
                if (counter == null) continue;
                for (var entry : counter) {
                    if (entry.getKey() != null && entry.getLongValue() > 0L) {
                        result.merge(entry.getKey(), entry.getLongValue(), (left, right) -> Math.addExact(left, right));
                    }
                }
            }
        } catch (ArithmeticException overflow) {
            return Map.of();
        }
        return result;
    }

    @Unique
    private KeyCounter[] eap$scaleInputs(KeyCounter[] inputHolder, long multiplier) {
        KeyCounter[] result = new KeyCounter[inputHolder.length];
        for (int i = 0; i < inputHolder.length; i++) {
            KeyCounter target = result[i] = new KeyCounter();
            for (var entry : inputHolder[i]) {
                target.add(entry.getKey(), Math.multiplyExact(entry.getLongValue(), multiplier));
            }
        }
        return result;
    }

    @Unique
    private KeyCounter eap$scaleCounter(KeyCounter source, long multiplier) {
        KeyCounter result = new KeyCounter();
        for (var entry : source) {
            result.add(entry.getKey(), Math.multiplyExact(entry.getLongValue(), multiplier));
        }
        return result;
    }

    @Unique
    private boolean eap$reserveAdditionalInputs(ICraftingInventory inventory,
            Map<AEKey, Long> perCraftInputs, long copies) {
        KeyCounter extracted = new KeyCounter();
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
        return true;
    }

    @Unique
    private void eap$clearBatchContext() {
        this.eap$activePattern = null;
        this.eap$executionPattern = null;
        this.eap$batchMultiplier = 1L;
        if (this.job == null) {
            this.eap$batchOwner = null;
            this.eap$batchLimits.clear();
            this.eap$batchSuccesses.clear();
        }
    }
}
