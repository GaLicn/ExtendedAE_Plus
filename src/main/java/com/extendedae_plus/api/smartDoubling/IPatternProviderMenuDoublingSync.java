package com.extendedae_plus.api.smartDoubling;

import appeng.api.config.YesNo;
import com.extendedae_plus.api.config.SmartDoublingMode;

public interface IPatternProviderMenuDoublingSync {
    YesNo eap$getSmartDoublingSynced();

    default SmartDoublingMode eap$getSmartDoublingModeSynced() {
        return eap$getSmartDoublingSynced() == YesNo.YES ? SmartDoublingMode.MACHINE_AWARE : SmartDoublingMode.OFF;
    }

    int eap$getScalingLimit();
}
