package com.extendedae_plus.mixin.advancedae.helpers;

import appeng.api.inventories.InternalInventory;
import com.extendedae_plus.api.bridge.PatternProviderLogicSyncBridge;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AdvPatternProviderLogic.class, remap = false)
public abstract class AdvPatternProviderLogicSyncVersionMixin implements PatternProviderLogicSyncBridge {
    @Shadow
    public abstract InternalInventory getPatternInv();

    @Unique
    private long eap$patternSyncVersion;

    @Unique
    private int eap$patternSlotCount = -1;

    // Rebuilds cover direct inventory mutations; NBT loading bypasses inventory callbacks.
    @Inject(method = {"updatePatterns()V", "readFromNBT(Lnet/minecraft/nbt/CompoundTag;)V"}, at = @At("TAIL"))
    private void eap$trackPatternChanges(CallbackInfo ci) {
        this.eap$patternSyncVersion++;
    }

    @Override
    public long eap$getPatternSyncVersion() {
        var slotCount = this.getPatternInv().size();
        if (slotCount != this.eap$patternSlotCount) {
            this.eap$patternSlotCount = slotCount;
            this.eap$patternSyncVersion++;
        }
        return this.eap$patternSyncVersion;
    }
}
