package com.extendedae_plus.api.smartDoubling;

import appeng.api.crafting.IPatternDetails;

public interface IMachineBatchProvider {
    /**
     * 返回单个可用方向能够容纳的完整配方份数。零表示当前没有空间，负一表示目标不适用物品槽位计算。
     */
    long eap$currentBatchCapacity(IPatternDetails base, long requested);
}
