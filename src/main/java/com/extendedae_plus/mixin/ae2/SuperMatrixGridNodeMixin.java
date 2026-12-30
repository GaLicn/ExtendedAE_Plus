package com.extendedae_plus.mixin.ae2;

import appeng.api.networking.IGridNode;
import appeng.me.InWorldGridNode;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCalculator;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixPart;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = InWorldGridNode.class, remap = false)
public abstract class SuperMatrixGridNodeMixin {

    @WrapOperation(method = "findInWorldConnections",
            at = @At(value = "INVOKE", target = "Lappeng/api/networking/GridHelper;getExposedNode("
                    + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/core/Direction;)Lappeng/api/networking/IGridNode;"))
    private IGridNode eap$lookUpLoadedMatrixNeighbor(Level level, BlockPos pos, Direction side,
            Operation<IGridNode> original) {
        var node = (InWorldGridNode) (Object) this;
        if (node.getOwner() instanceof SuperAssemblerMatrixPart && level instanceof ServerLevel serverLevel
                && SuperAssemblerMatrixCalculator.getLoadedChunk(serverLevel, pos) == null) {
            return null;
        }
        return original.call(level, pos, side);
    }
}
