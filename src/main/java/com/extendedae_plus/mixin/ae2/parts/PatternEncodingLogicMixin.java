package com.extendedae_plus.mixin.ae2.parts;

import appeng.parts.encoding.PatternEncodingLogic;
import com.extendedae_plus.compat.NeoECOAECompat;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PatternEncodingLogic.class, remap = false)
public abstract class PatternEncodingLogicMixin {
    @Unique
    private static final String EAP$UPLOAD_PENDING = "eap_neoeco_upload_pending";

    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void eap$savePendingUpload(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        var inventory = ((PatternEncodingLogic) (Object) this).getEncodedPatternInv();
        if (NeoECOAECompat.isUploadPending(inventory)) {
            tag.putBoolean(EAP$UPLOAD_PENDING, true);
        } else {
            tag.remove(EAP$UPLOAD_PENDING);
        }
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"))
    private void eap$restorePendingUpload(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        var inventory = ((PatternEncodingLogic) (Object) this).getEncodedPatternInv();
        NeoECOAECompat.restorePendingUpload(inventory, tag.getBoolean(EAP$UPLOAD_PENDING));
    }
}
