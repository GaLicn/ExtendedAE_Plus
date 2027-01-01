package com.extendedae_plus.mixin.extendedae.common.matrix;

import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCalculator;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixPart;
import com.glodblock.github.extendedae.common.me.matrix.CalculatorAssemblerMatrix;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CalculatorAssemblerMatrix.class, remap = false)
public abstract class SuperMatrixExtendedCalculatorMixin {

    @WrapOperation(method = "verifyInternalStructure",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getBlockEntity("
                    + "Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;", remap = true))
    private BlockEntity eap$checkLoadedMatrixInterior(ServerLevel level, BlockPos pos, Operation<BlockEntity> original) {
        return SuperAssemblerMatrixCalculator.getLoadedBlockEntity(level, pos);
    }

    @Inject(method = "isValidBlockEntity", at = @At("HEAD"), cancellable = true)
    private void eap$skipFormedSuperMatrixParts(BlockEntity blockEntity, CallbackInfoReturnable<Boolean> cir) {
        if (blockEntity instanceof SuperAssemblerMatrixPart part && part.eap$getSuperMatrixCluster() != null) {
            cir.setReturnValue(false);
        }
    }
}
