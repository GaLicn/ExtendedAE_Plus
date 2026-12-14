package com.extendedae_plus.api.config;

import appeng.api.config.Setting;
import appeng.api.config.YesNo;

import java.util.EnumSet;

public final class EAPSettings {
    public static final Setting<YesNo> SMART_DOUBLING =
            new Setting<>("smart_doubling", YesNo.class, EnumSet.of(YesNo.NO, YesNo.YES));
    public static final Setting<SmartDoublingMode> SMART_DOUBLING_MODE =
            new Setting<>("smart_doubling_mode", SmartDoublingMode.class);

    private EAPSettings() {}
}
