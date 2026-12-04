package com.extendedae_plus.mixin.ae2.menu;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.extendedae_plus.util.smartDoubling.MachineBatchPlans;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.Future;

@Mixin(value = CraftConfirmMenu.class, remap = false)
public abstract class CraftConfirmMenuBatchPlanMixin {
    @WrapOperation(method = "planJob", at = @At(value = "INVOKE", target =
            "Lappeng/api/networking/crafting/ICraftingService;beginCraftingCalculation(Lnet/minecraft/world/level/Level;Lappeng/api/networking/crafting/ICraftingSimulationRequester;Lappeng/api/stacks/AEKey;JLappeng/api/networking/crafting/CalculationStrategy;)Ljava/util/concurrent/Future;"))
    private Future<ICraftingPlan> eap$planForConfirmation(ICraftingService service, Level level,
            ICraftingSimulationRequester requester, AEKey output, long amount, CalculationStrategy strategy,
            Operation<Future<ICraftingPlan>> original) {
        return MachineBatchPlans.fromConfirmMenu(requester,
                () -> original.call(service, level, requester, output, amount, strategy));
    }
}
