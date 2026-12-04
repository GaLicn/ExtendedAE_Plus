package com.extendedae_plus.mixin.ae2.autopattern;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.me.service.CraftingService;
import com.extendedae_plus.util.smartDoubling.MachineBatchPlans;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@Mixin(value = CraftingService.class, remap = false)
public abstract class CraftingServiceBatchPlanMixin {
    @WrapOperation(method = "beginCraftingCalculation", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/ExecutorService;submit(Ljava/util/concurrent/Callable;)Ljava/util/concurrent/Future;"))
    private Future<ICraftingPlan> eap$finishPlanOnServer(ExecutorService pool, Callable<ICraftingPlan> calculation,
            Operation<Future<ICraftingPlan>> original, Level level, ICraftingSimulationRequester requester,
            AEKey output, long amount, CalculationStrategy strategy) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return original.call(pool, calculation);
        }
        var result = MachineBatchPlans.calculation(calculation, (CraftingService) (Object) this, serverLevel,
                requester);
        original.call(pool, Executors.callable(result, null));
        return result;
    }
}
