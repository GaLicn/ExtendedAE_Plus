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
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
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
    @Shadow @Final private IConfigManager configManager;
    @Unique private PatternBatchLimits eap$patternBatchLimits = PatternBatchLimits.EMPTY;
    @Unique private int eap$providerScalingLimit = 0; // 供应器级别的上限，0 表示不限制

    @Shadow
    public IConfigManager getConfigManager() {return null;}

    @Shadow
    public void updatePatterns() {}

    @Shadow
    public abstract void saveChanges();

    @Override
    public SmartDoublingMode eap$getSmartDoublingMode() {
        return SmartDoublingMode.get(this.configManager);
    }

    @Override
    public int eap$getProviderSmartDoublingLimit() {
        return this.eap$providerScalingLimit;
    }

    @Override
    public void eap$setProviderSmartDoublingLimit(int limit) {
        if (this.eap$providerScalingLimit == limit) return;
        this.eap$providerScalingLimit = limit;
        this.eap$refreshSmartDoublingSettings();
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

    @Inject(
            method = "<init>(Lappeng/api/networking/IManagedGridNode;Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogicHost;I)V",
            at = @At("TAIL")
    )
    private void onInitTail(IManagedGridNode mainNode, AdvPatternProviderLogicHost host, int patternInventorySize, CallbackInfo ci) {
        // 供应器构建完成后注册智能翻倍设置。
        ConfigManager configManager = (ConfigManager) this.getConfigManager();
        configManager.registerSetting(EAPSettings.SMART_DOUBLING, YesNo.NO);
        configManager.registerSetting(EAPSettings.SMART_DOUBLING_MODE, SmartDoublingMode.MACHINE_AWARE);
    }

    @Inject(method = "configChanged", at = @At("HEAD"))
    private void eap$onConfigChanged(IConfigManager manager, Setting<?> setting, CallbackInfo ci) {
        if (setting == EAPSettings.SMART_DOUBLING || setting == EAPSettings.SMART_DOUBLING_MODE) {
            this.eap$refreshSmartDoublingSettings();
        }
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void eap$writeSmartDoublingToNbt(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        tag.putInt(EAP_PROVIDER_SCALING_LIMIT, this.eap$providerScalingLimit);
        this.eap$patternBatchLimits.write(tag, registries);
    }

    @Inject(method = "readFromNBT", at = @At("HEAD"))
    private void eap$readBatchLimits(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        // 读取样板库存可能触发重新发布，必须先恢复供应器与样板限额。
        this.eap$providerScalingLimit = tag.getInt(EAP_PROVIDER_SCALING_LIMIT);
        this.eap$patternBatchLimits = PatternBatchLimits.read(tag, registries);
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
        boolean allowScaling = this.eap$getSmartDoublingMode() != SmartDoublingMode.OFF;
        for (IPatternDetails details : this.patterns) {
            if (details instanceof ISmartDoublingAwarePattern aware) {
                aware.eap$setMultiplierLimit(this.eap$getEffectiveSmartDoublingLimit(details));
                aware.eap$setAllowScaling(allowScaling);
            }
        }
    }
}
