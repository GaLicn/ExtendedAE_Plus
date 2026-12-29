package com.extendedae_plus.api.smartDoubling;

import com.extendedae_plus.api.config.SmartDoublingMode;
import org.jetbrains.annotations.Nullable;

public interface IPatternProviderMenuDoublingSync {
    SmartDoublingMode eap$getSmartDoublingModeSynced();

    default boolean eap$getSmartDoublingSynced() {
        return eap$getSmartDoublingModeSynced() != SmartDoublingMode.OFF;
    }

    @Nullable ISmartDoublingHolder eap$getSmartDoublingHolder();

    int eap$getScalingLimit();
}
