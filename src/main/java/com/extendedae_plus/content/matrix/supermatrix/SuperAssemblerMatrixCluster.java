package com.extendedae_plus.content.matrix.supermatrix;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGridNode;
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
import java.util.Iterator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public class SuperAssemblerMatrixCluster {

    private final BlockPos boundsMin;
    private final BlockPos boundsMax;
    private final boolean ultimate;
    private final List<SuperAssemblerMatrixPart> parts = new ArrayList<>();
    private final List<SuperAssemblerMatrixBlockEntity> previousTaskHosts = new ArrayList<>();
    private final List<HybridCoreBlockEntity> patternCores = new ArrayList<>();
    private SuperAssemblerMatrixBlockEntity core;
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
            else if (host.hasToolBatches() || host.hasCraftWork()) this.previousTaskHosts.add(host);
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
            if (this.hasPendingWork()) {
                this.core.wakeCoreNode();
            }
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
        if (this.core != null && this.core.getLevel() instanceof ServerLevel level) {
            SuperAssemblerMatrixCalculator.unregisterCluster(level, this, this.boundsMin, this.boundsMax);
        }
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
        long count = this.core.getRunningToolCrafts(now) + this.core.getRunningCrafts();
        for (var host : this.previousTaskHosts) {
            count += host.getRunningToolCrafts(now) + host.getRunningCrafts();
        }
        return count;
    }

    public int getAvailableExecutions() {
        if (this.destroyed || this.core == null) return 0;
        return (int) Math.max(0L, this.getStats().parallelBudget() - this.runningExecutions());
    }

    private long computeConcurrentExecutions() {
        long count = this.runningExecutions();
        // 批处理可在单刻内完成，客户端同步时仍需计入已接收且可立即执行的任务。
        long available = Math.max(0L, this.getStats().parallelBudget() - count);
        count += this.core.getQueuedCrafts(available);
        for (var host : this.previousTaskHosts) {
            count += host.getQueuedCrafts(Math.max(0L, this.getStats().parallelBudget() - count));
        }
        return count;
    }

    void rememberConcurrentExecutions() {
        long current = this.computeConcurrentExecutions();
        if (current > 0) {
            // 保留近期并行执行峰值，减少单刻批处理结束时客户端显示的波动。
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
            if (part instanceof SuperAssemblerMatrixBlockEntity host) {
                host.clearToolBatch();
                host.clearCraftWork();
            }
        }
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

        var level = this.core.getLevel();
        if (level == null) {
            return false;
        }
        var input = createCraftingInput(consumedGrid);
        var product = GenericStack.fromItemStack(pattern.assemble(input, level));
        if (product == null) {
            return false;
        }
        var products = new ArrayList<GenericStack>();
        products.add(product);
        // 接单时确定产物和所有返还物，恢复任务时无需重新解析样板或查询配方。
        for (var remainder : pattern.getRemainingItems(input)) {
            var returned = GenericStack.fromItemStack(remainder);
            if (returned != null) {
                products.add(returned);
            }
        }
        boolean batchable = products.size() == 1;
        int available = batchable ? 0 : this.getAvailableExecutions();
        if (!batchable && available == 0) {
            return false;
        }
        long dispatchAmount = getDispatchAmount(pattern);
        var work = this.core.getOrCreateCraftWork();
        if (batchable) {
            work.enqueueBatch(pattern.getDefinition(), product, dispatchAmount);
        } else {
            work.enqueueFallback(products, dispatchAmount, available);
        }
        for (var counter : inputHolder) {
            counter.clear();
        }
        this.core.saveChanges();
        this.rememberConcurrentExecutions();
        this.core.wakeCoreNode();
        return true;
    }

    public boolean tick(int ticksSinceLastCall) {
        if (this.destroyed || this.core == null) {
            return false;
        }
        boolean worked = false;
        // 旧核心继续保存已有任务，避免结构调整时跨区块转移任务造成重复或丢失。
        for (var iterator = this.previousTaskHosts.iterator(); iterator.hasNext();) {
            var host = iterator.next();
            worked |= host.tickCraftWork(this, this.core, ticksSinceLastCall);
            if (!host.hasToolBatches() && !host.hasCraftWork()) {
                iterator.remove();
            }
        }
        worked |= this.core.tickCraftWork(this, this.core, ticksSinceLastCall);
        if (this.computeConcurrentExecutions() > 0) {
            this.rememberConcurrentExecutions();
        }
        return worked || this.hasPendingWork();
    }

    boolean hasPendingWork() {
        if (this.core != null && this.core.hasCraftWork()) {
            return true;
        }
        for (var host : this.previousTaskHosts) {
            if (host.hasCraftWork()) {
                return true;
            }
        }
        return false;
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

    public record PatternInventorySource(PatternCorePlusBlockEntity host, InternalInventory inventory) {
    }
}
