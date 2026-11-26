package com.extendedae_plus.mixin.advancedae.crafting;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ICraftingInventory;
import appeng.me.service.CraftingService;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingAwarePattern;
import com.extendedae_plus.config.ModConfig;
import com.extendedae_plus.content.matrix.supermatrix.MatrixToolBatch;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixBlockEntity;
import com.extendedae_plus.mixin.advancedae.accessor.AdvCraftingCPULogicAccessor;
import com.extendedae_plus.mixin.advancedae.accessor.AdvExecutingCraftingJobAccessor;
import com.extendedae_plus.mixin.advancedae.accessor.AdvExecutingCraftingJobTaskProgressAccessor;
import com.extendedae_plus.util.crafting.StrictMolecularAssemblerPattern;
import com.extendedae_plus.util.smartDoubling.AdaptiveBatchLimitTracker;
import com.extendedae_plus.util.smartDoubling.AdaptiveBatchPreparation;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.LinkedHashMap;
import java.util.Map;

@Mixin(value = AdvCraftingCPULogic.class, remap = false)
public abstract class AdvCraftingCPULogicSmartDoublingMixin {
    @Unique private IPatternDetails eap$activePattern;
    @Unique private IPatternDetails eap$executionPattern;
    @Unique private @Nullable MatrixToolBatch eap$toolBatch;
    @Unique private int eap$remainingDispatches;
    @Unique private boolean eap$dispatchingTool;
    @Unique private long eap$batchMultiplier = 1L;
    @Unique private AdaptiveBatchLimitTracker eap$batchLimits = new AdaptiveBatchLimitTracker();

    @Inject(method = "executeCrafting", at = @At("HEAD"))
    private void eap$resetBatchContext(int maxPatterns, CraftingService craftingService,
            IEnergyService energyService, Level level, CallbackInfoReturnable<Integer> cir) {
        this.eap$batchLimits.beginJob(this.eap$getJob());
        this.eap$remainingDispatches = maxPatterns;
        this.eap$dispatchingTool = false;
        this.eap$clearBatchContext();
    }

    @ModifyReturnValue(method = "executeCrafting", at = @At("RETURN"))
    private int eap$finishDispatch(int pushedPatterns, int maxPatterns) {
        this.eap$clearBatchContext();
        return Math.max(pushedPatterns, maxPatterns - this.eap$remainingDispatches);
    }

    // 当前任务完成时 CPU 直接进入下一项，因此外层迭代也须检查本轮剩余额度。
    @ModifyExpressionValue(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Ljava/util/Iterator;hasNext()Z", ordinal = 0))
    private boolean eap$hasDispatchCapacity(boolean hasNext) {
        return hasNext && (!this.eap$dispatchingTool || this.eap$remainingDispatches > 0);
    }

    @WrapOperation(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/execution/CraftingCpuHelper;extractPatternInputs(Lappeng/api/crafting/IPatternDetails;Lappeng/crafting/inv/ICraftingInventory;Lnet/minecraft/world/level/Level;Lappeng/api/stacks/KeyCounter;Lappeng/api/stacks/KeyCounter;)[Lappeng/api/stacks/KeyCounter;"))
    private KeyCounter[] eap$extractAdaptiveBatch(IPatternDetails details, ICraftingInventory inventory,
            Level level, KeyCounter expectedOutputs, KeyCounter expectedContainerItems,
            Operation<KeyCounter[]> original) {
        if (!this.eap$dispatchingTool && ModConfig.INSTANCE.smartScalingCycleBatchingEnable
                && details instanceof StrictMolecularAssemblerPattern strict && strict.hasReusableToolInput()) {
            this.eap$dispatchingTool = true;
        }
        if (this.eap$dispatchingTool && this.eap$remainingDispatches <= 0) return null;
        this.eap$activePattern = details;
        this.eap$executionPattern = details;
        this.eap$batchMultiplier = 1L;
        this.eap$toolBatch = null;

        KeyCounter[] oneCraftInputs = original.call(details, inventory, level, expectedOutputs, expectedContainerItems);
        if (oneCraftInputs == null || !ModConfig.INSTANCE.smartScalingCycleBatchingEnable
                || !(details instanceof ISmartDoublingAwarePattern aware)) {
            return oneCraftInputs;
        }

        var job = this.eap$getJob();
        if (job == null) {
            return oneCraftInputs;
        }
        var jobAccessor = (AdvExecutingCraftingJobAccessor) (Object) job;
        var tasks = jobAccessor.eap$getAdvTasks();
        Object taskValue = tasks.get(details);
        if (taskValue == null) {
            return oneCraftInputs;
        }

        long remainingCrafts = ((AdvExecutingCraftingJobTaskProgressAccessor) taskValue).eap$getAdvValue();
        if (remainingCrafts <= 1L) {
            return oneCraftInputs;
        }

        var finalOutput = jobAccessor.eap$getAdvFinalOutput();
        if (details instanceof StrictMolecularAssemblerPattern strict && !expectedContainerItems.isEmpty()) {
            this.eap$toolBatch = MatrixToolBatch.offer(strict, oneCraftInputs, inventory, expectedOutputs,
                    expectedContainerItems, Math.min(remainingCrafts, this.eap$remainingDispatches), tasks,
                    value -> ((AdvExecutingCraftingJobTaskProgressAccessor) value).eap$getAdvValue(),
                    finalOutput == null ? null : finalOutput.what());
            return oneCraftInputs;
        }
        if (!aware.eap$allowScaling()) return oneCraftInputs;

        Map<IPatternDetails, Long> taskCrafts = new LinkedHashMap<>();
        for (var task : tasks.entrySet()) {
            taskCrafts.put(task.getKey(),
                    ((AdvExecutingCraftingJobTaskProgressAccessor) task.getValue()).eap$getAdvValue());
        }

        AdaptiveBatchPreparation.PreparedBatch batch = AdaptiveBatchPreparation.prepare(
                details, remainingCrafts, aware.eap$getMultiplierLimit(),
                ModConfig.INSTANCE.smartScalingMaxMultiplier, this.eap$batchLimits.getLimit(details),
                finalOutput == null ? null : finalOutput.what(), oneCraftInputs, expectedOutputs,
                expectedContainerItems, inventory, level, taskCrafts);
        if (batch == null) return oneCraftInputs;

        expectedOutputs.clear();
        expectedOutputs.addAll(batch.outputs());
        expectedContainerItems.clear();
        expectedContainerItems.addAll(batch.containerItems());
        this.eap$executionPattern = batch.pattern();
        this.eap$batchMultiplier = batch.multiplier();
        return batch.inputs();
    }

    @WrapOperation(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"))
    private boolean eap$pushAdaptiveBatch(ICraftingProvider provider, IPatternDetails details,
            KeyCounter[] inputHolder, Operation<Boolean> original) {
        if (this.eap$toolBatch != null && provider instanceof SuperAssemblerMatrixBlockEntity matrix) {
            int crafts = matrix.pushWithToolBatch(this.eap$toolBatch, () -> original.call(provider, details, inputHolder));
            this.eap$batchMultiplier = Math.max(1, crafts);
            this.eap$remainingDispatches -= crafts;
            return crafts > 0;
        }
        IPatternDetails executionPattern = details;
        if (details == this.eap$activePattern && this.eap$batchMultiplier > 1L) {
            executionPattern = this.eap$executionPattern;
        }
        boolean accepted = original.call(provider, executionPattern, inputHolder);
        if (accepted) this.eap$remainingDispatches--;
        if (details == this.eap$activePattern) {
            if (accepted) this.eap$batchLimits.recordAccepted(details, this.eap$batchMultiplier);
            else if (this.eap$batchMultiplier > 1L) this.eap$batchLimits.recordRejected(details, this.eap$batchMultiplier);
        }
        return accepted;
    }

    @ModifyExpressionValue(method = "executeCrafting", at = @At(value = "FIELD",
            target = "Lnet/pedroksl/advanced_ae/common/logic/ExecutingCraftingJob$TaskProgress;value:J",
            opcode = Opcodes.GETFIELD, ordinal = 1))
    private long eap$subtractLogicalBatchSize(long currentValue) {
        return currentValue - (this.eap$batchMultiplier - 1L);
    }

    @Unique
    private @Nullable ExecutingCraftingJob eap$getJob() {
        return ((AdvCraftingCPULogicAccessor) (Object) this).eap$getAdvJob();
    }

    @Unique
    private void eap$clearBatchContext() {
        this.eap$toolBatch = null;
        this.eap$activePattern = null;
        this.eap$executionPattern = null;
        this.eap$batchMultiplier = 1L;
        this.eap$batchLimits.clearWhenIdle(this.eap$getJob());
    }
}
