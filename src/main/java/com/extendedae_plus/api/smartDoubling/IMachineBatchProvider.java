package com.extendedae_plus.api.smartDoubling;

import appeng.api.crafting.IPatternDetails;

public interface IMachineBatchProvider {
    /**
     * 返回单个可用方向能够容纳的完整配方份数。零表示当前无法容纳一份，负一表示目标未公开可核实的输入库存。
     */
    long eap$currentBatchCapacity(IPatternDetails base, long requested);
}
