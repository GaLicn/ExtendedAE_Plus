package com.extendedae_plus.mixin.ae2;

import appeng.me.cluster.MBCalculator;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCalculator;
import com.glodblock.github.extendedae.common.me.matrix.CalculatorAssemblerMatrix;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = MBCalculator.class, remap = false)
public abstract class SuperMatrixMultiblockCalculatorMixin {

    @WrapOperation(method = {"isValidBlockEntityAt", "verifyUnownedRegionInner"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getBlockEntity("
                    + "Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;", remap = true),
            require = 0)
    private BlockEntity eap$checkLoadedMatrixBoundary(Level level, BlockPos pos, Operation<BlockEntity> original) {
        if ((Object) this instanceof CalculatorAssemblerMatrix && level instanceof ServerLevel serverLevel) {
            return SuperAssemblerMatrixCalculator.getLoadedBlockEntity(serverLevel, pos);
        }
        return original.call(level, pos);
    }

    @WrapOperation(method = "verifyUnownedRegionInner",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getBlockEntity("
                    + "Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;", remap = true),
            require = 0)
    private BlockEntity eap$checkLoadedServerMatrixBoundary(ServerLevel level, BlockPos pos,
            Operation<BlockEntity> original) {
        return (Object) this instanceof CalculatorAssemblerMatrix
                ? SuperAssemblerMatrixCalculator.getLoadedBlockEntity(level, pos) : original.call(level, pos);
    }
}
