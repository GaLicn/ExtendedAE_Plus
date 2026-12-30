package com.extendedae_plus.mixin.ae2.autopattern;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ICraftingInventory;
import appeng.me.service.CraftingService;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.extendedae_plus.mixin.ae2.accessor.ExecutingCraftingJobAccessor;
import com.extendedae_plus.mixin.ae2.accessor.ExecutingCraftingJobTaskProgressAccessor;
import com.extendedae_plus.config.ModConfig;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.content.matrix.supermatrix.MatrixToolBatch;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixBlockEntity;
import com.extendedae_plus.util.VirtualCraftingHelper;
import com.extendedae_plus.util.crafting.StrictMolecularAssemblerPattern;
import com.extendedae_plus.util.smartDoubling.AdaptiveBatchLimitTracker;
import com.extendedae_plus.util.smartDoubling.CpuBatchDispatch;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalDoubleRef;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Iterator;

/** 按当前供应器的实际容量派发完整配方，并按实发份数更新 CPU 进度。 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicSmartDoublingMixin {
    // 多目标选择器会跳过已由其他 Mixin 覆盖的方法；描述符限定为 AE2 的派发签名。
    @Unique private static final String ORIGINAL_EXECUTE_CRAFTING =
            "executeCrafting*(ILappeng/me/service/CraftingService;Lappeng/api/networking/energy/IEnergyService;"
                    + "Lnet/minecraft/world/level/Level;)I";

    @Shadow @Nullable private ExecutingCraftingJob job;
    @Shadow @Final private CraftingCPUCluster cluster;
    @Unique private final AdaptiveBatchLimitTracker eap$rounds = new AdaptiveBatchLimitTracker();
    @Unique @Nullable private CpuBatchDispatch eap$batch;
    @Unique @Nullable private MatrixToolBatch eap$toolBatch;
    @Unique private int eap$remainingDispatches;
    @Unique private long eap$acceptedCopies;

    @Inject(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At("HEAD"))
    private void eap$beginDispatch(int maxPatterns, CraftingService service, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        this.eap$remainingDispatches = maxPatterns;
    }

    // 当前任务完成时 CPU 直接进入下一项，外层迭代也须检查本轮剩余额度。
    @ModifyExpressionValue(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At(value = "INVOKE",
            target = "Ljava/util/Iterator;hasNext()Z", ordinal = 0))
    private boolean eap$hasDispatchCapacity(boolean hasNext) {
        return hasNext && this.eap$remainingDispatches > 0;
    }

    @WrapOperation(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At(value = "INVOKE",
            target = "Lappeng/crafting/execution/CraftingCpuHelper;extractPatternInputs(Lappeng/api/crafting/IPatternDetails;Lappeng/crafting/inv/ICraftingInventory;Lnet/minecraft/world/level/Level;Lappeng/api/stacks/KeyCounter;Lappeng/api/stacks/KeyCounter;)[Lappeng/api/stacks/KeyCounter;"))
    private KeyCounter[] eap$takeOneCraft(IPatternDetails pattern, ICraftingInventory inventory, Level level,
            KeyCounter outputs, KeyCounter containers, Operation<KeyCounter[]> original) {
        this.eap$batch = null;
        this.eap$toolBatch = null;
        this.eap$acceptedCopies = 1;
        var toolPattern = pattern instanceof StrictMolecularAssemblerPattern strict
                && ModConfig.INSTANCE.smartScalingCycleBatchingEnable && strict.hasReusableToolInput() ? strict : null;
        if (this.eap$remainingDispatches <= 0) return null;

        KeyCounter[] one = original.call(pattern, inventory, level, outputs, containers);
        if (one != null && this.job != null) {
            var job = (ExecutingCraftingJobAccessor) (Object) this.job;
            var finalOutput = job.extendedae_plus$getFinalOutput();
            var tasks = job.extendedae_plus$getTasks();
            if (toolPattern != null) {
                var task = tasks.get(pattern);
                if (task != null && !containers.isEmpty()) {
                    this.eap$toolBatch = MatrixToolBatch.offer(toolPattern, one, inventory, outputs, containers,
                            Math.min(task.extendedae_plus$getValue(), this.eap$remainingDispatches), tasks,
                            ExecutingCraftingJobTaskProgressAccessor::extendedae_plus$getValue, finalOutput == null ? null : finalOutput.what());
                }
            } else {
                this.eap$batch = CpuBatchDispatch.start(pattern, one, outputs, containers, inventory, level,
                        tasks, ExecutingCraftingJobTaskProgressAccessor::extendedae_plus$getValue, finalOutput == null ? null : finalOutput.what());
            }
        }
        return one;
    }

    @WrapOperation(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lappeng/crafting/execution/CraftingCpuHelper;extractPatternInputs(Lappeng/api/crafting/IPatternDetails;Lappeng/crafting/inv/ICraftingInventory;Lnet/minecraft/world/level/Level;Lappeng/api/stacks/KeyCounter;Lappeng/api/stacks/KeyCounter;)[Lappeng/api/stacks/KeyCounter;"))
    private KeyCounter[] eap$takeForNextProvider(IPatternDetails pattern, ICraftingInventory inventory, Level level,
            KeyCounter outputs, KeyCounter containers, Operation<KeyCounter[]> original,
            @Local(ordinal = 1) Iterator<?> providers) {
        if (!providers.hasNext()) return null;
        return original.call(pattern, inventory, level, outputs, containers);
    }

    @WrapOperation(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;isBusy()Z"))
    private boolean eap$checkMachine(ICraftingProvider provider, Operation<Boolean> original,
            int maxPatterns, CraftingService service, IEnergyService energy, Level level) {
        return original.call(provider)
                || (provider instanceof IMachineBatchProvider machine && !machine.eap$canDispatch())
                || (this.eap$batch != null
                && !this.eap$batch.select(provider, service, energy, this.eap$rounds));
    }

    @WrapOperation(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lappeng/api/networking/energy/IEnergyService;extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D"))
    private double eap$simulateBatchPower(IEnergyService energy, double perCraft, Actionable action,
            PowerMultiplier multiplier, Operation<Double> original, @Local LocalDoubleRef patternPower) {
        var batch = this.eap$batch;
        if (batch == null || batch.copies() <= 1) return original.call(energy, perCraft, action, multiplier);

        double requested = perCraft * batch.copies();
        double supplied = original.call(energy, requested, action, multiplier);
        batch.limitByPower(perCraft, requested, supplied);
        double charge = perCraft * batch.copies();
        patternPower.set(charge);
        return charge == requested ? supplied : original.call(energy, charge, action, multiplier);
    }

    @WrapOperation(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"))
    private boolean eap$pushBatch(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs,
            Operation<Boolean> original) {
        if (this.eap$toolBatch != null && provider instanceof SuperAssemblerMatrixBlockEntity matrix) {
            int crafts = matrix.pushWithToolBatch(this.eap$toolBatch, () -> VirtualCraftingHelper.withDispatch(
                    this.cluster, pattern, 1, () -> original.call(provider, pattern, inputs)));
            this.eap$remainingDispatches -= crafts;
            if (crafts > 0) this.eap$acceptedCopies = crafts;
            return crafts > 0;
        }
        var batch = this.eap$batch;
        boolean accepted;
        if (batch == null) {
            accepted = VirtualCraftingHelper.withDispatch(this.cluster, pattern, 1, () -> original.call(provider, pattern, inputs));
        } else {
            accepted = batch.push((scaled, held) -> VirtualCraftingHelper.withDispatch(this.cluster, pattern,
                    batch.copies(), () -> original.call(provider, scaled, held)));
            batch.recordResult(this.eap$rounds, provider, accepted);
        }
        if (accepted) {
            this.eap$remainingDispatches--;
            this.eap$acceptedCopies = batch == null ? 1 : batch.copies();
        }
        return accepted;
    }

    @ModifyExpressionValue(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At(value = "FIELD",
            target = "Lappeng/crafting/execution/ExecutingCraftingJob$TaskProgress;value:J",
            opcode = Opcodes.GETFIELD, ordinal = 1))
    private long eap$subtractAcceptedCopies(long previous) {
        return previous - (this.eap$acceptedCopies - 1);
    }

    @ModifyReturnValue(method = ORIGINAL_EXECUTE_CRAFTING, require = 0, expect = 0, at = @At("RETURN"))
    private int eap$finishDispatch(int pushedPatterns, int maxPatterns) {
        this.eap$batch = null;
        this.eap$toolBatch = null;
        return Math.max(pushedPatterns, maxPatterns - this.eap$remainingDispatches);
    }
}
