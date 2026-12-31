package com.extendedae_plus.api.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingPlan;
import appeng.crafting.pattern.AEProcessingPattern;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.crafting.ScaledProcessingPattern;
import com.extendedae_plus.util.smartDoubling.AdaptiveBatchPreparation;
import com.extendedae_plus.util.smartDoubling.PatternScaler;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Capacity;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;

/**
 * 自定义合成 CPU 的自动智能翻倍接口。调用方负责预留材料、供电、任务进度和产物结算。
 * 报价及提交须在服务端同一线程、同一派发尝试中完成。
 */
public final class CpuBatchApi {
    public static final int API_VERSION = 1;

    private CpuBatchApi() {}

    /** 判断供应器和基础样板是否适用通用线性批次。特殊输入由其专用派发路径结算。 */
    public static boolean supports(ICraftingProvider provider, IPatternDetails pattern) {
        if (pattern.getClass() != AEProcessingPattern.class
                || !(provider instanceof IMachineBatchProvider machine)
                || !(provider instanceof ISmartDoublingHolder holder)) return false;
        try {
            return holder.eap$getSmartDoublingMode() == SmartDoublingMode.MACHINE_AWARE
                    && !PatternScaler.hasInputOutputOverlap(pattern)
                    && machine.eap$inputAdapter(pattern, false) == null
                    && machine.eap$inputAdapter(pattern, true) == null;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    /**
     * 查询当前能够接收的完整配方份数。空引用表示应采用调用方的原生路径。
     * 容量为零表示此供应器当前无法接单。请求量须为正数。
     */
    public static @Nullable Offer quote(ICraftingProvider provider, IPatternDetails pattern, long requested) {
        if (requested <= 0 || !supports(provider, pattern)) return null;
        var machine = (IMachineBatchProvider) provider;
        try {
            long ceiling = AdaptiveBatchPreparation.representableLimit(pattern, requested);
            var capacity = machine.eap$canDispatch() ? machine.eap$quoteBatch(pattern, ceiling) : Capacity.withoutLayout(0);
            return capacity.copies() < 0 ? null : new Offer(provider, pattern, capacity, Math.min(ceiling, capacity.copies()));
        } catch (RuntimeException | LinkageError unavailable) {
            // 报价尚未移交资源，可继续使用调用方的原生派发。
            return null;
        }
    }

    /**
     * 自定义 CPU 接收普通 AE2 计划时，将 EAP 自动模式的预览分组恢复为基础样板次数。
     * 调用方须保留携带专有规划或诊断数据的计划。
     */
    public static ICraftingPlan executionPlan(ICraftingPlan plan) {
        if (plan.getClass() != CraftingPlan.class || plan.patternTimes().keySet().stream().noneMatch(
                pattern -> pattern instanceof ScaledProcessingPattern scaled && scaled.getLegacyBatchSize() == 0)) {
            return plan;
        }
        var tasks = new LinkedHashMap<IPatternDetails, Long>();
        for (var entry : plan.patternTimes().entrySet()) {
            var pattern = entry.getKey();
            long count = entry.getValue();
            if (pattern instanceof ScaledProcessingPattern scaled && scaled.getLegacyBatchSize() == 0) {
                pattern = scaled.getOriginal();
                count = Math.multiplyExact(count, scaled.getMultiplier());
            }
            tasks.merge(pattern, count, Math::addExact);
        }
        return new CraftingPlan(plan.finalOutput(), plan.bytes(), plan.simulation(), plan.multiplePaths(),
                plan.usedItems(), plan.emittedItems(), plan.missingItems(), tasks);
    }

    public static final class Offer {
        private final ICraftingProvider provider;
        private final IPatternDetails pattern;
        private final Capacity capacity;
        private final long copies;
        private final Thread thread = Thread.currentThread();
        private boolean submitted;

        private Offer(ICraftingProvider provider, IPatternDetails pattern, Capacity capacity, long copies) {
            this.provider = provider;
            this.pattern = pattern;
            this.capacity = capacity;
            this.copies = copies;
        }

        public long copies() {
            return copies;
        }

        /**
         * 提交一次调用方已预留的完整批次，输入数组描述单份材料。
         * 返回 true 后供应器持有全部批次，包括其待发送队列中的材料。
         * 返回 false 时调用方仍持有全部预留材料。提交异常须由调用方按结果未知处理。
         */
        public boolean push(KeyCounter[] singleInputs, long count) {
            if (Thread.currentThread() != thread || submitted) return false;
            submitted = true;
            if (count <= 0 || count > copies || !supports(provider, pattern)) return false;
            var inputs = AdaptiveBatchPreparation.copyLinearInputs(pattern, singleInputs, count);
            if (inputs == null) return false;
            var execution = count == 1 ? pattern : PatternScaler.createScaled(pattern, count);
            return capacity.dispatch(() -> provider.pushPattern(execution, inputs));
        }
    }
}
