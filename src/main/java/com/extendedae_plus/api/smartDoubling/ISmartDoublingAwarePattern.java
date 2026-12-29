package com.extendedae_plus.api.smartDoubling;

import com.extendedae_plus.util.smartDoubling.ProcessingBatchData;
import org.jetbrains.annotations.Nullable;

public interface ISmartDoublingAwarePattern {
    default @Nullable ProcessingBatchData eap$getBatchData() {
        return null;
    }

    boolean eap$allowScaling();
    void eap$setAllowScaling(boolean allow);

    // 翻倍限制：0 表示无限制
    int eap$getMultiplierLimit();

    void eap$setMultiplierLimit(int limit);
}
