package com.extendedae_plus.api.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.util.smartDoubling.PatternScaler;

public interface ISmartDoublingHolder {
    default SmartDoublingMode eap$getSmartDoublingMode() {
        return SmartDoublingMode.MACHINE_AWARE;
    }

    int eap$getProviderSmartDoublingLimit();

    void eap$setProviderSmartDoublingLimit(int limit);

    /** 返回该供应器中指定样板每批允许的配方份数，0 表示继承供应器设置。 */
    default int eap$getPatternSmartDoublingLimit(AEItemKey definition) {
        return 0;
    }

    default void eap$setPatternSmartDoublingLimit(AEItemKey definition, int limit) {}

    default int eap$getEffectiveSmartDoublingLimit(IPatternDetails pattern) {
        int manual = eap$getPatternSmartDoublingLimit(pattern.getDefinition());
        if (eap$getSmartDoublingMode() != SmartDoublingMode.LEGACY) return manual;
        int provider = PatternScaler.getComputedMul(pattern, eap$getProviderSmartDoublingLimit());
        if (provider == 0) return manual;
        return manual == 0 ? provider : Math.min(provider, manual);
    }
}
