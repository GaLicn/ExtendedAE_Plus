package com.extendedae_plus.ae.wireless;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.util.ExtendedAELogger;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * 从收发器连接器：
 * - 通过频率查找同维度主收发器；
 * - 校验距离（<= ModConfigs.WIRELESS_MAX_RANGE）；
 * - 动态创建/销毁 AE2 连接（GridConnection），实现"一主多从"。
 */
public class WirelessSlaveLink {
    private final IWirelessEndpoint host;
    private long frequency; // 0 未设置
    @Nullable
    private UUID placerId; // 放置者UUID

    @Nullable
    private IGridConnection connection;
    private boolean shutdown = true;
    private double distance;

    public WirelessSlaveLink(IWirelessEndpoint host) {
        this.host = Objects.requireNonNull(host);
    }
    
    public void setPlacerId(@Nullable UUID placerId) {
        this.placerId = placerId;
    }

    public long getFrequency() {
        return this.frequency;
    }

    public void setFrequency(long frequency) {
        if (this.frequency != frequency) {
            this.frequency = frequency;
            // 频率变更，立即尝试重连/断开
            this.updateStatus();
        }
    }

    public boolean isConnected() {
        return !this.shutdown && this.connection != null && WirelessGridConnection.isAttached(this.connection);
    }

    public double getDistance() {
        return this.distance;
    }

    /**
     * 建议在 BE 的 serverTick 或者频率/加载状态变化时调用。
     */
    public void updateStatus() {
        if (this.host.isEndpointRemoved()) {
            this.destroyConnection();
            return;
        }
        final ServerLevel level = this.host.getServerLevel();
        if (level == null || this.frequency == 0L) {
            this.destroyConnection();
            return;
        }

        // placerId可以为null（公共收发器模式）
        IWirelessEndpoint master = WirelessMasterRegistry.get(level, this.frequency, this.placerId);
        this.shutdown = false;
        this.distance = 0.0D;

        boolean crossDim = ModConfigs.WIRELESS_CROSS_DIM_ENABLE.get();
        if (master != null && !master.isEndpointRemoved() && (crossDim || master.getServerLevel() == level)) {
            if (!crossDim) {
                this.distance = Math.sqrt(master.getBlockPos().distSqr(this.host.getBlockPos()));
            }
            double maxRange = ModConfigs.WIRELESS_MAX_RANGE.get();
            if (crossDim || this.distance <= maxRange) {
                IGridNode slaveNode = this.host.getGridNode();
                IGridNode masterNode = master.getGridNode();
                if (slaveNode != null && masterNode != null) {
                    var existing = this.findExistingConnection(slaveNode, masterNode);
                    if (this.connection != null && this.connection != existing) {
                        this.disconnectCachedConnection();
                    }
                    if (existing != null) {
                        this.connection = existing;
                        return;
                    }
                    try {
                        this.connection = GridHelper.createConnection(slaveNode, masterNode);
                        return;
                    } catch (IllegalStateException ex) {
                        ExtendedAELogger.LOGGER.debug("无法建立无线收发器连接", ex);
                    }
                }
            } else {
                this.shutdown = true; // 超出范围
            }
        } else {
            this.shutdown = true; // 无主或主端不可用
        }

        // 需要关闭连接
        this.destroyConnection();
    }

    public void onUnloadOrRemove() {
        this.destroyConnection();
    }

    private void destroyConnection() {
        this.shutdown = true;
        if (this.connection != null) {
            this.disconnectCachedConnection();
            return;
        }
        // 缓存丢失时从从端节点找回无线直连。
        IGridNode slaveNode = this.host.getGridNode();
        if (slaveNode != null) {
            for (IGridConnection existing : slaveNode.getConnections()) {
                if (!existing.isInWorld() && existing.getOtherSide(slaveNode).getOwner() instanceof IWirelessEndpoint) {
                    WirelessGridConnection.disconnect(existing);
                }
            }
        }
    }

    private void disconnectCachedConnection() {
        WirelessGridConnection.disconnect(this.connection);
        this.connection = null;
    }

    /**
     * 在 AE2 中查找 a 与 b 之间是否已经有连接存在（用于复用，避免重复创建异常）。
     */
    @Nullable
    private IGridConnection findExistingConnection(IGridNode slaveNode, IGridNode masterNode) {
        for (IGridConnection existing : slaveNode.getConnections()) {
            if (existing.getOtherSide(slaveNode) == masterNode) {
                return existing;
            }
        }
        return null;
    }
}

