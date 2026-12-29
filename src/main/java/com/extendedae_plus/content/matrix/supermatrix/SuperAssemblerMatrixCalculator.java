package com.extendedae_plus.content.matrix.supermatrix;

import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixBase;
import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixGlass;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunk.EntityCreationType;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

public final class SuperAssemblerMatrixCalculator {

    private static final int MAX_PARTS_TO_SCAN = 4096;
    private static final int MIN_DELTA = 2;
    private static final int MAX_AXIS_LENGTH = 9;
    private static final int UPLOAD_CORE_CHUNK_MARGIN = 7;
    private static final Map<ServerLevel, LongOpenHashSet> PENDING_RECALCULATIONS = new IdentityHashMap<>();

    private SuperAssemblerMatrixCalculator() {
    }

    /** 将同一刻内的方块事件合并，避免巨构在一次搭建中重复完整校验。 */
    public static void scheduleRecalculate(ServerLevel level, BlockPos start) {
        PENDING_RECALCULATIONS.computeIfAbsent(level, ignored -> new LongOpenHashSet()).add(start.asLong());
    }

    /** 仅结构部件变化时触发重算，忽略相邻机器和红石的普通方块更新。 */
    public static void scheduleAfterNeighborChange(ServerLevel level, BlockPos start, BlockPos changedPos) {
        if (isStructureComponent(getLoadedBlockEntity(level, changedPos))) {
            scheduleRecalculate(level, start);
        }
    }

    public static void scheduleUltimateAfterChunkLoad(ServerLevel level, ChunkAccess chunk) {
        var loadedPos = chunk.getPos();
        if (!scheduleChunkUploadCores(level, chunk, loadedPos)) {
            return;
        }

        // 终极结构水平尺寸为 14×14，框架所在区块加载后会重新校验相邻区块中的上传核心。
        var chunkSource = level.getChunkSource();
        for (int offsetX = -1; offsetX <= 1; offsetX++) {
            for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                if (offsetX == 0 && offsetZ == 0) {
                    continue;
                }
                var neighbor = chunkSource.getChunkNow(loadedPos.x + offsetX, loadedPos.z + offsetZ);
                if (neighbor != null) {
                    scheduleChunkUploadCores(level, neighbor, loadedPos);
                }
            }
        }
    }

    private static boolean scheduleChunkUploadCores(ServerLevel level, ChunkAccess chunk, ChunkPos loadedPos) {
        var uploadCore = ModBlocks.ASSEMBLER_MATRIX_UPLOAD_CORE.get();
        var frame = ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get();
        boolean hasFrame = false;
        for (var pos : chunk.getBlockEntitiesPos()) {
            // 区块加载事件可能早于方块实体初始化，通过方块状态识别结构部件。
            var state = chunk.getBlockState(pos);
            if (state.is(uploadCore)) {
                if (pos.getX() >= loadedPos.getMinBlockX() - UPLOAD_CORE_CHUNK_MARGIN
                        && pos.getX() <= loadedPos.getMaxBlockX() + UPLOAD_CORE_CHUNK_MARGIN
                        && pos.getZ() >= loadedPos.getMinBlockZ() - UPLOAD_CORE_CHUNK_MARGIN
                        && pos.getZ() <= loadedPos.getMaxBlockZ() + UPLOAD_CORE_CHUNK_MARGIN) {
                    scheduleRecalculate(level, pos);
                }
            } else if (state.is(frame)) {
                hasFrame = true;
            }
        }
        return hasFrame;
    }

    public static void clearScheduledRecalculations(ServerLevel level) {
        PENDING_RECALCULATIONS.remove(level);
    }

    /** 在世界刻末尾只检查每个连通结构一次。 */
    public static void processScheduledRecalculations(ServerLevel level) {
        var pending = PENDING_RECALCULATIONS.remove(level);
        if (pending == null || pending.isEmpty()) {
            return;
        }

        while (!pending.isEmpty()) {
            long start = pending.iterator().nextLong();
            pending.remove(start);
            var startPos = BlockPos.of(start);
            if (getLoadedChunk(level, startPos) == null) {
                continue;
            }
            // 上传核心是终极结构的固定锚点，直接校验可覆盖稀疏结构中不相连的部件。
            if (tryFormUltimate(level, UltimateSuperAssemblerMatrixStructure.findMatchAtUploadCore(level, startPos))) {
                continue;
            }
            var positions = collectConnectedPositions(level, start);
            pending.removeAll(positions);
            recalculate(level, positions);
        }
    }

    private static void recalculate(ServerLevel level, LongOpenHashSet positions) {
        if (positions.isEmpty()) {
            return;
        }

        if (tryFormUltimate(level, UltimateSuperAssemblerMatrixStructure.findMatch(level, positions))) {
            return;
        }

        var min = min(positions);
        var max = max(positions);
        if (!areChunksLoaded(level, min, max)) {
            return;
        }
        var parts = collectSuperParts(level, positions);
        var cluster = verifyAndCreate(level, min, max);
        if (cluster == null) {
            clear(parts);
            return;
        }
        if (isAlreadyFormed(parts)) {
            return;
        }

        form(level, parts, min, max, cluster);
    }

    /** 供固定结构的一键搭建器在全部方块落位后立即完成成型。 */
    public static boolean formUltimate(ServerLevel level, BlockPos origin) {
        return UltimateSuperAssemblerMatrixStructure.matchesAt(level, origin)
                && tryFormUltimate(level, new UltimateSuperAssemblerMatrixStructure.Match(origin));
    }

    private static boolean tryFormUltimate(ServerLevel level, @Nullable UltimateSuperAssemblerMatrixStructure.Match match) {
        if (match == null) {
            return false;
        }

        var parts = collectSuperParts(level, match.origin(), match.max());
        if (!isAlreadyFormed(parts)) {
            form(level, parts, match.origin(), match.max(),
                    SuperAssemblerMatrixCluster.ultimate(match.origin(), match.max()));
        }
        return true;
    }

    private static void form(ServerLevel level, Set<SuperAssemblerMatrixPart> parts, BlockPos min, BlockPos max,
            SuperAssemblerMatrixCluster cluster) {
        destroyExisting(parts);
        for (var pos : BlockPos.betweenClosed(min, max)) {
            var part = asPart(getLoadedBlockEntity(level, pos));
            if (part != null) {
                cluster.addPart(part);
            }
        }
        cluster.done();
    }

    private static LongOpenHashSet collectConnectedPositions(ServerLevel level, long start) {
        var result = new LongOpenHashSet();
        var visited = new LongOpenHashSet();
        var queue = new LongArrayFIFOQueue();
        var position = new BlockPos.MutableBlockPos();
        queue.enqueue(start);

        while (!queue.isEmpty() && result.size() < MAX_PARTS_TO_SCAN) {
            long packedPosition = queue.dequeueLong();
            if (!visited.add(packedPosition)) {
                continue;
            }
            position.set(packedPosition);
            if (!isStructureComponent(getLoadedBlockEntity(level, position))) {
                continue;
            }
            result.add(packedPosition);
            for (var direction : Direction.values()) {
                queue.enqueue(BlockPos.asLong(position.getX() + direction.getStepX(),
                        position.getY() + direction.getStepY(), position.getZ() + direction.getStepZ()));
            }
        }
        return result;
    }

    private static Set<SuperAssemblerMatrixPart> collectSuperParts(ServerLevel level, LongOpenHashSet positions) {
        var parts = new HashSet<SuperAssemblerMatrixPart>();
        var position = new BlockPos.MutableBlockPos();
        for (var iterator = positions.iterator(); iterator.hasNext();) {
            position.set(iterator.nextLong());
            var part = asPart(getLoadedBlockEntity(level, position));
            if (part != null) {
                parts.add(part);
            }
        }
        return parts;
    }

    private static Set<SuperAssemblerMatrixPart> collectSuperParts(ServerLevel level, BlockPos min, BlockPos max) {
        var parts = new HashSet<SuperAssemblerMatrixPart>();
        for (var pos : BlockPos.betweenClosed(min, max)) {
            var part = asPart(getLoadedBlockEntity(level, pos));
            if (part != null) {
                parts.add(part);
            }
        }
        return parts;
    }

    private static boolean areChunksLoaded(ServerLevel level, BlockPos min, BlockPos max) {
        var chunkSource = level.getChunkSource();
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (chunkSource.getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    static @Nullable LevelChunk getLoadedChunk(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    static @Nullable BlockEntity getLoadedBlockEntity(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) {
            return null;
        }
        var chunk = getLoadedChunk(level, pos);
        return chunk == null ? null : chunk.getBlockEntity(pos, EntityCreationType.IMMEDIATE);
    }

    private static SuperAssemblerMatrixCluster verifyAndCreate(ServerLevel level, BlockPos min, BlockPos max) {
        // 外框任一方向超过 9 格时，不允许形成超级装配矩阵。
        if (max.getX() - min.getX() + 1 > MAX_AXIS_LENGTH
                || max.getY() - min.getY() + 1 > MAX_AXIS_LENGTH
                || max.getZ() - min.getZ() + 1 > MAX_AXIS_LENGTH) {
            return null;
        }
        if (max.getX() - min.getX() < MIN_DELTA
                || max.getY() - min.getY() < MIN_DELTA
                || max.getZ() - min.getZ() < MIN_DELTA) {
            return null;
        }

        boolean anyHybridCore = false;
        for (var pos : BlockPos.betweenClosed(min, max)) {
            var blockEntity = getLoadedBlockEntity(level, pos);
            if (!isStructureComponent(blockEntity)) {
                return null;
            }
            if (isInternal(pos, min, max)) {
                if (!isSuperFunction(blockEntity)) {
                    return null;
                }
                anyHybridCore |= blockEntity instanceof HybridCoreBlockEntity;
            } else if (isEdge(pos, min, max)) {
                if (!(blockEntity instanceof SuperAssemblerMatrixFrameBlockEntity)) {
                    return null;
                }
            } else {
                if (!(blockEntity instanceof SuperAssemblerMatrixWallBlockEntity)
                        && !(blockEntity instanceof TileAssemblerMatrixGlass)) {
                    return null;
                }
            }
        }
        return anyHybridCore ? new SuperAssemblerMatrixCluster(min, max) : null;
    }

    private static void clear(Set<SuperAssemblerMatrixPart> parts) {
        for (var part : parts) {
            var cluster = part.eap$getSuperMatrixCluster();
            if (cluster != null) {
                cluster.destroy();
            } else {
                part.eap$setSuperMatrixCluster(null);
                part.eap$updateSuperMatrixStatus();
            }
        }
    }

    private static void destroyExisting(Set<SuperAssemblerMatrixPart> parts) {
        var destroyed = new HashSet<SuperAssemblerMatrixCluster>();
        for (var part : parts) {
            var cluster = part.eap$getSuperMatrixCluster();
            if (cluster != null && destroyed.add(cluster)) {
                cluster.destroy();
            }
        }
    }

    private static BlockPos min(LongOpenHashSet positions) {
        int x = Integer.MAX_VALUE;
        int y = Integer.MAX_VALUE;
        int z = Integer.MAX_VALUE;
        for (var iterator = positions.iterator(); iterator.hasNext();) {
            long pos = iterator.nextLong();
            x = Math.min(x, BlockPos.getX(pos));
            y = Math.min(y, BlockPos.getY(pos));
            z = Math.min(z, BlockPos.getZ(pos));
        }
        return new BlockPos(x, y, z);
    }

    private static BlockPos max(LongOpenHashSet positions) {
        int x = Integer.MIN_VALUE;
        int y = Integer.MIN_VALUE;
        int z = Integer.MIN_VALUE;
        for (var iterator = positions.iterator(); iterator.hasNext();) {
            long pos = iterator.nextLong();
            x = Math.max(x, BlockPos.getX(pos));
            y = Math.max(y, BlockPos.getY(pos));
            z = Math.max(z, BlockPos.getZ(pos));
        }
        return new BlockPos(x, y, z);
    }

    private static boolean isAlreadyFormed(Set<SuperAssemblerMatrixPart> parts) {
        SuperAssemblerMatrixCluster cluster = null;
        for (var part : parts) {
            var partCluster = part.eap$getSuperMatrixCluster();
            if (partCluster == null || partCluster.isDestroyed()) {
                return false;
            }
            if (cluster == null) {
                cluster = partCluster;
            } else if (cluster != partCluster) {
                return false;
            }
        }
        return cluster != null;
    }

    private static boolean isInternal(BlockPos pos, BlockPos min, BlockPos max) {
        return pos.getX() < max.getX() && pos.getX() > min.getX()
                && pos.getY() < max.getY() && pos.getY() > min.getY()
                && pos.getZ() < max.getZ() && pos.getZ() > min.getZ();
    }

    private static boolean isEdge(BlockPos pos, BlockPos min, BlockPos max) {
        int boundary = 0;
        if (pos.getX() == min.getX() || pos.getX() == max.getX()) {
            boundary++;
        }
        if (pos.getY() == min.getY() || pos.getY() == max.getY()) {
            boundary++;
        }
        if (pos.getZ() == min.getZ() || pos.getZ() == max.getZ()) {
            boundary++;
        }
        return boundary >= 2;
    }

    private static boolean isSuperFunction(BlockEntity blockEntity) {
        // 超级装配矩阵内部只允许混合核心，旧核心不再参与成型。
        return blockEntity instanceof HybridCoreBlockEntity;
    }

    private static boolean isStructureComponent(BlockEntity blockEntity) {
        if (blockEntity instanceof TileAssemblerMatrixBase oldMatrixPart && oldMatrixPart.isFormed()) {
            return false;
        }
        return blockEntity instanceof SuperAssemblerMatrixPart
                || blockEntity instanceof TileAssemblerMatrixGlass;
    }

    private static SuperAssemblerMatrixPart asPart(BlockEntity blockEntity) {
        if (blockEntity instanceof TileAssemblerMatrixBase oldMatrixPart && oldMatrixPart.isFormed()) {
            return null;
        }
        return blockEntity instanceof SuperAssemblerMatrixPart part ? part : null;
    }
}
