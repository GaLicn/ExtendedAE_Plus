package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.compat.AppliedExternalBatchCompat;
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
                    && input.isLoaded()
                    && (input != CHEMICAL || AppliedMekanisticsBatchCompat.isSupported(key))) {
                return input;
            }
        }
        return null;
    }

    @Nullable Connection connect(Target target, Supplier<PatternProviderTarget> adapter) {
        // 容量探测、派发与余料重试均从此处取得已通过模组加载检查的输入策略。
        if (!isLoaded()) return null;
        if (this == CHEMICAL) {
            return AppliedMekanisticsBatchCompat.find(target.level(), target.pos(), target.face(), target.entity());
        }
        return AppliedExternalBatchCompat.connect(adapter.get());
    }

    private boolean isLoaded() {
        return this == CHEMICAL ? ModCheckUtils.isAppMekLoading() : ModCheckUtils.isLoaded(typeId.getNamespace());
    }
}
