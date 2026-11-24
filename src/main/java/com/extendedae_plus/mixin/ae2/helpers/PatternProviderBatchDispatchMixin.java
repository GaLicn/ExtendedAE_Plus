package com.extendedae_plus.mixin.ae2.helpers;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.util.IConfigManager;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Set;

@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderBatchDispatchMixin implements IMachineBatchProvider {
    @Shadow @Final private PatternProviderLogicHost host;
    @Shadow @Final private IConfigManager configManager;
    @Shadow @Final private Set<AEKey> patternInputs;

    @Shadow public abstract boolean isBlocking();
    @Shadow private Set<Direction> getActiveSides() { throw new AssertionError(); }
    @Shadow private PatternProviderTarget findAdapter(Direction side) { throw new AssertionError(); }
    @Shadow private void addToSendList(AEKey what, long amount) { throw new AssertionError(); }

    @Override
    public long eap$currentBatchCapacity(IPatternDetails base, long requested) {
        if (!ProviderBatchTargets.usesItemDispatch(getClass(), PatternProviderLogic.class)) return -1;
        return ProviderBatchTargets.capacity(host.getBlockEntity(), configManager, (ISmartDoublingHolder) this,
                this::getActiveSides, this::findAdapter, isBlocking(), patternInputs, base, requested);
    }

    @WrapOperation(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lappeng/helpers/patternprovider/PatternProviderLogic;adapterAcceptsAll(Lappeng/helpers/patternprovider/PatternProviderTarget;[Lappeng/api/stacks/KeyCounter;)Z"))
    private boolean eap$planBatch(PatternProviderLogic owner, PatternProviderTarget adapter, KeyCounter[] held,
            Operation<Boolean> original, IPatternDetails pattern, KeyCounter[] inputs,
            @Local(ordinal = 0) Direction side, @Share("eapBatch") LocalRef<Dispatch> planned) {
        var dispatch = ProviderBatchTargets.prepare(host.getBlockEntity(), configManager, side, pattern, held);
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
            dispatch.layout().commit(dispatch.handler(), this::addToSendList);
        }
    }
}
