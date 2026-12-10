package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.compat.AppliedMekanisticsBatchCompat;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Target;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout.Connection;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/** 按 AE2 资源类型选择目标面的输入策略。 */
enum AppliedBatchInput {
    CHEMICAL("appmek", "chemical"),
    MANA("appbot", "mana"),
    SOURCE("arseng", "source"),
    FLUX("appflux", "flux", "fe"),
    AIR("appliedpneumatics", "air_type");

    private static final AppliedBatchInput[] INPUTS = values();

    private final ResourceLocation typeId;
    private final @Nullable ResourceLocation keyId;

    AppliedBatchInput(String mod, String type) {
        this(mod, type, null);
    }

    AppliedBatchInput(String mod, String type, @Nullable String key) {
        this.typeId = ResourceLocation.fromNamespaceAndPath(mod, type);
        this.keyId = key == null ? null : ResourceLocation.fromNamespaceAndPath(mod, key);
    }

    static @Nullable AppliedBatchInput forKey(AEKey key) {
        var type = key.getType().getId();
        for (var input : INPUTS) {
            if (input.typeId.equals(type) && (input.keyId == null || input.keyId.equals(key.getId()))
                    && ModCheckUtils.isLoaded(input.typeId.getNamespace())
                    && (input != CHEMICAL || (ModCheckUtils.isAppMekLoading()
                        && AppliedMekanisticsBatchCompat.isSupported(key)))) {
                return input;
            }
        }
        return null;
    }

    @Nullable Connection connect(Target target, Supplier<PatternProviderTarget> adapter) {
        if (this == CHEMICAL) {
            return ModCheckUtils.isAppMekLoading()
                    ? AppliedMekanisticsBatchCompat.find(target.level(), target.pos(), target.face(), target.entity())
                    : null;
        }
        return ModCheckUtils.isLoaded(typeId.getNamespace()) ? ExternalBatchSlots.connect(adapter.get()) : null;
    }
}
