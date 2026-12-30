package com.extendedae_plus.content.wireless;

import appeng.api.networking.*;
import appeng.api.util.AECableType;
import appeng.blockentity.AEBaseBlockEntity;
import com.extendedae_plus.ae.wireless.IWirelessEndpoint;
import com.extendedae_plus.ae.wireless.WirelessMasterLink;
import com.extendedae_plus.ae.wireless.WirelessSlaveLink;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.init.ModBlockEntities;
import com.extendedae_plus.init.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Objects;
import java.util.UUID;

/**
 * 无线收发器方块实体（骨架）：
 * - 主/从模式切换；
 * - 频率设置；
 * - 集成 AE2 节点；
 * - 集成无线主/从逻辑。
 */
public class WirelessTransceiverBlockEntity extends AEBaseBlockEntity implements IWirelessEndpoint, IInWorldGridNodeHost {

    private IManagedGridNode managedNode;
    @Nullable
    private CompoundTag unloadedNodeData;

    private long frequency = 1L;
    private boolean masterMode = false;
    private boolean locked = false;
    
    @Nullable
    private UUID placerId; // 放置者UUID，用于队伍隔离
    @Nullable
    private String placerName; // 放置者名称，用于显示

    private boolean beingRemoved = false;
    private boolean physicalConnectionsChanged;

    private final WirelessMasterLink masterLink = new WirelessMasterLink(this);
    private final WirelessSlaveLink slaveLink = new WirelessSlaveLink(this, () -> {});

    public WirelessTransceiverBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.WIRELESS_TRANSCEIVER_BE.get(), pos, state);
        this.managedNode = createManagedNode();
    }

    /* ===================== Tick ===================== */
    static void serverTick(Level level, BlockPos pos, BlockState state, WirelessTransceiverBlockEntity be) {
        if (level instanceof ServerLevel serverLevel && !be.isEndpointRemoved()) {
            // 周期重试主端注册冲突，并重新解析团队归属和跨维设置。
            if (be.masterMode && serverLevel.getServer().getTickCount() % 20 == 0) {
                be.refreshWirelessLink();
            }
            if (be.physicalConnectionsChanged) {
                be.physicalConnectionsChanged = false;
                be.masterLink.refreshSubscribers();
            }
            be.updateStates();
        }
    }

    public void releaseForPhysicalConnection(IGridNode first, IGridNode second) {
        masterLink.releaseForPhysicalConnection(first, second);
    }

    public void updateStates() {
        if (this.level == null || this.level.isClientSide || this.isEndpointRemoved()
                || !(this.getBlockState().getBlock() instanceof WirelessTransceiverBlock)) {
            return;
        }
        IGridNode node = this.getGridNode();
        int states=5;

        if (node != null&&node.isActive()) {
            int usedCount=0;
            for(var connection: node.getConnections()){
                usedCount=Math.max(usedCount,connection.getUsedChannels());
            }

            if(usedCount>=32){
                states=4;
            }else if(usedCount>=24){
                states=3;
            }else if(usedCount>=16){
                states=2;
            }else if(usedCount>=8){
                states=1;
            }else if(usedCount>=0){
                states=0;
            }
        }

        BlockState currentState=this.getBlockState();
        if(currentState.getValue(WirelessTransceiverBlock.STATE)!=states){
            this.level.setBlock(this.worldPosition,currentState.setValue(WirelessTransceiverBlock.STATE,states),3);
        }
    }


    /* ===================== IInWorldGridNodeHost ===================== */
    private IManagedGridNode createManagedNode() {
        return GridHelper.createManagedNode(this, NodeListener.INSTANCE)
                .setFlags(GridFlags.DENSE_CAPACITY)
                .setIdlePowerUsage(ModConfigs.WIRELESS_IDLE_POWER.get())
                .setTagName("wireless_node")
                .setInWorldNode(true)
                .setExposedOnSides(EnumSet.allOf(Direction.class))
                .setVisualRepresentation(ModItems.WIRELESS_TRANSCEIVER.get().getDefaultInstance());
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
        return this.getGridNode();
    }

    @Override
    public AECableType getCableConnectionType(Direction dir) {
        // 根据相邻方块的实际连接类型渲染（优先采用相邻主机返回的类型），回退为 GLASS。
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

    /* ===================== IWirelessEndpoint ===================== */
    @Override
    public ServerLevel getServerLevel() {
        Level lvl = super.getLevel();
        return lvl instanceof ServerLevel sl ? sl : null;
    }

    @Override
    public IGridNode getGridNode() {
        return this.managedNode.getNode();
    }

    @Override
    public boolean isEndpointRemoved() {
        return this.beingRemoved || super.isRemoved();
    }

    /* ===================== 公共方法（交互调用） ===================== */
    
    @Override
    public BlockPos getBlockPos() {
        return this.worldPosition;
    }
    
    /**
     * 设置放置者UUID和名称（在方块放置时调用）
     */
    void setPlacerId(@Nullable UUID placerId, @Nullable String placerName) {
        this.placerId = placerId;
        this.placerName = placerName;
        refreshWirelessLink();
        this.setChanged();
    }
    
    @Nullable
    public UUID getPlacerId() {
        return this.placerId;
    }
    
    /**
     * 仅设置UUID（兼容旧代码）
     */
    public void setPlacerId(@Nullable UUID placerId) {
        this.setPlacerId(placerId, null);
    }
    
    @Nullable
    public String getPlacerName() {
        return this.placerName;
    }

    public long getFrequency() {
        return this.frequency;
    }

    public void setFrequency(long frequency) {
        if (this.locked) return;
        if (this.frequency == frequency) return;
        this.frequency = frequency;
        refreshWirelessLink();
        this.setChanged();
    }

    /**
     * 强制设置频率，忽略锁定状态
     * 用于扳手GUI等管理工具
     */
    public void setFrequencyForced(long frequency) {
        if (this.frequency == frequency) return;
        this.frequency = frequency;
        refreshWirelessLink();
        this.setChanged();
    }

    public boolean isMasterMode() {
        return this.masterMode;
    }

    void setMasterMode(boolean masterMode) {
        if (this.locked) return;
        if (this.masterMode == masterMode) return;
        this.masterMode = masterMode;
        refreshWirelessLink();
        this.setChanged();
    }

    public boolean isLocked() {
        return this.locked;
    }

    public void setLocked(boolean locked) {
        if (this.locked == locked) return;
        this.locked = locked;
        this.setChanged();
    }

    private void refreshWirelessLink() {
        if (this.masterMode) {
            this.slaveLink.onUnloadOrRemove();
            this.masterLink.updateStatus(this.frequency, this.placerId);
        } else {
            this.masterLink.onUnloadOrRemove();
            this.slaveLink.setTarget(this.frequency, this.placerId);
        }
    }

    void onRemoved() {
        cleanupForRemoval();
    }

    @Override
    public void onChunkUnloaded() {
        cleanupForRemoval();
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        cleanupForRemoval();
        super.setRemoved();
    }

    private void cleanupForRemoval() {
        if (this.beingRemoved) {
            return;
        }
        this.beingRemoved = true;
        this.masterLink.onUnloadOrRemove();
        this.slaveLink.onUnloadOrRemove();
        destroyManagedNode();
    }

    @Override
    public void onLoad() {
        this.beingRemoved = false;
        super.onLoad();
        if (this.getServerLevel() == null) {
            return;
        }
        GridHelper.onFirstTick(this, be -> {
            if (!be.isEndpointRemoved() && !be.managedNode.isReady()) {
                be.managedNode.create(be.getLevel(), be.getBlockPos());
                be.unloadedNodeData = null;
                be.refreshWirelessLink();
            }
        });
    }

    @Override
    public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        this.frequency = tag.getLong("frequency");
        this.masterMode = tag.getBoolean("master");
        this.locked = tag.getBoolean("locked");

        this.placerId = tag.hasUUID("placerId") ? tag.getUUID("placerId") : null;
        this.placerName = tag.contains("placerName") ? tag.getString("placerName") : null;
        this.unloadedNodeData = null;
        this.managedNode.loadFromNBT(tag);
        if (this.managedNode.isReady()) {
            refreshWirelessLink();
            if (this.masterMode) {
                this.masterLink.refreshSubscribers();
            }
        }
    }

    /* ===================== NBT ===================== */
    @Override
    public void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("frequency", this.frequency);
        tag.putBoolean("master", this.masterMode);
        tag.putBoolean("locked", this.locked);
        if (this.placerId != null) {
            tag.putUUID("placerId", this.placerId);
        }
        if (this.placerName != null) {
            tag.putString("placerName", this.placerName);
        }
        if (this.unloadedNodeData != null) {
            tag.merge(this.unloadedNodeData);
        } else {
            this.managedNode.saveToNBT(tag);
        }
    }

    /* ===================== AE2 节点监听 ===================== */
    enum NodeListener implements IGridNodeListener<WirelessTransceiverBlockEntity> {
        INSTANCE;
        @Override
        public void onSaveChanges(WirelessTransceiverBlockEntity host, IGridNode node) {
            host.setChanged();
        }

        @Override
        public void onInWorldConnectionChanged(WirelessTransceiverBlockEntity host, IGridNode node) {
            // AE2 在两端分别更新连接表，延迟到服务端刻处理以避免在拆网过程中重入。
            host.physicalConnectionsChanged = host.masterMode;
        }

        @Override
        public void onOwnerChanged(WirelessTransceiverBlockEntity host, IGridNode node) {}

        @Override
        public void onGridChanged(WirelessTransceiverBlockEntity host, IGridNode node) {}

        @Override
        public void onStateChanged(WirelessTransceiverBlockEntity host, IGridNode node, State state) {
            // 可在此响应 POWER/CHANNEL 等变化，刷新显示等
        }
    }
}
