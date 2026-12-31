package com.extendedae_plus.mixin.advancedae.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.extendedae_plus.compat.PatternProviderLogicVirtualCompatBridge;
import com.extendedae_plus.mixin.advancedae.accessor.AdvCraftingCPULogicAccessor;
import com.extendedae_plus.mixin.advancedae.accessor.AdvExecutingCraftingJobAccessor;
import com.extendedae_plus.mixin.advancedae.accessor.AdvExecutingCraftingJobTaskProgressAccessor;
import com.extendedae_plus.util.VirtualCraftingHelper;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PatternProviderLogic.class, priority = 450, remap = false)
public abstract class PatternProviderLogicVirtualCompletionMixin {

    @Inject(method = "pushPattern", at = @At("RETURN"))
    private void eap$advancedaeVirtualCompletion(IPatternDetails patternDetails, KeyCounter[] inputHolder,
                                                 CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || !(this instanceof PatternProviderLogicVirtualCompatBridge bridge)
                || !bridge.eap$compatIsVirtualCraftingEnabled()) return;

        VirtualCraftingHelper.completeAfterDispatch(bridge.eap$compatGetMainNode(), cpu -> {
            if (!(cpu instanceof AdvCraftingCPU advanced)
                    || !(advanced.craftingLogic instanceof AdvCraftingCPULogicAccessor logic)) return null;
            var job = logic.eap$getAdvJob();
            if (!(job instanceof AdvExecutingCraftingJobAccessor accessor)
                    || !VirtualCraftingHelper.isFinalDispatch(accessor.eap$getAdvTasks(), patternDetails,
                            progress -> ((AdvExecutingCraftingJobTaskProgressAccessor) progress).eap$getAdvValue())) return null;

            return () -> {
                if (logic.eap$getAdvJob() != job) return;
                advanced.updateOutput(null);
                logic.eap$invokeAdvFinishJob(true);
            };
        });
    }
}
