package com.extendedae_plus.api.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.util.smartDoubling.PatternScaler;

public interface ISmartDoublingHolder {
    SmartDoublingMode eap$getSmartDoublingMode();

    void eap$setSmartDoublingMode(SmartDoublingMode mode);

    default boolean eap$getSmartDoubling() {
        return eap$getSmartDoublingMode() != SmartDoublingMode.OFF;
    }

    default void eap$setSmartDoubling(boolean enabled) {
        eap$setSmartDoublingMode(enabled ? SmartDoublingMode.MACHINE_AWARE : SmartDoublingMode.OFF);
    }

    int eap$getProviderSmartDoublingLimit();

    void eap$setProviderSmartDoublingLimit(int limit);

    /** 返回该供应器允许指定样板每批派发的份数，0 表示继承供应器设置。 */
    default int eap$getPatternSmartDoublingLimit(AEItemKey definition) {
        return 0;
    }

    default void eap$setPatternSmartDoublingLimit(AEItemKey definition, int limit) {}

    default int eap$getEffectiveSmartDoublingLimit(IPatternDetails pattern) {
        int patternLimit = eap$getPatternSmartDoublingLimit(pattern.getDefinition());
        if (eap$getSmartDoublingMode() != SmartDoublingMode.LEGACY) return patternLimit;

        int providerLimit = PatternScaler.getComputedMul(pattern, eap$getProviderSmartDoublingLimit());
        if (providerLimit == 0) return patternLimit;
        return patternLimit == 0 ? providerLimit : Math.min(providerLimit, patternLimit);
    }
}
