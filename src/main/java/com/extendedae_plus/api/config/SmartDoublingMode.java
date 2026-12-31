package com.extendedae_plus.api.config;

import appeng.api.config.YesNo;
import appeng.api.util.IConfigManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

public enum SmartDoublingMode {
    OFF,
    MACHINE_AWARE,
    LEGACY;

    private static final String LEGACY_ENABLE_TAG = "eap_smart_doubling";
    private static final String OLDER_ENABLE_TAG = "epp_smart_doubling";

    public SmartDoublingMode cycle(boolean backwards) {
        return switch (this) {
            case OFF -> backwards ? LEGACY : MACHINE_AWARE;
            case MACHINE_AWARE -> backwards ? OFF : LEGACY;
            case LEGACY -> backwards ? MACHINE_AWARE : OFF;
        };
    }

    public static SmartDoublingMode get(IConfigManager manager) {
        if (!manager.hasSetting(EAPSettings.SMART_DOUBLING)
                || manager.getSetting(EAPSettings.SMART_DOUBLING) != YesNo.YES) {
            return OFF;
        }
        return manager.hasSetting(EAPSettings.SMART_DOUBLING_MODE)
                && manager.getSetting(EAPSettings.SMART_DOUBLING_MODE) == LEGACY ? LEGACY : MACHINE_AWARE;
    }

    public static void set(IConfigManager manager, SmartDoublingMode mode) {
        var enabled = mode == OFF ? YesNo.NO : YesNo.YES;
        var strategy = mode == LEGACY ? LEGACY : MACHINE_AWARE;
        if (manager.hasSetting(EAPSettings.SMART_DOUBLING_MODE)
                && manager.getSetting(EAPSettings.SMART_DOUBLING_MODE) != strategy) {
            manager.putSetting(EAPSettings.SMART_DOUBLING_MODE, strategy);
        }
        if (manager.hasSetting(EAPSettings.SMART_DOUBLING)
                && manager.getSetting(EAPSettings.SMART_DOUBLING) != enabled) {
            manager.putSetting(EAPSettings.SMART_DOUBLING, enabled);
        }
    }

    /** 恢复旧版二值开关，已启用且缺少策略的供应器默认使用手动模式。 */
    public static void migrate(IConfigManager manager, CompoundTag tag) {
        String modeTag = EAPSettings.SMART_DOUBLING_MODE.getName();
        if (!tag.contains(modeTag, Tag.TAG_STRING)
                && manager.getSetting(EAPSettings.SMART_DOUBLING_MODE) != LEGACY) {
            manager.putSetting(EAPSettings.SMART_DOUBLING_MODE, LEGACY);
        }
        String enabledTag = EAPSettings.SMART_DOUBLING.getName();
        if (!tag.contains(enabledTag, Tag.TAG_STRING)) {
            tag.putString(enabledTag, read(tag) == OFF ? YesNo.NO.name() : YesNo.YES.name());
        }
    }

    public void write(CompoundTag tag) {
        tag.putString(EAPSettings.SMART_DOUBLING.getName(), this == OFF ? YesNo.NO.name() : YesNo.YES.name());
        tag.putString(EAPSettings.SMART_DOUBLING_MODE.getName(), this == LEGACY ? LEGACY.name() : MACHINE_AWARE.name());
    }

    public static boolean hasSettings(CompoundTag tag) {
        return tag.contains(EAPSettings.SMART_DOUBLING.getName(), Tag.TAG_STRING)
                || tag.contains(LEGACY_ENABLE_TAG, Tag.TAG_BYTE)
                || tag.contains(OLDER_ENABLE_TAG, Tag.TAG_BYTE);
    }

    public static SmartDoublingMode read(CompoundTag tag) {
        String enabledTag = EAPSettings.SMART_DOUBLING.getName();
        boolean enabled = tag.contains(enabledTag, Tag.TAG_STRING)
                ? YesNo.YES.name().equals(tag.getString(enabledTag))
                : tag.contains(LEGACY_ENABLE_TAG, Tag.TAG_BYTE) ? tag.getBoolean(LEGACY_ENABLE_TAG)
                        : tag.getBoolean(OLDER_ENABLE_TAG);
        if (!enabled) return OFF;
        String modeTag = EAPSettings.SMART_DOUBLING_MODE.getName();
        if (!tag.contains(modeTag, Tag.TAG_STRING)) return LEGACY;
        return LEGACY.name().equals(tag.getString(modeTag)) ? LEGACY : MACHINE_AWARE;
    }
}
