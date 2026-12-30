package com.extendedae_plus.content.matrix.supermatrix;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridMultiblock;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.api.orientation.BlockOrientation;
import appeng.blockentity.grid.AENetworkBlockEntity;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.helpers.patternprovider.PatternProviderReturnInventory;
import appeng.util.inv.CombinedInternalInventory;
import com.extendedae_plus.init.ModBlockEntities;
import com.extendedae_plus.init.ModItems;
import com.glodblock.github.extendedae.common.blocks.matrix.BlockAssemblerMatrixBase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.EmptyHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

public abstract class SuperAssemblerMatrixBlockEntity extends AENetworkBlockEntity implements
        ICraftingProvider, IGridTickable, PatternContainer, SuperAssemblerMatrixPart {

    private static final InternalInventory EMPTY_PATTERN_INVENTORY = InternalInventory.empty();

    private boolean core;
    private boolean unloading;
    private @Nullable SuperAssemblerMatrixCluster superCluster;
    private @Nullable MatrixToolBatch offeredToolBatch;
    private @Nullable SuperAssemblerMatrixWork craftWork;
    private record PendingToolBatch(long readyAt, int crafts, PatternProviderReturnInventory returns) {}
    private final List<PendingToolBatch> toolBatches = new ArrayList<>();
    private long toolCountTick = Long.MIN_VALUE;
    private long runningToolCrafts;

    protected SuperAssemblerMatrixBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        this.getMainNode().setIdlePowerUsage(0.5);
        this.getMainNode().setFlags(GridFlags.MULTIBLOCK, GridFlags.REQUIRE_CHANNEL);
        this.getMainNode().setVisualRepresentation(ModItems.SUPER_ASSEMBLER_MATRIX_FRAME.get());
        this.getMainNode().addService(ICraftingProvider.class, this);
        this.getMainNode().addService(IGridTickable.class, this);
        this.getMainNode().addService(IGridMultiblock.class, this::getMultiblockNodes);
    }

    public boolean isCore() {
        return this.core;
    }

    public void setCore(boolean core) {
        this.core = core;
    }

    @Override
    protected Item getItemFromBlockEntity() {
        return ModItems.SUPER_ASSEMBLER_MATRIX_FRAME.get();
    }

    @Override
    public void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putBoolean("superMatrixCore", this.core);
        if (this.hasToolBatches()) {
            var entries = new ListTag();
            for (var batch : this.toolBatches) {
                var entry = new CompoundTag();
                batch.returns().writeToChildTag(entry, "toolBatchReturns");
                entry.putLong("toolBatchReadyAt", batch.readyAt());
                entry.putInt("toolBatchCrafts", batch.crafts());
                entries.add(entry);
            }
            tag.put("toolBatches", entries);
        }
        if (this.hasCraftWork()) {
            tag.put("craftWork", this.craftWork.save());
        }
    }

    @Override
    public void loadTag(CompoundTag tag) {
        super.loadTag(tag);
        this.core = tag.getBoolean("superMatrixCore");
        this.craftWork = tag.contains("craftWork", Tag.TAG_COMPOUND)
                ? SuperAssemblerMatrixWork.load(tag.getCompound("craftWork")) : null;
        this.toolBatches.clear();
        this.toolCountTick = Long.MIN_VALUE;
        if (tag.contains("toolBatches", Tag.TAG_LIST)) {
            var entries = tag.getList("toolBatches", Tag.TAG_COMPOUND);
            for (int i = 0; i < entries.size(); i++) this.readToolBatch(entries.getCompound(i));
        } else if (tag.contains("toolBatchReturns")) {
            this.readToolBatch(tag);
        }
    }

    private void readToolBatch(CompoundTag tag) {
        var returns = this.createToolBatchReturns();
        returns.readFromChildTag(tag, "toolBatchReturns");
        if (!returns.isEmpty()) {
            this.toolBatches.add(new PendingToolBatch(tag.getLong("toolBatchReadyAt"),
                    tag.getInt("toolBatchCrafts"), returns));
        }
    }

    @Override
    public void addAdditionalDrops(Level level, BlockPos pos, List<ItemStack> drops) {
        super.addAdditionalDrops(level, pos, drops);
        for (var batch : this.toolBatches) batch.returns().addDrops(drops, level, pos);
        if (this.hasCraftWork()) {
            this.craftWork.addDrops(level, pos, drops);
        }
    }

    @Override
    public void clearContent() {
        super.clearContent();
        this.clearToolBatch();
        this.clearCraftWork();
    }

    SuperAssemblerMatrixWork getOrCreateCraftWork() {
        if (this.craftWork == null) {
            this.craftWork = new SuperAssemblerMatrixWork();
        }
        return this.craftWork;
    }

    boolean hasCraftWork() {
        return this.craftWork != null && this.craftWork.hasWork();
    }

    long getRunningCrafts() {
        return this.craftWork == null ? 0 : this.craftWork.runningExecutions();
    }

    long getQueuedCrafts(long limit) {
        return this.craftWork == null ? 0 : this.craftWork.queuedBatchExecutions(limit);
    }

    boolean tickCraftWork(SuperAssemblerMatrixCluster cluster, SuperAssemblerMatrixBlockEntity output, int elapsed) {
        if (this.craftWork == null || !this.craftWork.tick(cluster, output, elapsed)) {
            return false;
        }
        if (!this.craftWork.hasWork()) {
            this.craftWork = null;
        }
        this.saveChanges();
        return true;
    }

    void clearCraftWork() {
        if (this.craftWork != null) {
            this.craftWork = null;
            this.saveChanges();
        }
    }

    void clearToolBatch() {
        if (this.hasToolBatches()) {
            this.toolBatches.clear();
            this.toolCountTick = Long.MIN_VALUE;
            this.saveChanges();
        }
    }

    boolean hasToolBatches() {
        return !this.toolBatches.isEmpty();
    }

    long getRunningToolCrafts(long now) {
        if (this.toolCountTick != now) {
            this.runningToolCrafts = 0;
            for (var batch : this.toolBatches) {
                if (now < batch.readyAt()) this.runningToolCrafts += batch.crafts();
            }
            this.toolCountTick = now;
        }
        return this.runningToolCrafts;
    }

    private PatternProviderReturnInventory createToolBatchReturns() {
        return new PatternProviderReturnInventory(null) {
            @Override
            public long getMaxAmount(AEKey key) {
                // 一份批次可产生多组同种物品，持久化交付数量须与 CPU 登记的总量一致。
                return Long.MAX_VALUE;
            }
        };
    }

    @Override
    public void onReady() {
        super.onReady();
        this.unloading = false;
        if (this.level instanceof ServerLevel serverLevel) {
            // 与 1.21 保持一致，方块实体就绪后立即进入本 Tick 的合并重算。
            SuperAssemblerMatrixCalculator.scheduleRecalculate(serverLevel, this.worldPosition);
        }
    }

    @Override
    public void onChunkUnloaded() {
        this.unloading = true;
        this.eap$breakSuperMatrixCluster();
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        this.unloading = true;
        this.eap$breakSuperMatrixCluster();
        super.setRemoved();
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        this.unloading = false;
    }

    @Override
    public BlockPos eap$getSuperMatrixPos() {
        return this.worldPosition;
    }

    @Override
    public @Nullable Level eap$getSuperMatrixLevel() {
        return this.level;
    }

    @Override
    public @Nullable SuperAssemblerMatrixCluster eap$getSuperMatrixCluster() {
        return this.superCluster;
    }

    @Override
    public void eap$setSuperMatrixCluster(@Nullable SuperAssemblerMatrixCluster cluster) {
        var wasFormed = this.superCluster != null;
        this.superCluster = cluster;
        if (wasFormed != (cluster != null)) {
            this.onGridConnectableSidesChanged();
        }
        if (cluster != null && this.hasToolBatches()) this.wakeCoreNode();
    }

    @Override
    public Set<Direction> getGridConnectableSides(BlockOrientation orientation) {
        return this.superCluster == null ? EnumSet.noneOf(Direction.class) : EnumSet.allOf(Direction.class);
    }

    @Override
    public void eap$updateSuperMatrixStatus() {
        var chunk = this.eap$getLoadedSuperMatrixChunk();
        if (this.unloading || chunk == null) {
            return;
        }
        var state = chunk.getBlockState(this.worldPosition);
        if (state.hasProperty(BlockAssemblerMatrixBase.FORMED)
                && state.hasProperty(BlockAssemblerMatrixBase.POWERED)) {
            var formed = this.superCluster != null;
            var powered = formed && this.getMainNode().isActive();
            var newState = state
                    .setValue(BlockAssemblerMatrixBase.FORMED, formed)
                    .setValue(BlockAssemblerMatrixBase.POWERED, powered);
            if (newState != state) {
                this.level.setBlock(this.worldPosition, newState, STATUS_UPDATE_FLAGS);
            }
        }
    }

    @Override
    public List<IPatternDetails> getAvailablePatterns() {
        return this.core && this.superCluster != null ? this.superCluster.getAvailablePatterns() : List.of();
    }

    @Override
    public boolean pushPattern(IPatternDetails patternDetails, KeyCounter[] inputHolder) {
        if (this.isBusy()) return false;
        if (this.offeredToolBatch != null && this.level != null) {
            int available = this.superCluster.getAvailableExecutions();
            if (available == 0) return false;
            var delivery = this.offeredToolBatch.take(patternDetails, inputHolder, this.level, available);
            if (delivery != null) {
                var returns = this.createToolBatchReturns();
                returns.setStack(0, delivery.tool());
                returns.setStack(1, delivery.product());
                long now = this.level.getGameTime();
                this.toolBatches.add(new PendingToolBatch(now + this.superCluster.getStats().singleCraftTicks(),
                        delivery.crafts(), returns));
                if (this.toolCountTick == now) this.runningToolCrafts += delivery.crafts();
                this.saveChanges();
                this.wakeCoreNode();
                return true;
            }
        }
        return this.superCluster.pushPattern(patternDetails, inputHolder);
    }

    /** 仅在本次标准供应器调用期间提供 CPU 取料上下文，退出后恢复外层调用。 */
    public int pushWithToolBatch(MatrixToolBatch batch, BooleanSupplier push) {
        var previous = this.offeredToolBatch;
        this.offeredToolBatch = batch;
        try {
            return push.getAsBoolean() ? batch.acceptedCrafts() : 0;
        } finally {
            this.offeredToolBatch = previous;
        }
    }

    @Override
    public boolean isBusy() {
        return !this.core || this.superCluster == null || this.superCluster.isBusy()
                || !this.getMainNode().isActive() || this.eap$getLoadedSuperMatrixChunk() == null;
    }

    @Override
    public TickingRequest getTickingRequest(IGridNode node) {
        boolean hasWork = this.hasToolBatches()
                || this.core && this.superCluster != null && this.superCluster.hasPendingWork();
        return new TickingRequest(1, 20, !hasWork, true);
    }

    @Override
    public TickRateModulation tickingRequest(IGridNode node, int ticksSinceLastCall) {
        if (this.superCluster == null) return TickRateModulation.SLEEP;
        if (!node.isActive() || this.eap$getLoadedSuperMatrixChunk() == null) return TickRateModulation.SLOWER;
        boolean toolWork = this.tickToolBatches(node);
        boolean clusterWork = this.core && this.superCluster != null && this.superCluster.tick(ticksSinceLastCall);
        if (clusterWork || toolWork) return TickRateModulation.URGENT;
        return this.core || this.hasToolBatches() ? TickRateModulation.SLOWER : TickRateModulation.SLEEP;
    }

    private boolean tickToolBatches(IGridNode node) {
        if (!this.hasToolBatches()) return false;
        long now = this.level.getGameTime();
        var cluster = this.superCluster;
        var source = IActionSource.ofMachine(this);
        boolean running = false;
        boolean inserted = false;
        for (int i = 0; i < this.toolBatches.size() && this.superCluster == cluster; i++) {
            var batch = this.toolBatches.get(i);
            if (now < batch.readyAt()) {
                running = true;
            } else if (node.isActive()) {
                var storage = node.getGrid().getStorageService().getInventory();
                inserted |= batch.returns().injectIntoNetwork(storage, source, stack -> {});
            }
        }
        if (inserted) {
            this.toolBatches.removeIf(batch -> batch.returns().isEmpty());
            this.saveChanges();
        }
        return running || inserted;
    }

    public void wakeCoreNode() {
        this.getMainNode().ifPresent((grid, node) -> grid.getTickManager().alertDevice(node));
    }

    public long insertToNetwork(AEKey key, long amount) {
        var grid = this.getMainNode().getGrid();
        if (grid == null || !this.getMainNode().isActive() || amount <= 0) {
            return 0;
        }
        var storage = grid.getService(IStorageService.class);
        return storage.getInventory().insert(key, amount, Actionable.MODULATE, IActionSource.ofMachine(this));
    }

    @Override
    public @Nullable IGrid getGrid() {
        return this.getMainNode().getGrid();
    }

    @Override
    public InternalInventory getTerminalPatternInventory() {
        if (!this.core || this.superCluster == null) {
            return EMPTY_PATTERN_INVENTORY;
        }
        var inventories = this.superCluster.getPatternInventories();
        return inventories.length == 0 ? EMPTY_PATTERN_INVENTORY : new CombinedInternalInventory(inventories);
    }

    /** 对齐原版矩阵：外部存储总线只能插入编码样板，不能抽取。 */
    public IItemHandler getExposedPatternItemHandler() {
        if (this.superCluster == null) {
            return EmptyHandler.INSTANCE;
        }
        return this.superCluster.getPatternInputHandler();
    }

    @Override
    public <T> @NotNull LazyOptional<T> getCapability(@NotNull Capability<T> capability,
            @Nullable Direction facing) {
        if (capability == ForgeCapabilities.ITEM_HANDLER) {
            return LazyOptional.of(this::getExposedPatternItemHandler).cast();
        }
        return super.getCapability(capability, facing);
    }

    @Override
    public boolean isVisibleInTerminal() {
        return this.core && this.superCluster != null;
    }

    @Override
    public PatternContainerGroup getTerminalGroup() {
        var icon = AEItemKey.of(ModItems.SUPER_ASSEMBLER_MATRIX_FRAME.get());
        return new PatternContainerGroup(
                icon,
                Component.translatable("block.extendedae_plus.super_assembler_matrix_frame"),
                List.of(Component.translatable("gui.extendedae_plus.super_assembler_matrix.pattern"))
        );
    }

    public void refreshCraftingProvider() {
        ICraftingProvider.requestUpdate(this.getMainNode());
    }

    private java.util.Iterator<IGridNode> getMultiblockNodes() {
        return this.unloading || this.superCluster == null
                ? java.util.Collections.emptyIterator()
                : this.superCluster.getGridNodes();
    }

    @Override
    public void onMainNodeStateChanged(IGridNodeListener.State reason) {
        this.eap$updateSuperMatrixStatus();
    }
}
