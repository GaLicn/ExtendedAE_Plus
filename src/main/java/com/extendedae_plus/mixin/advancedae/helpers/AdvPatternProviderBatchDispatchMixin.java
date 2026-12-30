package com.extendedae_plus.mixin.advancedae.helpers;

import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.util.IConfigManager;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.util.smartDoubling.PendingMachineBatch;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.compat.AdvancedAEScaledPatternBridge;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Capacity;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;
import net.pedroksl.advanced_ae.common.patterns.IAdvPatternDetails;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

@Mixin(value = AdvPatternProviderLogic.class, remap = false)
public abstract class AdvPatternProviderBatchDispatchMixin implements IMachineBatchProvider {
    @Shadow @Final private IManagedGridNode mainNode;
    @Shadow @Final private AdvPatternProviderLogicHost host;
    @Shadow @Final private IConfigManager configManager;
    @Shadow @Final private Set<AEKey> patternInputs;
    @Shadow @Final private List<GenericStack> sendList;
    @Shadow private Direction sendDirection;
    @Unique private PendingMachineBatch eap$pendingBatch;

    @Shadow public abstract boolean isBlocking();
    @Shadow public abstract LockCraftingMode getCraftingLockedReason();
    @Shadow public abstract void saveChanges();
    @Shadow private Set<Direction> getActiveSides() { throw new AssertionError(); }
    @Shadow private PatternProviderTarget findAdapter(Direction side) { throw new AssertionError(); }
    @Shadow private void addToSendList(AEKey what, long amount) { throw new AssertionError(); }

    @Override
    public long eap$currentBatchCapacity(IPatternDetails base, long requested) {
        return eap$measureBatch(base, requested, false).copies();
    }

    @Override
    public boolean eap$canDispatch() {
        return !ProviderBatchTargets.usesItemDispatch(getClass(), AdvPatternProviderLogic.class) || eap$isActiveAndUnlocked();
    }

    @Unique
    private boolean eap$isActiveAndUnlocked() {
        return this.mainNode.isActive() && getCraftingLockedReason() == LockCraftingMode.NONE;
    }

    @Override
    public Capacity eap$quoteBatch(IPatternDetails base, long requested) {
        return eap$measureBatch(base, requested, true);
    }

    @Unique
    private Capacity eap$measureBatch(IPatternDetails base, long requested, boolean retainLayouts) {
        if (!ProviderBatchTargets.usesItemDispatch(getClass(), AdvPatternProviderLogic.class)) {
            return Capacity.withoutLayout(-1);
        }
        if (!eap$isActiveAndUnlocked()) return Capacity.withoutLayout(0);
        return ProviderBatchTargets.capacity(host.getBlockEntity(), configManager, (ISmartDoublingHolder) this,
                this::getActiveSides, this::findAdapter, isBlocking(), patternInputs, base, requested, retainLayouts,
                eap$inputAdapter(base, false));
    }

    @WrapOperation(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lnet/pedroksl/advanced_ae/common/patterns/IAdvPatternDetails;directionalInputsSet()Z"))
    private boolean eap$hasAssignedFace(IAdvPatternDetails pattern, Operation<Boolean> original) {
        if (SmartDoublingMode.get(configManager) == SmartDoublingMode.MACHINE_AWARE
                && pattern instanceof AdvProcessingPattern advanced) {
            return AdvancedAEScaledPatternBridge.hasAssignedSide(advanced);
        }
        return original.call(pattern);
    }

    @WrapOperation(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogic;adapterAcceptsAll(Lappeng/helpers/patternprovider/PatternProviderTarget;[Lappeng/api/stacks/KeyCounter;)Z"))
    private boolean eap$planBatch(AdvPatternProviderLogic owner, PatternProviderTarget adapter, KeyCounter[] held,
            Operation<Boolean> original, IPatternDetails pattern, KeyCounter[] inputs,
            @Local(ordinal = 0) Direction side, @Share("eapBatch") LocalRef<Dispatch> planned) {
        var dispatch = ProviderBatchTargets.prepare(host.getBlockEntity(), configManager, side, pattern, held, adapter,
                eap$inputAdapter(pattern, true));
        planned.set(dispatch);
        return dispatch == null ? original.call(owner, adapter, held) : dispatch != Dispatch.REJECTED;
    }

    @WrapOperation(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lappeng/api/crafting/IPatternDetails;pushInputsToExternalInventory([Lappeng/api/stacks/KeyCounter;Lappeng/api/crafting/IPatternDetails$PatternInputSink;)V"))
    private void eap$insertBatch(IPatternDetails pattern, KeyCounter[] held, IPatternDetails.PatternInputSink sink,
            Operation<Void> original, @Share("eapBatch") LocalRef<Dispatch> planned) {
        var dispatch = planned.get();
        if (dispatch == null) {
            original.call(pattern, held, sink);
        } else {
            dispatch.commit(this::addToSendList);
            if (!this.sendList.isEmpty()) {
                this.eap$pendingBatch = dispatch.pendingBatch(pattern);
                this.saveChanges();
            }
        }
    }

    @Inject(method = "sendStacksOut", at = @At("HEAD"), cancellable = true)
    private void eap$retryMachineBatch(CallbackInfoReturnable<Boolean> cir) {
        if (this.eap$pendingBatch == null || this.sendDirection == null) return;
        var side = this.sendDirection;
        boolean sent = this.eap$pendingBatch.retry(this.host.getBlockEntity(), side, this.sendList, () -> findAdapter(side));
        if (this.sendList.isEmpty()) {
            this.sendDirection = null;
            this.eap$pendingBatch = null;
        }
        if (sent) this.saveChanges();
        cir.setReturnValue(sent);
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void eap$writePendingBatch(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (this.eap$pendingBatch != null) this.eap$pendingBatch.write(tag, registries);
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"))
    private void eap$readPendingBatch(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        this.eap$pendingBatch = this.sendList.isEmpty() ? null : PendingMachineBatch.read(tag, registries);
    }

    @Inject(method = "clearContent", at = @At("TAIL"))
    private void eap$clearPendingBatch(CallbackInfo ci) {
        this.eap$pendingBatch = null;
    }
}
