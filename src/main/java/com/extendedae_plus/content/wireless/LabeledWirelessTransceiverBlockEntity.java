package com.extendedae_plus.content.wireless;

import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import appeng.api.util.AECableType;
import appeng.blockentity.AEBaseBlockEntity;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.ae.wireless.IWirelessEndpoint;
import com.extendedae_plus.ae.wireless.LabelLink;
import com.extendedae_plus.ae.wireless.LabelNetworkRegistry;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.init.ModBlockEntities;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.menu.LabeledWirelessTransceiverMenu;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Objects;
import java.util.UUID;

public class LabeledWirelessTransceiverBlockEntity extends AEBaseBlockEntity implements IWirelessEndpoint, IInWorldGridNodeHost, MenuProvider {

    private IManagedGridNode managedNode;
    @Nullable
    private CompoundTag unloadedNodeData;

    private long frequency = 0L;
    @Nullable
    private String labelForDisplay;
    private boolean beingRemoved = false;

    @Nullable
    private UUID placerId;
    @Nullable
    private String placerName;

    private final LabelLink labelLink = new LabelLink(this);

    public LabeledWirelessTransceiverBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.LABELED_WIRELESS_TRANSCEIVER_BE.get(), pos, state);
        this.managedNode = createManagedNode();
    }

    private IManagedGridNode createManagedNode() {
        return GridHelper.createManagedNode(this, NodeListener.INSTANCE)
                .setFlags(GridFlags.DENSE_CAPACITY)
                .setIdlePowerUsage(ModConfigs.WIRELESS_IDLE_POWER.get())
                .setTagName("labeled_wireless_node")
                .setInWorldNode(true)
                .setExposedOnSides(EnumSet.allOf(Direction.class))
                .setVisualRepresentation(ModItems.LABELED_WIRELESS_TRANSCEIVER.get().getDefaultInstance());
    }

    private void destroyManagedNode() {
        if (this.managedNode.isReady()) {
            // 管理节点只允许初始化一次，重载时以保存的数据创建新节点。
            this.unloadedNodeData = new CompoundTag();
            this.managedNode.saveToNBT(this.unloadedNodeData);
            this.managedNode.destroy();
            this.managedNode = createManagedNode();
            this.managedNode.loadFromNBT(this.unloadedNodeData);
        }
    }

    @Override
    public @Nullable IGridNode getGridNode(Direction dir) {
        return getGridNode();
    }

    @Override
    public ServerLevel getServerLevel() {
        Level lvl = super.getLevel();
        return lvl instanceof ServerLevel sl ? sl : null;
    }

    @Override
    public BlockPos getBlockPos() {
        return this.worldPosition;
    }

    @Override
    public IGridNode getGridNode() {
        return this.managedNode.getNode();
    }

    @Override
    public boolean isEndpointRemoved() {
        return this.beingRemoved || super.isRemoved();
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.extendedae_plus.labeled_wireless_transceiver");
    }

    @Override
    public @Nullable AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new LabeledWirelessTransceiverMenu(id, this);
    }

    public void setPlacerId(@Nullable UUID placerId, @Nullable String placerName) {
        boolean ownerChanged = !Objects.equals(this.placerId, placerId);
        this.placerId = placerId;
        this.placerName = placerName;
        if (ownerChanged) refreshLabel();
        setChanged();
    }

    @Nullable
    public UUID getPlacerId() {
        return placerId;
    }

    @Nullable
    public String getPlacerName() {
        return placerName;
    }

    public void setPlacerIdFrom(ItemStack stack, @Nullable LivingEntity placer) {
        if (placer instanceof Player player) {
            this.setPlacerId(player.getUUID(), player.getName().getString());
        } else if (stack.has(DataComponents.CUSTOM_NAME)) {
            this.setPlacerId(null, stack.getHoverName().getString());
        }
    }

    public long getFrequency() {
        return frequency;
    }

    @Nullable
    public String getLabelForDisplay() {
        return labelForDisplay;
    }

    public void applyLabel(@Nullable String rawLabel) {
        ServerLevel level = getServerLevel();
        String label = LabelNetworkRegistry.normalizeLabel(rawLabel);
        if (level == null || isEndpointRemoved() || label == null) return;

        bindLabel(level, label, frequency);
    }

    private void bindLabel(ServerLevel level, String label, long previousChannel) {
        var network = LabelNetworkRegistry.get(level).register(level, label, placerId, this, previousChannel);
        if (network != null) updateBinding(label, network);
    }

    public void clearLabel() {
        ServerLevel level = getServerLevel();
        if (level != null) {
            LabelNetworkRegistry.get(level).unregister(this, frequency);
        }
        updateBinding(null, null);
    }

    public void disconnectLabelLink() {
        this.labelLink.clearTarget();
    }

    public void refreshLabel() {
        ServerLevel level = getServerLevel();
        if (level == null || isEndpointRemoved() || !this.managedNode.isReady()) return;

        var registry = LabelNetworkRegistry.get(level);
        var network = labelForDisplay == null ? null : registry.restore(level, labelForDisplay, placerId, this, frequency);
        if (network != null) {
            updateBinding(labelForDisplay, network);
        } else {
            clearLabel();
        }
    }

    private void updateBinding(@Nullable String label, @Nullable LabelNetworkRegistry.LabelNetwork network) {
        long channel = network == null ? 0L : network.channel();
        boolean changed = this.frequency != channel || !Objects.equals(this.labelForDisplay, label);
        this.frequency = channel;
        this.labelForDisplay = label;
        this.labelLink.setTarget(network);
        updateState();
        if (changed) {
            setChanged();
        }
    }

    public void onRemoved() {
        disconnectForRemoval();
        ServerLevel serverLevel = getServerLevel();
        if (serverLevel != null) {
            LabelNetworkRegistry.get(serverLevel).unregister(this, frequency);
        }
    }

    @Override
    public void onChunkUnloaded() {
        // 区块卸载仅断开运行时连接，后续 setRemoved 保留 SavedData 中的端点。
        disconnectForRemoval();
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        if (!this.beingRemoved) onRemoved();
        super.setRemoved();
    }

    private void disconnectForRemoval() {
        if (this.beingRemoved) {
            return;
        }
        this.beingRemoved = true;
        ServerLevel level = getServerLevel();
        if (level != null) {
            LabelNetworkRegistry.get(level).removeLoadedEndpoint(this);
        }
        this.labelLink.clearTarget();
        destroyManagedNode();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, LabeledWirelessTransceiverBlockEntity be) {
        if (!(level instanceof ServerLevel)) return;
        if (ExtendedAEPlus.isServerStopping()) return;
        be.updateState();
    }

    private void updateState() {
        if (this.level == null || this.level.isClientSide) return;
        if (ExtendedAEPlus.isServerStopping()) return;
        if (this.beingRemoved || this.isRemoved()) return;
        BlockState currentState = this.getBlockState();
        if (!(currentState.getBlock() instanceof LabeledWirelessTransceiverBlock)) {
            return;
        }

        IGridNode node = this.getGridNode();
        boolean online = false;
        if (node != null && node.isActive()) {
            try {
                var grid = node.getGrid();
                online = grid != null && grid.getEnergyService().isNetworkPowered();
            } catch (Throwable ignored) {
                online = false;
            }
        }

        if (currentState.getValue(LabeledWirelessTransceiverBlock.STATE) != online) {
            this.level.setBlock(this.worldPosition, currentState.setValue(LabeledWirelessTransceiverBlock.STATE, online), 3);
        }
    }

    @Override
    public AECableType getCableConnectionType(Direction dir) {
        if (this.level == null) return AECableType.GLASS;
        var adjacentPos = this.worldPosition.relative(dir);
        if (!Objects.requireNonNull(this.getLevel()).hasChunkAt(adjacentPos)) return AECableType.GLASS;
        var adjacentHost = GridHelper.getNodeHost(this.getLevel(), adjacentPos);
        if (adjacentHost != null) {
            var t = adjacentHost.getCableConnectionType(dir.getOpposite());
            if (t != null) return t;
        }
        return AECableType.GLASS;
    }

    @Override
    public void onLoad() {
        this.beingRemoved = false;
        super.onLoad();
        ServerLevel sl = getServerLevel();
        if (sl == null) return;
        LabelNetworkRegistry.get(sl).addLoadedEndpoint(this);
        GridHelper.onFirstTick(this, be -> {
            if (!be.isEndpointRemoved() && !be.managedNode.isReady()) {
                be.managedNode.create(be.getLevel(), be.getBlockPos());
                be.unloadedNodeData = null;
                be.refreshLabel();
            }
        });
    }

    @Override
    public void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("frequency", frequency);
        if (labelForDisplay != null) {
            tag.putString("label", labelForDisplay);
        }
        if (placerId != null) {
            tag.putUUID("placerId", placerId);
        }
        if (placerName != null) {
            tag.putString("placerName", placerName);
        }
        if (this.unloadedNodeData != null) {
            tag.merge(this.unloadedNodeData);
        } else {
            this.managedNode.saveToNBT(tag);
        }
    }

    @Override
    public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        String previousLabel = this.labelForDisplay;
        long previousChannel = this.frequency;
        String loadedLabel = tag.contains("label") ? tag.getString("label") : null;

        this.frequency = tag.getLong("frequency");
        this.labelForDisplay = LabelNetworkRegistry.normalizeLabel(loadedLabel);
        this.placerId = tag.hasUUID("placerId") ? tag.getUUID("placerId") : null;
        this.placerName = tag.contains("placerName") ? tag.getString("placerName") : null;
        this.unloadedNodeData = null;
        this.managedNode.loadFromNBT(tag);
        ServerLevel level = getServerLevel();
        if (this.managedNode.isReady() && level != null && !isEndpointRemoved()) {
            if (previousLabel != null && previousChannel == this.frequency && this.labelForDisplay != null
                    && !previousLabel.equals(this.labelForDisplay)) {
                // 已加载端点的 NBT 标签被改写时，按主动改绑处理。
                bindLabel(level, this.labelForDisplay, previousChannel);
                if (previousChannel == this.frequency) refreshLabel();
            } else {
                if (previousChannel != this.frequency) {
                    LabelNetworkRegistry.get(level).unregister(this, previousChannel);
                }
                refreshLabel();
            }
            if (previousChannel != this.frequency || !Objects.equals(loadedLabel, this.labelForDisplay)) setChanged();
        }
    }

    enum NodeListener implements IGridNodeListener<LabeledWirelessTransceiverBlockEntity> {
        INSTANCE;
        @Override
        public void onSaveChanges(LabeledWirelessTransceiverBlockEntity host, IGridNode node) {
            host.setChanged();
        }
        @Override
        public void onStateChanged(LabeledWirelessTransceiverBlockEntity host, IGridNode node, State state) {
        }
        @Override
        public void onInWorldConnectionChanged(LabeledWirelessTransceiverBlockEntity host, IGridNode node) {
        }
        @Override
        public void onGridChanged(LabeledWirelessTransceiverBlockEntity host, IGridNode node) {
        }
        @Override
        public void onOwnerChanged(LabeledWirelessTransceiverBlockEntity host, IGridNode node) {}
    }
}
