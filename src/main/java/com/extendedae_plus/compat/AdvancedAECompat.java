package com.extendedae_plus.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.extendedae_plus.api.crafting.ScaledProcessingPattern;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.patterns.AdvPatternDetails;

import java.util.Map;

/**
 * Only load when AdvancedAE is present.
 */
public final class AdvancedAECompat {
    private AdvancedAECompat() {
    }

    public static Map<AEKey, Direction> getInputFaces(IPatternDetails pattern) {
        if (pattern instanceof ScaledProcessingPattern scaled) {
            pattern = scaled.getOriginal();
        }
        return pattern instanceof AdvPatternDetails advanced && advanced.directionalInputsSet()
                ? advanced.getDirectionMap() : Map.of();
    }
}
