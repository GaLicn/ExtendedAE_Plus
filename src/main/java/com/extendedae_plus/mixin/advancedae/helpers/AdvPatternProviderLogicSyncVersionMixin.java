package com.extendedae_plus.mixin.advancedae.helpers;

import com.extendedae_plus.api.bridge.PatternProviderLogicSyncBridge;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AdvPatternProviderLogic.class, remap = false)
public abstract class AdvPatternProviderLogicSyncVersionMixin implements PatternProviderLogicSyncBridge {
    @Unique
    private long eap$patternSyncVersion;

    // Direct inventory edits rebuild the pattern list. NBT reads can skip inventory callbacks.
    @Inject(method = {"updatePatterns()V", "readFromNBT(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V"},
            at = @At("TAIL"))
    private void eap$trackMirrorPatterns(CallbackInfo ci) {
        eap$markPatternSyncDirty();
    }

    @Override
    public long eap$getPatternSyncVersion() {
        return eap$patternSyncVersion;
    }

    @Override
    public void eap$markPatternSyncDirty() {
        eap$patternSyncVersion++;
    }
}
