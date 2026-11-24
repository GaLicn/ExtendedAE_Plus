package com.extendedae_plus.util.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import com.extendedae_plus.api.crafting.ScaledMolecularAssemblerPattern;
import com.extendedae_plus.api.crafting.ScaledProcessingPattern;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingAwarePattern;
import com.extendedae_plus.compat.AdvancedAEScaledPatternBridge;
import com.extendedae_plus.util.ModCheckUtils;
import org.jetbrains.annotations.Nullable;

public final class PatternScaler {
    /**
     * AdvancedAE 扩展样板是否可用。
     *
     * <p>AAE 专有的类型只在 {@link AdvancedAEScaledPatternBridge} 中出现，本类不引用其中任何一个。
     * 探测在类初始化时做一次，{@link #createScaled} 之后走普通 Java 调用，不再经过反射。</p>
     */
    private static final boolean ADV_AVAILABLE =
            ModCheckUtils.isAAELoading() && AdvancedAEScaledPatternBridge.isAvailable();

    private PatternScaler() {}

    public static boolean isProcessingTask(IPatternDetails pattern) {
        return pattern instanceof ISmartDoublingAwarePattern && !(pattern instanceof IMolecularAssemblerSupportedPattern);
    }

    /**
     * 创建缩放样板。
     * 自动支持原版 AE 和可选 AAE 的 AdvProcessingPattern。
     */
    public static IPatternDetails createScaled(IPatternDetails base, long multiplier) {
        if (base instanceof IMolecularAssemblerSupportedPattern molecularPattern) {
            return new ScaledMolecularAssemblerPattern(molecularPattern, multiplier);
        }
        return scaledProcessing(base, multiplier, 0);
    }

    /** 创建保留旧版计划批量的处理样板。CPU 中的单份任务和实际推送使用相同的组标识。 */
    public static ScaledProcessingPattern legacyBatch(IPatternDetails base, long multiplier, long legacyBatchSize) {
        if (legacyBatchSize <= 0) throw new IllegalArgumentException("legacyBatchSize must be > 0");
        return scaledProcessing(base, multiplier, legacyBatchSize);
    }

    private static ScaledProcessingPattern scaledProcessing(IPatternDetails base, long multiplier, long legacyBatchSize) {
        if (ADV_AVAILABLE) {
            var advPattern = AdvancedAEScaledPatternBridge.tryCreate(base, multiplier, legacyBatchSize);
            if (advPattern != null) {
                return advPattern;
            }
        }

        return new ScaledProcessingPattern(base, multiplier, legacyBatchSize);
    }

    /** 判断样板输入候选与产物是否存在回流键。 */
    public static boolean hasInputOutputOverlap(IPatternDetails pattern) {
        var inputs = pattern.getInputs();
        var outputs = pattern.getOutputs();
        if (inputs == null || outputs == null || outputs.isEmpty()) {
            return false;
        }

        for (var input : inputs) {
            if (input == null) continue;
            var candidates = input.getPossibleInputs();
            if (candidates == null) continue;
            for (var candidate : candidates) {
                if (candidate == null) continue;
                for (var output : outputs) {
                    if (output != null && output.what().matches(candidate)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 判断回流键是否与当前合成请求的最终产物相同。 */
    public static boolean hasFinalOutputFeedback(IPatternDetails pattern, @Nullable AEKey finalOutput) {
        if (finalOutput == null) {
            return false;
        }

        var inputs = pattern.getInputs();
        var outputs = pattern.getOutputs();
        if (inputs == null || outputs == null || outputs.isEmpty()) {
            return false;
        }

        GenericStack requestedOutput = new GenericStack(finalOutput, 1);
        for (var input : inputs) {
            if (input == null || input.getPossibleInputs() == null) {
                continue;
            }
            for (var candidate : input.getPossibleInputs()) {
                if (candidate == null) {
                    continue;
                }
                for (var output : outputs) {
                    if (output != null && output.what().matches(candidate)
                            && output.what().matches(requestedOutput)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 计算基于 limit 的最大允许倍率（单次输出主物品 ≤ limit）
     */
    public static int getComputedMul(IPatternDetails proc, int limit) {
        if (limit <= 0) return 0; // 0 = 不限制

        long minMul = Long.MAX_VALUE;

        for (IPatternDetails.IInput input : proc.getInputs()) {
            long amt = input.getMultiplier();
            if (amt <= 0) continue;
            var possible = input.getPossibleInputs();
            if (possible == null || possible.length == 0) continue;
            AEKey key = possible[0].what();
            long unitMul = getUnitMultiplier(key);
            long limitInUnit = (long) limit * unitMul;

            long allowed = limitInUnit / amt;
            allowed = Math.max(1L, allowed);
            minMul = Math.min(minMul, allowed);
        }

        if (minMul == Long.MAX_VALUE) return 0; // 无有效输入 → 不限制
        return minMul > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) minMul;
    }

    private static long getUnitMultiplier(AEKey key) {
        if (key instanceof AEItemKey) return 1L;
        if (key instanceof AEFluidKey) return 1000L;

        // Mekanism Chemical 以 mB 计量，与流体一致；按类名判断，不加载可选模组的类型。
        return "me.ramidzkh.mekae2.ae2.MekanismKey".equals(key.getClass().getName()) ? 1000L : 1L;
    }
}
