package com.extendedae_plus.compat;

import appeng.helpers.patternprovider.PatternContainer;
import appeng.parts.AEBasePart;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.util.uploadPattern.ProviderUploadUtil;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;
import org.jetbrains.annotations.Nullable;

public final class AdvancedAEPatternProviderCompat {
    private AdvancedAEPatternProviderCompat() {
    }

    public static boolean isPatternProvider(AEBasePart part) {
        return part instanceof AdvPatternProviderLogicHost;
    }

    public static boolean canDispatchCraftingPlan(PatternContainer container) {
        return !(container instanceof AdvPatternProviderLogicHost host)
                || ProviderUploadUtil.hasCraftingMachine(host.getBlockEntity(), host.getTargets());
    }

    public static @Nullable ISmartDoublingHolder getBatchLimits(PatternContainer container) {
        if (container instanceof AdvPatternProviderLogicHost host && host.getLogic() instanceof ISmartDoublingHolder limits) {
            return limits;
        }
        return null;
    }

    public static void saveChanges(PatternContainer container) {
        if (container instanceof AdvPatternProviderLogicHost host) {
            host.saveChanges();
        }
    }
}
