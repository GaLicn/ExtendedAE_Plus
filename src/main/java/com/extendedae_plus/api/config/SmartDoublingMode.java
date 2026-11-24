package com.extendedae_plus.api.config;

import appeng.api.config.YesNo;
import appeng.api.util.IConfigManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

public enum SmartDoublingMode {
    OFF,
    MACHINE_AWARE,
    LEGACY;

    /** 旧版二值开关决定是否启用，缺少策略字段的已启用供应器使用机器容量模式。 */
    public static SmartDoublingMode get(IConfigManager manager) {
        if (!manager.hasSetting(EAPSettings.SMART_DOUBLING)
                || manager.getSetting(EAPSettings.SMART_DOUBLING) != YesNo.YES) {
            return OFF;
        }
        if (manager.hasSetting(EAPSettings.SMART_DOUBLING_MODE)
                && manager.getSetting(EAPSettings.SMART_DOUBLING_MODE) == LEGACY) {
            return LEGACY;
        }
        return MACHINE_AWARE;
    }

    public static void set(IConfigManager manager, SmartDoublingMode mode) {
        var enabled = mode == OFF ? YesNo.NO : YesNo.YES;
        var strategy = mode == LEGACY ? LEGACY : MACHINE_AWARE;
        if (manager.hasSetting(EAPSettings.SMART_DOUBLING_MODE)
                && manager.getSetting(EAPSettings.SMART_DOUBLING_MODE) != strategy) {
            manager.putSetting(EAPSettings.SMART_DOUBLING_MODE, strategy);
        }
        if (manager.getSetting(EAPSettings.SMART_DOUBLING) != enabled) {
            manager.putSetting(EAPSettings.SMART_DOUBLING, enabled);
        }
    }

    /** AE2 读取 NBT 时会跳过缺失字段，复用同一逻辑对象加载旧存档时须还原默认策略。 */
    public static void migrate(IConfigManager manager, CompoundTag tag) {
        if (!tag.contains(EAPSettings.SMART_DOUBLING_MODE.getName(), Tag.TAG_STRING)
                && manager.getSetting(EAPSettings.SMART_DOUBLING_MODE) != MACHINE_AWARE) {
            manager.putSetting(EAPSettings.SMART_DOUBLING_MODE, MACHINE_AWARE);
        }
        if (!tag.contains(EAPSettings.SMART_DOUBLING.getName(), Tag.TAG_STRING)
                && (tag.contains("eap_smart_doubling", Tag.TAG_BYTE) || tag.contains("epp_smart_doubling", Tag.TAG_BYTE))) {
            String legacy = tag.contains("eap_smart_doubling", Tag.TAG_BYTE) ? "eap_smart_doubling" : "epp_smart_doubling";
            tag.putString(EAPSettings.SMART_DOUBLING.getName(), tag.getBoolean(legacy) ? YesNo.YES.name() : YesNo.NO.name());
        }
    }
}
