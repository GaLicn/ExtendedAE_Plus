package com.extendedae_plus.mixin.minecraft;

import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCalculator;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkMap.class)
public abstract class SuperMatrixChunkMapMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @Inject(method = "onFullChunkStatusChange", at = @At("TAIL"))
    private void eap$scheduleSuperMatrixChunkCheck(ChunkPos pos, FullChunkStatus status, CallbackInfo ci) {
        // 保留在区块缓存中的矩阵可能重新达到 FULL 而不再触发 NeoForge 的区块加载事件。
        SuperAssemblerMatrixCalculator.scheduleChunkStatusChange(this.level, pos);
    }
}
