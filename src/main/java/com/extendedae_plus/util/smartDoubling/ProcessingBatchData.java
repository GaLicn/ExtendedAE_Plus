package com.extendedae_plus.util.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingAwarePattern;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 已解码处理样板中与供应器设置、输入面和库存状态无关的数据。 */
public final class ProcessingBatchData {
    final @Nullable Materials materials;
    final long maxMultiplier;
    final Set<AEKey> feedbackOutputs;

    public ProcessingBatchData(IPatternDetails pattern, List<GenericStack> sparseInputs) {
        this.materials = collectMaterials(sparseInputs);
        this.maxMultiplier = AdaptiveBatchPreparation.calculateRepresentableLimit(pattern);
        this.feedbackOutputs = PatternScaler.findFeedbackOutputs(pattern);
    }

    static @Nullable ProcessingBatchData cached(IPatternDetails pattern) {
        return pattern instanceof ISmartDoublingAwarePattern aware ? aware.eap$getBatchData() : null;
    }

    static @Nullable Materials collectMaterials(List<GenericStack> sparseInputs) {
        Map<AEKey, Long> amounts = new LinkedHashMap<>();
        for (var stack : sparseInputs) {
            if (stack == null) continue;
            var key = stack.what();
            if (!supports(key) || stack.amount() <= 0) return null;
            long previous = amounts.getOrDefault(key, 0L);
            if (Long.MAX_VALUE - previous < stack.amount()) return null;
            amounts.put(key, previous + stack.amount());
        }
        return amounts.isEmpty() ? null : Materials.of(amounts);
    }

    static boolean supports(AEKey key) {
        return key instanceof AEItemKey || key instanceof AEFluidKey || AppliedBatchInput.forKey(key) != null;
    }

    record Materials(Map<AEKey, Long> amounts, Map<AEItemKey, Long> items, Map<AEFluidKey, Long> fluids,
            Map<AppliedBatchInput, Map<AEKey, Long>> applied) {
        static Materials of(Map<AEKey, Long> amounts) {
            Map<AEItemKey, Long> items = new LinkedHashMap<>();
            Map<AEFluidKey, Long> fluids = new LinkedHashMap<>();
            Map<AppliedBatchInput, Map<AEKey, Long>> applied = null;
            for (var entry : amounts.entrySet()) {
                var key = entry.getKey();
                long amount = entry.getValue();
                if (key instanceof AEItemKey item) items.put(item, amount);
                else if (key instanceof AEFluidKey fluid) fluids.put(fluid, amount);
                else {
                    var input = AppliedBatchInput.forKey(key);
                    if (applied == null) applied = new LinkedHashMap<>();
                    applied.computeIfAbsent(input, ignored -> new LinkedHashMap<>()).put(key, amount);
                }
            }
            return new Materials(Collections.unmodifiableMap(amounts), Collections.unmodifiableMap(items),
                    Collections.unmodifiableMap(fluids), applied == null ? Map.of() : Collections.unmodifiableMap(applied));
        }

        Map<AEKey, Long> itemsAndFluids() {
            if (applied.isEmpty()) return amounts;
            var combined = new LinkedHashMap<AEKey, Long>(items);
            combined.putAll(fluids);
            return combined;
        }
    }
}
