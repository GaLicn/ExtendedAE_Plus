package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.compat.AppliedMekanisticsBatchCompat;
import com.extendedae_plus.compat.AppliedMekanisticsBatchCompat.ChemicalForm;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Target;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout.Connection;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/** 按 AE2 资源类型选择目标面的输入策略。 */
enum AppliedBatchInput {
    GAS(ChemicalForm.GAS),
    INFUSION(ChemicalForm.INFUSION),
    PIGMENT(ChemicalForm.PIGMENT),
    SLURRY(ChemicalForm.SLURRY),
    MANA("appbot", "mana", null, null),
    SOURCE("arseng", "source", null, null),
    FLUX("appflux", "flux", "fe", null),
    AIR("appliedpneumatics", "air_type", null, null);

    private static final AppliedBatchInput[] INPUTS = values();
    private static final ResourceLocation CHEMICAL_TYPE = new ResourceLocation("appmek", "chemical");

    private final ResourceLocation typeId;
    private final @Nullable ResourceLocation keyId;
    private final @Nullable ChemicalForm chemicalForm;

    AppliedBatchInput(ChemicalForm chemicalForm) {
        this("appmek", "chemical", null, chemicalForm);
    }

    AppliedBatchInput(String mod, String type, @Nullable String key, @Nullable ChemicalForm chemicalForm) {
        this.typeId = new ResourceLocation(mod, type);
        this.keyId = key == null ? null : new ResourceLocation(mod, key);
        this.chemicalForm = chemicalForm;
    }

    static @Nullable AppliedBatchInput forKey(AEKey key) {
        var type = key.getType().getId();
        if (CHEMICAL_TYPE.equals(type)) {
            var form = isMekanismLoaded() ? AppliedMekanisticsBatchCompat.getForm(key) : null;
            if (form == null) return null;
            return switch (form) {
                case GAS -> GAS;
                case INFUSION -> INFUSION;
                case PIGMENT -> PIGMENT;
                case SLURRY -> SLURRY;
            };
        }
        for (var input : INPUTS) {
            if (input.typeId.equals(type) && (input.keyId == null || input.keyId.equals(key.getId()))
                    && ModCheckUtils.isLoaded(input.typeId.getNamespace())) {
                return input;
            }
        }
        return null;
    }

    static boolean isMekanismLoaded() {
        return ModCheckUtils.isLoaded("appmek") && ModCheckUtils.isLoaded("mekanism");
    }

    boolean isChemical() {
        return chemicalForm != null;
    }

    @Nullable Connection connect(Target target, Supplier<PatternProviderTarget> adapter) {
        if (chemicalForm != null) {
            return isMekanismLoaded()
                    ? AppliedMekanisticsBatchCompat.find(target.entity(), target.face(), chemicalForm)
                    : null;
        }
        return ModCheckUtils.isLoaded(typeId.getNamespace()) ? ExternalBatchSlots.connect(adapter.get()) : null;
    }
}
