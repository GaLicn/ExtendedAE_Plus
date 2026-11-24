package com.extendedae_plus.api.crafting;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.extendedae_plus.compat.AdvancedAEScaledPatternBridge;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;
import net.pedroksl.advanced_ae.common.patterns.IAdvPatternDetails;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Advanced AE 扩展版，额外实现 AdvPatternDetails 接口。
 * 仅在 Advanced AE 加载时使用。
 */
public final class ScaledProcessingPatternAdv extends ScaledProcessingPattern implements IPatternDetails, IAdvPatternDetails {
    private final LinkedHashMap<AEKey, Direction> dirMap;

    public ScaledProcessingPatternAdv(@NotNull IPatternDetails original, long multiplier) {
        this(original, multiplier, 0);
    }

    public ScaledProcessingPatternAdv(@NotNull IPatternDetails original, long multiplier, long legacyBatchSize) {
        super(original, multiplier, legacyBatchSize);
        this.dirMap = ((AdvProcessingPattern) original).getDirectionMap();
    }

    @Override
    public void pushInputsToExternalInventory(KeyCounter[] inputHolder, PatternInputSink sink) {
        // 单份样板及与输入顺序一致的编码均可复用 AdvancedAE 的原生推送。
        if (multiplier == 1 || ((AdvProcessingPattern) this.original).getSparseInputs().size() == this.original.getInputs().length) {
            this.original.pushInputsToExternalInventory(inputHolder, sink);
            return;
        }

        // 否则必须按 sparse 输入顺序推送
        var allInputs = new KeyCounter();
        for (var counter : inputHolder) allInputs.addAll(counter);

        for (var sparseInput : this.getSparseInputs()) {
            if (sparseInput == null) continue;
            var key = sparseInput.what();
            long amount = sparseInput.amount();
            long available = allInputs.get(key);
            if (available < amount) {
                throw new IllegalStateException(
                        "Expected " + amount + " of " + key + " but only " + available + " available"
                );
            }
            sink.pushInput(key, amount);
            allInputs.remove(key, amount);
        }
    }

    @Override
    protected List<GenericStack> getSparseInputs() {
        var original = ((AdvProcessingPattern) this.original).getSparseInputs();
        if (multiplier == 1) return original;
        List<GenericStack> scaled = new ArrayList<>(original.size());
        for (GenericStack g : original) {
            if (g != null) {
                scaled.add(new GenericStack(g.what(), g.amount() * this.multiplier));
            } else {
                scaled.add(null); // 保持 null 位
            }
        }
        return scaled;
    }

    @Override
    public List<GenericStack> getSparseOutputs() {
        var original = ((AdvProcessingPattern) this.original).getSparseOutputs();
        if (multiplier == 1) return original;
        List<GenericStack> scaled = new ArrayList<>(original.size());
        for (GenericStack g : original) {
            if (g != null) {
                scaled.add(new GenericStack(g.what(), g.amount() * this.multiplier));
            } else {
                scaled.add(null);
            }
        }
        return scaled;
    }

    @Override
    public boolean directionalInputsSet() {
        var pattern = (AdvProcessingPattern) this.original;
        return getLegacyBatchSize() > 0 ? pattern.directionalInputsSet() : AdvancedAEScaledPatternBridge.hasAssignedSide(pattern);
    }

    @Override
    public LinkedHashMap<AEKey, Direction> getDirectionMap() {
        return this.dirMap;
    }

    @Override
    public Direction getDirectionSideForInputKey(AEKey key) {
        return this.dirMap.get(key);
    }
}
