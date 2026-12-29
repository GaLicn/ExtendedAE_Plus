package com.extendedae_plus.mixin.ae2.helpers.patternprovider;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.content.ae2.MirrorPatternProviderBlockEntity.MirrorLogic;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderLogicMirrorMixin {
    // Keep AE2's pushPattern as the dispatch owner for normal machine-aware batches.
    @Inject(method = "pushPattern", at = @At("HEAD"))
    private void eap$beginMirrorPush(IPatternDetails pattern, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof MirrorLogic mirror) {
            mirror.beginMirrorPush(pattern);
        }
    }

    @Inject(method = "findAdapter", at = @At("HEAD"), cancellable = true)
    private void eap$routeMirrorInputs(Direction side, CallbackInfoReturnable<PatternProviderTarget> cir) {
        if ((Object) this instanceof MirrorLogic mirror) {
            var target = mirror.findRoutedTarget(side);
            if (target != null) {
                cir.setReturnValue(target);
            }
        }
    }

    @Inject(method = {"pushPattern", "sendStacksOut"}, at = @At("RETURN"))
    private void eap$finishMirrorSend(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof MirrorLogic mirror) {
            mirror.clearCompletedInputFaces();
        }
    }
}
