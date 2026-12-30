package com.extendedae_plus.mixin.extendedae.common.matrix;

import appeng.blockentity.grid.AENetworkBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixPart;
import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixGlass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 矩阵玻璃继承 AENetworkBlockEntity 的生命周期方法，由声明类在节点销毁前解除集群。
@Mixin(value = AENetworkBlockEntity.class, remap = false)
public abstract class TileAssemblerMatrixGlassLifecycleMixin {

    @Redirect(method = "onReady",
            at = @At(value = "INVOKE", target = "Lappeng/blockentity/grid/AENetworkBlockEntity;markForUpdate()V"))
    private void eap$syncMatrixStatusWithoutNeighborUpdates(AENetworkBlockEntity blockEntity) {
        if (blockEntity instanceof SuperAssemblerMatrixPart part) {
            part.eap$updateSuperMatrixStatus();
        } else {
            blockEntity.markForUpdate();
        }
    }

    @Inject(method = "onChunkUnloaded", at = @At("HEAD"), remap = false)
    private void eap$detachSuperMatrixBeforeChunkUnload(CallbackInfo ci) {
        if ((Object) this instanceof TileAssemblerMatrixGlass
                && (Object) this instanceof SuperAssemblerMatrixPart part) {
            part.eap$breakSuperMatrixCluster();
        }
    }

    @Inject(method = "setRemoved", at = @At("HEAD"), remap = true)
    private void eap$detachSuperMatrixBeforeRemoval(CallbackInfo ci) {
        if ((Object) this instanceof TileAssemblerMatrixGlass
                && (Object) this instanceof SuperAssemblerMatrixPart part) {
            part.eap$breakSuperMatrixCluster();
        }
    }
}
