package com.extendedae_plus.content.matrix.supermatrix;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

public interface SuperAssemblerMatrixPart {

    // 成型与供电状态不改变方块形状，跳过邻居形状更新以避免读取未加载区块。
    int STATUS_UPDATE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    BlockPos eap$getSuperMatrixPos();

    @Nullable
    Level eap$getSuperMatrixLevel();

    @Nullable
    SuperAssemblerMatrixCluster eap$getSuperMatrixCluster();

    void eap$setSuperMatrixCluster(@Nullable SuperAssemblerMatrixCluster cluster);

    void eap$updateSuperMatrixStatus();

    default void eap$breakSuperMatrixCluster() {
        var cluster = this.eap$getSuperMatrixCluster();
        if (cluster != null) {
            cluster.destroy();
        }
    }

    default void eap$destroySuperMatrixClusterQuietly() {
        var cluster = this.eap$getSuperMatrixCluster();
        if (cluster != null) {
            // 区块卸载时先静默拆掉超级矩阵引用，避免 AE 节点销毁时继续追踪整组多方块。
            cluster.destroyQuietly();
        }
    }
}
