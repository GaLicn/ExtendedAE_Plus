package com.extendedae_plus.mixin.advancedae.helpers;

import appeng.api.config.Setting;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.IConfigManager;
import appeng.util.ConfigManager;
import com.extendedae_plus.api.config.EAPSettings;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingAwarePattern;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.util.smartDoubling.PatternBatchLimits;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = AdvPatternProviderLogic.class, remap = false)
public abstract class AdvPatternProviderLogicDoublingMixin implements ISmartDoublingHolder {
    @Unique private static final String EAP_PROVIDER_SCALING_LIMIT = "eap_provider_scaling_limit";

    @Shadow @Final private List<IPatternDetails> patterns;
    @Shadow @Final private ConfigManager configManager;
    @Shadow public abstract void updatePatterns();
    @Shadow public abstract void saveChanges();

    @Unique private PatternBatchLimits eap$patternBatchLimits = PatternBatchLimits.EMPTY;
    @Unique private int eap$providerScalingLimit;

    @Override
    public SmartDoublingMode eap$getSmartDoublingMode() {
        return SmartDoublingMode.get(this.configManager);
    }

    @Override
    public void eap$setSmartDoublingMode(SmartDoublingMode mode) {
        SmartDoublingMode.set(this.configManager, mode);
    }

    @Override
    public int eap$getProviderSmartDoublingLimit() {
        return this.eap$providerScalingLimit;
    }

    @Override
    public void eap$setProviderSmartDoublingLimit(int limit) {
        int value = Math.max(0, limit);
        if (this.eap$providerScalingLimit != value) {
            this.eap$providerScalingLimit = value;
            this.eap$refreshSmartDoublingSettings();
            this.saveChanges();
        }
    }

    @Override
    public int eap$getPatternSmartDoublingLimit(AEItemKey definition) {
        return this.eap$patternBatchLimits.get(definition);
    }

    @Override
    public void eap$setPatternSmartDoublingLimit(AEItemKey definition, int limit) {
        var updated = this.eap$patternBatchLimits.with(definition, limit);
        if (updated != this.eap$patternBatchLimits) {
            this.eap$patternBatchLimits = updated;
            this.eap$refreshSmartDoublingSettings();
            this.saveChanges();
        }
    }

    @Inject(method = "<init>(Lappeng/api/networking/IManagedGridNode;Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogicHost;I)V",
            at = @At("TAIL"))
    private void eap$registerSmartDoubling(IManagedGridNode mainNode, AdvPatternProviderLogicHost host, int patternInventorySize,
            CallbackInfo ci) {
        this.configManager.registerSetting(EAPSettings.SMART_DOUBLING, YesNo.NO);
        this.configManager.registerSetting(EAPSettings.SMART_DOUBLING_MODE, SmartDoublingMode.MACHINE_AWARE);
    }

    @Inject(method = "configChanged", at = @At("HEAD"))
    private void eap$onConfigChanged(IConfigManager manager, Setting<?> setting, CallbackInfo ci) {
        if (setting == EAPSettings.SMART_DOUBLING || setting == EAPSettings.SMART_DOUBLING_MODE) {
            this.eap$refreshSmartDoublingSettings();
        }
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void eap$writeSmartDoublingToNbt(CompoundTag tag, CallbackInfo ci) {
        this.eap$writeSmartDoublingLimits(tag);
    }

    @Unique
    private void eap$writeSmartDoublingLimits(CompoundTag tag) {
        tag.putInt(EAP_PROVIDER_SCALING_LIMIT, this.eap$providerScalingLimit);
        this.eap$patternBatchLimits.write(tag);
    }

    @Inject(method = "readFromNBT", at = @At("HEAD"))
    private void eap$readSmartDoublingFromNbt(CompoundTag tag, CallbackInfo ci) {
        // 库存读取可能重新发布样板，须先恢复供应器与样板的限额。
        this.eap$providerScalingLimit = Math.max(0, tag.getInt(EAP_PROVIDER_SCALING_LIMIT));
        this.eap$patternBatchLimits = PatternBatchLimits.read(tag);
        SmartDoublingMode.migrate(this.configManager, tag);
    }

    @Inject(method = "updatePatterns", at = @At("TAIL"))
    private void eap$applySmartDoublingToPatterns(CallbackInfo ci) {
        this.eap$applySmartDoublingSettings();
    }

    @Unique
    private void eap$refreshSmartDoublingSettings() {
        if (AdvPatternProviderLogic.class.equals(getClass())) {
            this.eap$applySmartDoublingSettings();
        } else {
            this.updatePatterns();
        }
    }

    @Unique
    private void eap$applySmartDoublingSettings() {
        boolean allowScaling = this.eap$getSmartDoubling();
        for (IPatternDetails details : this.patterns) {
            if (details instanceof ISmartDoublingAwarePattern aware) {
                aware.eap$setMultiplierLimit(this.eap$getEffectiveSmartDoublingLimit(details));
                aware.eap$setAllowScaling(allowScaling);
            }
        }
    }

    @Inject(method = "exportSettings(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("TAIL"))
    private void eap$exportSmartDoubling(CompoundTag output, CallbackInfo ci) {
        this.eap$getSmartDoublingMode().write(output);
        this.eap$writeSmartDoublingLimits(output);
    }

    @Inject(method = "importSettings(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/entity/player/Player;)V",
            at = @At("TAIL"))
    private void eap$importSmartDoubling(CompoundTag input, Player player, CallbackInfo ci) {
        boolean hasLimit = input.contains(EAP_PROVIDER_SCALING_LIMIT, Tag.TAG_ANY_NUMERIC);
        boolean hasMode = SmartDoublingMode.hasSettings(input);
        if (!hasLimit && !hasMode) return;

        if (hasLimit) {
            this.eap$providerScalingLimit = Math.max(0, input.getInt(EAP_PROVIDER_SCALING_LIMIT));
        }
        if (input.contains(EAPSettings.SMART_DOUBLING_MODE.getName(), Tag.TAG_STRING)) {
            this.eap$patternBatchLimits = PatternBatchLimits.read(input);
        }
        if (hasMode) {
            this.eap$setSmartDoublingMode(SmartDoublingMode.read(input));
        }
        this.eap$refreshSmartDoublingSettings();
        this.saveChanges();
    }
}
