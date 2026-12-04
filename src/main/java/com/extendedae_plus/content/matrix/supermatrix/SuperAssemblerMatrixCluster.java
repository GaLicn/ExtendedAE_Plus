package com.extendedae_plus.content.matrix.supermatrix;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.crafting.pattern.EncodedPatternItem;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.content.matrix.PatternCorePlusBlockEntity;
import com.extendedae_plus.content.matrix.UploadCoreBlockEntity;
import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixBase;
import com.extendedae_plus.api.crafting.ScaledMolecularAssemblerPattern;
import com.extendedae_plus.util.crafting.StrictMolecularAssemblerPattern;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import java.util.Iterator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SuperAssemblerMatrixCluster {

    private final BlockPos boundsMin;
    private final BlockPos boundsMax;
    private final boolean ultimate;
    private final List<SuperAssemblerMatrixPart> parts = new ArrayList<>();
    private final List<SuperAssemblerMatrixBlockEntity> previousToolBatchHosts = new ArrayList<>();
    private final List<HybridCoreBlockEntity> patternCores = new ArrayList<>();
    private final Map<AEItemKey, BatchTask> batchQueue = new LinkedHashMap<>();
    private final List<VirtualThreadTask> fallbackThreads = new ArrayList<>();
    private long fallbackExecutions;
    private final Object2LongLinkedOpenHashMap<AEKey> outputBuffer = new Object2LongLinkedOpenHashMap<>();

    private SuperAssemblerMatrixBlockEntity core;
    private BatchPlan activeBatch;
    private boolean destroyed;
    private int crafterCoreCount;
    private int speedCoreCount;
    private int uploadCoreCount;
    private long displayedConcurrentExecutions;
    private long displayedConcurrentUntil;
    private @Nullable SuperAssemblerMatrixPatternInputHandler patternInputHandler;

    public SuperAssemblerMatrixCluster(BlockPos boundsMin, BlockPos boundsMax) {
        this(boundsMin, boundsMax, false);
    }

    private SuperAssemblerMatrixCluster(BlockPos boundsMin, BlockPos boundsMax, boolean ultimate) {
        this.boundsMin = boundsMin.immutable();
        this.boundsMax = boundsMax.immutable();
        this.ultimate = ultimate;
    }

    public static SuperAssemblerMatrixCluster ultimate(BlockPos boundsMin, BlockPos boundsMax) {
        return new SuperAssemblerMatrixCluster(boundsMin, boundsMax, true);
    }

    public void addPart(SuperAssemblerMatrixPart part) {
        this.parts.add(part);
        if (part instanceof SuperAssemblerMatrixBlockEntity host) {
            if (this.core == null) this.core = host;
            else if (host.hasToolBatches()) this.previousToolBatchHosts.add(host);
        }
        if (part instanceof HybridCoreBlockEntity hybridCore) {
            // 每个混合核心等效于原先各一个合成、样板和速度核心。
            this.patternCores.add(hybridCore);
            this.crafterCoreCount++;
            this.speedCoreCount++;
        }
        if (part instanceof UploadCoreBlockEntity) {
            this.uploadCoreCount++;
        }
    }

    public void done() {
        if (this.core != null) {
            this.core.setCore(true);
        }
        for (var part : this.parts) {
            part.eap$setSuperMatrixCluster(this);
            part.eap$updateSuperMatrixStatus();
        }
        if (this.core != null) {
            this.core.refreshCraftingProvider();
        }
    }

    public void destroy() {
        this.destroy(ExtendedAEPlus.isServerStopping());
    }

    public void destroyQuietly() {
        this.destroy(true);
    }

    private void destroy(boolean quiet) {
        if (this.destroyed) {
            return;
        }
        this.destroyed = true;
        for (var part : this.parts) {
            if (part.eap$getSuperMatrixCluster() == this) {
                part.eap$setSuperMatrixCluster(null);
                if (part instanceof SuperAssemblerMatrixBlockEntity blockEntity) {
                    blockEntity.setCore(false);
                }
                if (!quiet) {
                    part.eap$updateSuperMatrixStatus();
                }
            }
        }
        if (!quiet && this.core != null) {
            this.core.refreshCraftingProvider();
        }
    }

    public SuperAssemblerMatrixStats getStats() {
        if (this.ultimate) {
            return SuperAssemblerMatrixStats.ultimate();
        }
        return new SuperAssemblerMatrixStats(
                this.crafterCoreCount,
                this.patternCores.size(),
                this.speedCoreCount,
                this.uploadCoreCount
        );
    }

    public Iterator<IGridNode> getGridNodes() {
        var nodes = new ArrayList<IGridNode>();
        for (var part : this.parts) {
            if (part instanceof SuperAssemblerMatrixBlockEntity blockEntity) {
                var node = blockEntity.getMainNode().getNode();
                if (node != null) {
                    nodes.add(node);
                }
            } else if (part instanceof TileAssemblerMatrixBase matrixPart) {
                // 混合核心、上传核心和原版玻璃都属于同一多方块频道组。
                var node = matrixPart.getMainNode().getNode();
                if (node != null) {
                    nodes.add(node);
                }
            }
        }
        return nodes.iterator();
    }

    public @Nullable SuperAssemblerMatrixBlockEntity getCore() {
        return this.core;
    }

    public boolean isBusy() {
        return this.destroyed || this.core == null || this.getStats().parallelBudget() <= 0;
    }

    public boolean isDestroyed() {
        return this.destroyed;
    }

    public InternalInventory[] getPatternInventories() {
        return this.getPatternInventorySources().stream()
                .map(PatternInventorySource::inventory)
                .toArray(InternalInventory[]::new);
    }

    public List<PatternInventorySource> getPatternInventorySources() {
        var sources = new ArrayList<PatternInventorySource>();
        int remaining = this.ultimate ? UltimateSuperAssemblerMatrixStructure.PATTERN_CAPACITY : Integer.MAX_VALUE;
        for (var patternCore : this.patternCores) {
            var inventory = patternCore.getPatternInventory();
            if (remaining >= inventory.size()) {
                sources.add(new PatternInventorySource(patternCore, inventory));
                remaining -= inventory.size();
                continue;
            }
            // 终极结构的最后一个核心只开放剩余的 40 个样板槽。
            for (int slot = 0; slot < remaining; slot++) {
                sources.add(new PatternInventorySource(patternCore, inventory.getSlotInv(slot)));
            }
            break;
        }
        return sources;
    }

    public IItemHandler getPatternInputHandler() {
        if (this.patternInputHandler == null) {
            this.patternInputHandler = new SuperAssemblerMatrixPatternInputHandler(this.getPatternInventorySources());
        }
        return this.patternInputHandler;
    }

    public void invalidatePatternInputHandler() {
        if (this.patternInputHandler != null) {
            this.patternInputHandler.invalidateFullState();
        }
    }

    public long getConcurrentExecutions() {
        if (this.destroyed || this.core == null) {
            return 0;
        }
        long current = this.computeConcurrentExecutions();
        if (current > 0) {
            return this.isConcurrentDisplayActive()
                    ? Math.max(current, this.displayedConcurrentExecutions)
                    : current;
        }
        return this.isConcurrentDisplayActive() ? this.displayedConcurrentExecutions : 0;
    }

    private long runningExecutions() {
        long now = this.getGameTime();
        long count = this.core.getRunningToolCrafts(now) + this.fallbackExecutions;
        for (var host : this.previousToolBatchHosts) count += host.getRunningToolCrafts(now);
        return this.activeBatch == null ? count : count + this.activeBatch.batchSize;
    }

    public int getAvailableExecutions() {
        if (this.destroyed || this.core == null) return 0;
        return (int) Math.max(0L, this.getStats().parallelBudget() - this.runningExecutions());
    }

    private long computeConcurrentExecutions() {
        long count = this.runningExecutions();
        // 批处理可能 1tick 内完成，UI 同步时 activeBatch 已清空；把已接单待执行量也计入显示。
        if (this.activeBatch == null && !this.batchQueue.isEmpty()) {
            long pendingBatch = 0;
            for (var task : this.batchQueue.values()) {
                pendingBatch += task.pending;
            }
            count += Math.min(pendingBatch, Math.max(0L, this.getStats().parallelBudget() - count));
        }
        return count;
    }

    private void rememberConcurrentExecutions() {
        long current = this.computeConcurrentExecutions();
        if (current > 0) {
            // 1tick 批处理会产生瞬时尾批，UI 参考原版线程占用口径保留近期峰值，避免数字来回跳。
            this.displayedConcurrentExecutions = this.isConcurrentDisplayActive()
                    ? Math.max(this.displayedConcurrentExecutions, current)
                    : current;
            this.displayedConcurrentUntil = this.getGameTime() + 20;
        }
    }

    private boolean isConcurrentDisplayActive() {
        return this.displayedConcurrentExecutions > 0 && this.getGameTime() <= this.displayedConcurrentUntil;
    }

    private long getGameTime() {
        return this.core != null && this.core.getLevel() != null ? this.core.getLevel().getGameTime() : 0;
    }

    public void cancelWork() {
        for (var part : this.parts) {
            if (part instanceof SuperAssemblerMatrixBlockEntity host) host.clearToolBatch();
        }
        this.batchQueue.clear();
        this.fallbackThreads.clear();
        this.fallbackExecutions = 0;
        this.outputBuffer.clear();
        this.activeBatch = null;
        this.displayedConcurrentExecutions = 0;
        this.displayedConcurrentUntil = 0;
    }

    public void refreshCraftingProvider() {
        if (this.core != null) {
            this.core.refreshCraftingProvider();
        }
    }

    public List<IPatternDetails> getAvailablePatterns() {
        if (this.destroyed || this.core == null || this.patternCores.isEmpty()) {
            return List.of();
        }
        var patterns = new ArrayList<IPatternDetails>();
        var level = this.core.getLevel();
        if (level == null) {
            return List.of();
        }
        for (var source : this.getPatternInventorySources()) {
            for (var stack : source.inventory()) {
                if (stack.getItem() instanceof EncodedPatternItem<?>) {
                    var details = PatternDetailsHelper.decodePattern(stack, level);
                    if (details instanceof IMolecularAssemblerSupportedPattern) {
                        patterns.add(StrictMolecularAssemblerPattern.wrap((IMolecularAssemblerSupportedPattern) details));
                    }
                }
            }
        }
        return patterns;
    }

    public boolean pushPattern(IPatternDetails patternDetails, KeyCounter[] inputHolder) {
        if (this.isBusy() || this.core == null || !(patternDetails instanceof IMolecularAssemblerSupportedPattern pattern)) {
            return false;
        }

        var copiedInputs = copyCounters(inputHolder);
        var consumedGrid = new ItemStack[9];
        if (!fillCraftingGrid(pattern, copiedInputs, consumedGrid)) {
            return false;
        }

        var job = AcceptedJob.create(pattern, consumedGrid, this.core);
        if (job == null) {
            return false;
        }
        long dispatchAmount = getDispatchAmount(pattern);
        int available = job.batchable() ? 0 : this.getAvailableExecutions();
        if (!job.batchable() && available == 0) return false;
        for (var counter : inputHolder) {
            counter.clear();
        }

        if (job.batchable()) {
            this.batchQueue.compute(job.definition(), (definition, task) -> {
                if (task == null) {
                    return new BatchTask(job.definition(), job.outputKey(), job.outputAmount(), dispatchAmount);
                }
                task.pending += dispatchAmount;
                return task;
            });
        } else {
            var thread = new VirtualThreadTask(pattern, consumedGrid, dispatchAmount);
            this.startVirtualThread(thread, available);
            this.fallbackThreads.add(thread);
        }
        this.rememberConcurrentExecutions();
        this.core.wakeCoreNode();
        return true;
    }

    public boolean tick(int ticksSinceLastCall) {
        if (this.destroyed || this.core == null) {
            return false;
        }
        boolean worked = false;
        worked |= this.flushOutputBuffer();
        worked |= this.tickBatch(ticksSinceLastCall);
        worked |= this.tickFallbackThreads(ticksSinceLastCall);
        if (this.computeConcurrentExecutions() > 0) {
            this.rememberConcurrentExecutions();
        }
        return worked || this.hasPendingWork();
    }

    private boolean hasPendingWork() {
        return this.activeBatch != null || !this.batchQueue.isEmpty()
                || !this.fallbackThreads.isEmpty() || !this.outputBuffer.isEmpty();
    }

    private boolean tickBatch(int ticksSinceLastCall) {
        var stats = this.getStats();
        if (stats.parallelBudget() <= 0) {
            return false;
        }

        if (this.activeBatch == null) {
            var iterator = this.batchQueue.values().iterator();
            if (iterator.hasNext()) {
                var task = iterator.next();
                long batchSize = Math.min(task.pending, this.getAvailableExecutions());
                if (batchSize == 0) return false;
                task.pending -= batchSize;
                if (task.pending <= 0) {
                    iterator.remove();
                }
                this.activeBatch = new BatchPlan(task.outputKey, task.outputAmount, batchSize, 0);
                this.rememberConcurrentExecutions();
            }
        }

        if (this.activeBatch == null) {
            return false;
        }

        this.activeBatch.progress += Math.max(1, ticksSinceLastCall);
        if (this.activeBatch.progress >= stats.singleCraftTicks()) {
            long amount = this.activeBatch.outputAmount * this.activeBatch.batchSize;
            this.outputBuffer.addTo(this.activeBatch.outputKey, amount);
            this.activeBatch = null;
        }
        return true;
    }

    private boolean tickFallbackThreads(int ticksSinceLastCall) {
        if (this.fallbackThreads.isEmpty()) {
            return false;
        }
        var stats = this.getStats();
        var iterator = this.fallbackThreads.iterator();
        while (iterator.hasNext()) {
            var task = iterator.next();
            if (task.amount == 0) {
                this.startVirtualThread(task, this.getAvailableExecutions());
                if (task.amount == 0) continue;
            }
            task.progress += Math.max(1, ticksSinceLastCall);
            if (task.progress >= stats.singleCraftTicks()) {
                this.finishVirtualThread(task);
                this.fallbackExecutions -= task.amount;
                task.amount = 0;
                task.progress = 0;
                if (task.pending == 0) iterator.remove();
            }
        }
        return true;
    }

    private void startVirtualThread(VirtualThreadTask task, int available) {
        // 已编码的倍率样板可能超过整个矩阵的容量，未开工的份数保留在同一任务中。
        task.amount = Math.min(task.pending, available);
        task.pending -= task.amount;
        this.fallbackExecutions += task.amount;
    }

    private void finishVirtualThread(VirtualThreadTask task) {
        if (this.core == null || this.core.getLevel() == null) {
            return;
        }
        var input = createCraftingInput(task.grid);
        var output = task.pattern.assemble(input, this.core.getLevel());
        var genericOutput = GenericStack.fromItemStack(output);
        if (genericOutput != null) {
            this.outputBuffer.addTo(genericOutput.what(), genericOutput.amount() * task.amount);
        }
        for (var remainder : task.pattern.getRemainingItems(input)) {
            var genericRemainder = GenericStack.fromItemStack(remainder);
            if (genericRemainder != null) {
                this.outputBuffer.addTo(genericRemainder.what(), genericRemainder.amount() * task.amount);
            }
        }
    }

    private boolean flushOutputBuffer() {
        if (this.core == null || this.outputBuffer.isEmpty()) {
            return false;
        }
        boolean worked = false;
        for (var iterator = this.outputBuffer.object2LongEntrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            long inserted = this.core.insertToNetwork(entry.getKey(), entry.getLongValue());
            if (inserted > 0) {
                worked = true;
                long remaining = entry.getLongValue() - inserted;
                if (remaining <= 0) {
                    iterator.remove();
                } else {
                    entry.setValue(remaining);
                }
            }
        }
        return worked;
    }

    static KeyCounter[] copyCounters(KeyCounter[] inputHolder) {
        var copied = new KeyCounter[inputHolder.length];
        for (int i = 0; i < inputHolder.length; i++) {
            copied[i] = new KeyCounter();
            copied[i].addAll(inputHolder[i]);
        }
        return copied;
    }

    static boolean fillCraftingGrid(IMolecularAssemblerSupportedPattern pattern, KeyCounter[] inputs,
            ItemStack[] grid) {
        for (int i = 0; i < grid.length; i++) {
            grid[i] = ItemStack.EMPTY;
        }
        pattern.fillCraftingGrid(inputs, (slot, stack) -> grid[slot] = stack.copy());
        for (var counter : inputs) {
            counter.removeZeros();
            if (!counter.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static CraftingInput createCraftingInput(ItemStack[] grid) {
        return createPositionedCraftingInput(grid).input();
    }

    static CraftingInput.Positioned createPositionedCraftingInput(ItemStack[] grid) {
        var items = new ArrayList<ItemStack>(grid.length);
        for (var stack : grid) {
            items.add(stack == null ? ItemStack.EMPTY : stack.copy());
        }
        return CraftingInput.ofPositioned(3, 3, items);
    }

    private static long getDispatchAmount(IMolecularAssemblerSupportedPattern pattern) {
        return pattern instanceof ScaledMolecularAssemblerPattern scaled ? scaled.getMultiplier() : 1;
    }

    private record AcceptedJob(
            AEItemKey definition,
            AEKey outputKey,
            long outputAmount,
            boolean batchable
    ) {
        private static @Nullable AcceptedJob create(IMolecularAssemblerSupportedPattern pattern, ItemStack[] grid,
                SuperAssemblerMatrixBlockEntity core) {
            var level = core.getLevel();
            if (level == null) {
                return null;
            }
            var input = createCraftingInput(grid);
            var output = pattern.assemble(input, level);
            var genericOutput = GenericStack.fromItemStack(output);
            if (genericOutput == null) {
                return null;
            }
            boolean hasRemainder = false;
            for (var remainder : pattern.getRemainingItems(input)) {
                if (!remainder.isEmpty()) {
                    hasRemainder = true;
                    break;
                }
            }
            return new AcceptedJob(pattern.getDefinition(), genericOutput.what(), genericOutput.amount(), !hasRemainder);
        }
    }

    private static final class BatchTask {
        private final AEItemKey definition;
        private final AEKey outputKey;
        private final long outputAmount;
        private long pending;

        private BatchTask(AEItemKey definition, AEKey outputKey, long outputAmount, long pending) {
            this.definition = definition;
            this.outputKey = outputKey;
            this.outputAmount = outputAmount;
            this.pending = pending;
        }
    }

    private static final class BatchPlan {
        private final AEKey outputKey;
        private final long outputAmount;
        private final long batchSize;
        private int progress;

        private BatchPlan(AEKey outputKey, long outputAmount, long batchSize, int progress) {
            this.outputKey = outputKey;
            this.outputAmount = outputAmount;
            this.batchSize = batchSize;
            this.progress = progress;
        }
    }

    private static final class VirtualThreadTask {
        private final IMolecularAssemblerSupportedPattern pattern;
        private final ItemStack[] grid;
        private long pending;
        private long amount;
        private int progress;

        private VirtualThreadTask(IMolecularAssemblerSupportedPattern pattern, ItemStack[] grid, long amount) {
            this.pattern = pattern;
            this.grid = grid;
            this.pending = amount;
        }
    }

    public record PatternInventorySource(PatternCorePlusBlockEntity host, InternalInventory inventory) {
    }
}
