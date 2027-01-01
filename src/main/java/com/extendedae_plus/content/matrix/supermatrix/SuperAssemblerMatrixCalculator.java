package com.extendedae_plus.content.matrix.supermatrix;

import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixBase;
import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixGlass;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunk.EntityCreationType;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class SuperAssemblerMatrixCalculator {

    private static final int MAX_PARTS_TO_SCAN = 4096;
    private static final int MIN_DELTA = 2;
    private static final int MAX_AXIS_LENGTH = 9;
    private static final int UPLOAD_CORE_CHUNK_MARGIN = 7;
    private static final Map<ServerLevel, LongOpenHashSet> PENDING_RECALCULATIONS = new IdentityHashMap<>();
    private static final Map<ServerLevel, LongOpenHashSet> PENDING_UPLOAD_CORE_CHECKS = new IdentityHashMap<>();
    private static final Map<ServerLevel, LongOpenHashSet> CHANGED_CHUNKS = new IdentityHashMap<>();
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<Set<SuperAssemblerMatrixCluster>>> FORMED_CLUSTERS =
            new IdentityHashMap<>();

    private SuperAssemblerMatrixCalculator() {
    }

    public static void clearScheduledRecalculations() {
        PENDING_RECALCULATIONS.clear();
        PENDING_UPLOAD_CORE_CHECKS.clear();
        CHANGED_CHUNKS.clear();
        FORMED_CLUSTERS.clear();
    }

    public static void clearScheduledRecalculations(ServerLevel level) {
        PENDING_RECALCULATIONS.remove(level);
        PENDING_UPLOAD_CORE_CHECKS.remove(level);
        CHANGED_CHUNKS.remove(level);
        FORMED_CLUSTERS.remove(level);
    }

    /** 将同一刻内的方块事件合并，避免巨构在一次搭建中重复完整校验。 */
    public static void scheduleRecalculate(ServerLevel level, BlockPos start) {
        PENDING_RECALCULATIONS.computeIfAbsent(level, ignored -> new LongOpenHashSet()).add(start.asLong());
    }

    public static void scheduleUploadCoreCheck(ServerLevel level, BlockPos pos) {
        PENDING_UPLOAD_CORE_CHECKS.computeIfAbsent(level, ignored -> new LongOpenHashSet()).add(pos.asLong());
    }

    /** 仅结构部件变化时触发重算，忽略相邻机器和红石的普通方块更新。 */
    public static void scheduleAfterNeighborChange(ServerLevel level, BlockPos start, BlockPos changedPos) {
        var changedBlockEntity = getLoadedBlockEntity(level, changedPos);
        if (changedBlockEntity instanceof SuperAssemblerMatrixPart || changedBlockEntity instanceof TileAssemblerMatrixGlass) {
            scheduleRecalculate(level, start);
        }
    }

    public static void scheduleChunkStatusChange(ServerLevel level, ChunkPos chunkPos) {
        CHANGED_CHUNKS.computeIfAbsent(level, ignored -> new LongOpenHashSet()).add(chunkPos.toLong());
    }

    private static void recalculateAfterChunkStatusChange(ServerLevel level, ChunkPos center) {
        var chunk = getLoadedChunk(level, center.x, center.z);
        if (chunk == null) {
            var byChunk = FORMED_CLUSTERS.get(level);
            var clusters = byChunk == null ? null : byChunk.get(center.toLong());
            if (clusters != null) {
                // 区块可在实际卸载回调前失去 FULL 可用性，此时即解除跨区块集群。
                for (var cluster : Set.copyOf(clusters)) {
                    cluster.destroy();
                }
            }
            return;
        }

        var frame = ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get();
        var uploadCore = ModBlocks.ASSEMBLER_MATRIX_UPLOAD_CORE.get();
        boolean hasFrame = false;
        for (var pos : chunk.getBlockEntitiesPos()) {
            var state = chunk.getBlockState(pos);
            if (state.is(frame)) {
                scheduleRecalculate(level, pos);
                hasFrame = true;
            } else if (state.is(uploadCore)) {
                scheduleUploadCoreCheck(level, pos);
            }
        }
        if (!hasFrame) {
            return;
        }

        // 固定结构水平尺寸为 14×14，框架所在区块恢复可用后复核相邻区块中的上传核心。
        for (int offsetX = -1; offsetX <= 1; offsetX++) {
            for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                if (offsetX == 0 && offsetZ == 0) {
                    continue;
                }
                var neighbor = getLoadedChunk(level, center.x + offsetX, center.z + offsetZ);
                if (neighbor != null) {
                    scheduleChunkUploadCores(level, neighbor, center);
                }
            }
        }
    }

    private static void scheduleChunkUploadCores(ServerLevel level, LevelChunk chunk, ChunkPos loadedChunk) {
        var uploadCore = ModBlocks.ASSEMBLER_MATRIX_UPLOAD_CORE.get();
        for (var pos : chunk.getBlockEntitiesPos()) {
            if (pos.getX() >= loadedChunk.getMinBlockX() - UPLOAD_CORE_CHUNK_MARGIN && pos.getX() <= loadedChunk.getMaxBlockX() + UPLOAD_CORE_CHUNK_MARGIN
                    && pos.getZ() >= loadedChunk.getMinBlockZ() - UPLOAD_CORE_CHUNK_MARGIN && pos.getZ() <= loadedChunk.getMaxBlockZ() + UPLOAD_CORE_CHUNK_MARGIN
                    && chunk.getBlockState(pos).is(uploadCore)) {
                scheduleUploadCoreCheck(level, pos);
            }
        }
    }

    /** 在世界刻末尾只检查每个连通结构一次。 */
    public static void processScheduledRecalculations(ServerLevel level) {
        var chunks = CHANGED_CHUNKS.remove(level);
        if (chunks != null) {
            for (var iterator = chunks.iterator(); iterator.hasNext();) {
                recalculateAfterChunkStatusChange(level, new ChunkPos(iterator.nextLong()));
            }
        }

        var pending = PENDING_RECALCULATIONS.remove(level);
        var uploadCores = PENDING_UPLOAD_CORE_CHECKS.remove(level);
        if (uploadCores != null) {
            for (var iterator = uploadCores.iterator(); iterator.hasNext();) {
                var pos = BlockPos.of(iterator.nextLong());
                if (getLoadedBlockEntity(level, pos) instanceof SuperAssemblerMatrixPart part
                        && part.eap$getSuperMatrixCluster() == null) {
                    tryFormUltimate(level, UltimateSuperAssemblerMatrixStructure.findMatchAtUploadCore(level, pos));
                }
            }
        }
        if (pending == null || pending.isEmpty()) {
            return;
        }

        while (!pending.isEmpty()) {
            long start = pending.iterator().nextLong();
            pending.remove(start);
            var startPos = BlockPos.of(start);
            var blockEntity = getLoadedBlockEntity(level, startPos);
            if (blockEntity == null) {
                continue;
            }
            if (blockEntity instanceof SuperAssemblerMatrixPart part && part.eap$getSuperMatrixCluster() != null) {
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

        var ultimateMatch = UltimateSuperAssemblerMatrixStructure.findMatch(level, positions);
        if (ultimateMatch != null) {
            tryFormUltimate(level, ultimateMatch);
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

        var orderedParts = new LinkedHashSet<SuperAssemblerMatrixPart>();
        for (var pos : BlockPos.betweenClosed(min, max)) {
            var part = asPart(getLoadedBlockEntity(level, pos));
            if (part != null) {
                orderedParts.add(part);
            }
        }
        form(level, orderedParts, min, max, cluster);
    }

    /** 供固定结构的一键搭建器在全部方块落位后立即完成成型。 */
    public static boolean formUltimate(ServerLevel level, BlockPos origin) {
        if (!UltimateSuperAssemblerMatrixStructure.matchesAt(level, origin)) {
            return false;
        }
        return tryFormUltimate(level, new UltimateSuperAssemblerMatrixStructure.Match(origin));
    }

    private static boolean tryFormUltimate(ServerLevel level, @Nullable UltimateSuperAssemblerMatrixStructure.Match match) {
        if (match == null) {
            return false;
        }

        // 判重、销毁和成型使用同一组蓝图部件，避免空气位中的独立结构参与重算。
        var parts = new LinkedHashSet<SuperAssemblerMatrixPart>();
        for (var block : UltimateSuperAssemblerMatrixStructure.getPreviewBlocks(level.getServer().getResourceManager())) {
            var part = asPart(getLoadedBlockEntity(level, match.origin().offset(block.offset())));
            if (part != null) {
                parts.add(part);
            }
        }
        if (!isAlreadyFormed(parts)) {
            for (var part : parts) {
                if (part instanceof TileAssemblerMatrixBase matrixPart) {
                    matrixPart.disconnect(false);
                }
            }
            form(level, parts, match.origin(), match.max(), SuperAssemblerMatrixCluster.ultimate(match.origin(), match.max()));
        }
        return true;
    }

    private static void form(ServerLevel level, Set<SuperAssemblerMatrixPart> parts, BlockPos min, BlockPos max,
            SuperAssemblerMatrixCluster cluster) {
        destroyExisting(parts);
        for (var part : parts) {
            cluster.addPart(part);
        }
        cluster.done();
        if (cluster.getCore() != null && !cluster.isDestroyed()) {
            var byChunk = FORMED_CLUSTERS.computeIfAbsent(level, ignored -> new Long2ObjectOpenHashMap<>());
            for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
                for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                    byChunk.computeIfAbsent(ChunkPos.asLong(x, z), ignored -> new HashSet<>()).add(cluster);
                }
            }
        }
    }

    static void unregisterCluster(ServerLevel level, SuperAssemblerMatrixCluster cluster, BlockPos min, BlockPos max) {
        var byChunk = FORMED_CLUSTERS.get(level);
        if (byChunk == null) {
            return;
        }
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                long chunk = ChunkPos.asLong(x, z);
                var clusters = byChunk.get(chunk);
                if (clusters != null && clusters.remove(cluster) && clusters.isEmpty()) {
                    byChunk.remove(chunk);
                }
            }
        }
        if (byChunk.isEmpty()) {
            FORMED_CLUSTERS.remove(level);
        }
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

    private static boolean areChunksLoaded(ServerLevel level, BlockPos min, BlockPos max) {
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (getLoadedChunk(level, x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    public static @Nullable LevelChunk getLoadedChunk(ServerLevel level, BlockPos pos) {
        return getLoadedChunk(level, pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static @Nullable LevelChunk getLoadedChunk(ServerLevel level, int x, int z) {
        var chunk = level.getChunkSource().getChunkNow(x, z);
        // 区块降级后，ServerChunkCache 的短期缓存仍可能保留先前的 LevelChunk。
        return chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL) ? chunk : null;
    }

    public static @Nullable BlockEntity getLoadedBlockEntity(ServerLevel level, BlockPos pos) {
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
