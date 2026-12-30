package com.extendedae_plus.api.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Capacity;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.InputAdapter;
import org.jetbrains.annotations.Nullable;

public interface IMachineBatchProvider {
    /** 仅在供应器能够确定当前推送会被拒绝时返回 false。 */
    default boolean eap$canDispatch() {
        return true;
    }

    /**
     * 返回单个可用方向能够容纳的完整配方份数。零表示当前无法容纳一份，负一表示目标未公开可核实的输入库存。
     */
    long eap$currentBatchCapacity(IPatternDetails base, long requested);

    default Capacity eap$quoteBatch(IPatternDetails base, long requested) {
        return Capacity.withoutLayout(eap$currentBatchCapacity(base, requested));
    }

    /** 可选的输入计划适配器。容量查询与实际派发均使用相同的输入语义。 */
    default @Nullable InputAdapter eap$inputAdapter(IPatternDetails pattern, boolean dispatching) {
        return null;
    }
}
