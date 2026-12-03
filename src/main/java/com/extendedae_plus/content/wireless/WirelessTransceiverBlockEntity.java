package com.extendedae_plus.content.wireless;

import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridNode;
import appeng.api.util.AECableType;
import appeng.blockentity.grid.AENetworkedBlockEntity;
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

import java.util.Objects;
import java.util.UUID;

/**
 * 无线收发器方块实体（骨架）：
 * - 主/从模式切换；
 * - 频率设置；
 * - 集成 AE2 节点；
 * - 集成无线主/从逻辑。
 */
public class WirelessTransceiverBlockEntity extends AENetworkedBlockEntity implements IWirelessEndpoint {

    private long frequency = 1L;
    private boolean masterMode = false;
    private boolean locked = false;
    
    @Nullable
    private UUID placerId; // 放置者UUID，用于队伍隔离
    @Nullable
    private String placerName; // 放置者名称，用于显示

    private boolean beingRemoved = false;

    private final WirelessMasterLink masterLink;
    private final WirelessSlaveLink slaveLink;

    public WirelessTransceiverBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.WIRELESS_TRANSCEIVER_BE.get(), pos, state);
        // 基类默认使用 proxy，这里沿用旧存档的节点键。
        getMainNode().setFlags(GridFlags.DENSE_CAPACITY)
                .setIdlePowerUsage(ModConfigs.WIRELESS_IDLE_POWER.get())
                .setTagName("wireless_node")
                .setVisualRepresentation(ModItems.WIRELESS_TRANSCEIVER.get().getDefaultInstance());
        // 初始化无线逻辑
        this.masterLink = new WirelessMasterLink(this);
        this.slaveLink = new WirelessSlaveLink(this);
    }

    /* ===================== Tick ===================== */
    static void serverTick(Level level, BlockPos pos, BlockState state, WirelessTransceiverBlockEntity be) {
        if (!(level instanceof ServerLevel) || be.isEndpointRemoved() || !be.getMainNode().isReady()) return;
        if (be.masterMode) {
            // 主端周期重试冲突后失败的注册，并同步团队所有者键。
            be.masterLink.updateStatus();
        } else {
            // 从端需要周期检查与维护连接
            be.slaveLink.updateStatus();
        }
        be.updateStates();
    }

    public void updateStates() {
        if(this.level== null||this.level.isClientSide) return;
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
    public @Nullable IGridNode getGridNode() {
        return getMainNode().getNode();
    }

    @Override
    public boolean isEndpointRemoved() {
        return this.beingRemoved || this.isRemoved();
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
        if (this.placerId != null && !this.placerId.equals(placerId)) {
            // 如果所有者改变，需要重新注册
            if (this.masterMode) {
                this.masterLink.onUnloadOrRemove();
            } else {
                this.slaveLink.onUnloadOrRemove();
            }
        }
        this.placerId = placerId;
        this.placerName = placerName;
        this.masterLink.setPlacerId(placerId);
        this.slaveLink.setPlacerId(placerId);
        if (this.masterMode && this.frequency != 0L) {
            // 所有者变化后用新键重新注册主端。
            this.masterLink.setFrequency(this.frequency);
        }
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
        if (this.isMasterMode()) {
            this.masterLink.setFrequency(frequency);
        } else {
            this.slaveLink.setFrequency(frequency);
        }
        this.setChanged();
    }

    /**
     * 强制设置频率，忽略锁定状态
     * 用于扳手GUI等管理工具
     */
    public void setFrequencyForced(long frequency) {
        if (this.frequency == frequency) return;
        this.frequency = frequency;
        if (this.isMasterMode()) {
            this.masterLink.setFrequency(frequency);
        } else {
            this.slaveLink.setFrequency(frequency);
        }
        this.setChanged();
    }

    public boolean isMasterMode() {
        return this.masterMode;
    }

    void setMasterMode(boolean masterMode) {
        if (this.locked) return;
        if (this.masterMode == masterMode) return;
        // 切换前清理原模式状态
        if (this.masterMode) {
            this.masterLink.onUnloadOrRemove();
        } else {
            this.slaveLink.onUnloadOrRemove();
        }
        this.masterMode = masterMode;
        // 切换后应用频率
        if (this.masterMode) {
            this.masterLink.setFrequency(this.frequency);
        } else {
            this.slaveLink.setFrequency(this.frequency);
        }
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

    @Override
    public void onChunkUnloaded() {
        disconnectWireless();
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        disconnectWireless();
        super.setRemoved();
    }

    private void disconnectWireless() {
        // 无线清理需要在基类销毁主节点之前完成。
        if (!this.beingRemoved) {
            this.beingRemoved = true;
            if (this.masterMode) {
                this.masterLink.onUnloadOrRemove();
            } else {
                this.slaveLink.onUnloadOrRemove();
            }
        }
    }

    @Override
    public void onReady() {
        super.onReady();
        this.beingRemoved = false;
        if (this.masterMode) {
            this.masterLink.setFrequency(this.frequency);
        } else {
            this.slaveLink.setFrequency(this.frequency);
        }
    }

    @Override
    public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        this.frequency = tag.getLong("frequency");
        this.masterMode = tag.getBoolean("master");
        this.locked = tag.getBoolean("locked");

        if (tag.hasUUID("placerId")) {
            this.placerId = tag.getUUID("placerId");
            this.masterLink.setPlacerId(this.placerId);
            this.slaveLink.setPlacerId(this.placerId);
        }

        if (tag.contains("placerName")) {
            this.placerName = tag.getString("placerName");
        }

        // 应用到链接器
        if (this.masterMode) {
            this.masterLink.setFrequency(this.frequency);
        } else {
            this.slaveLink.setFrequency(this.frequency);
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
    }
}
