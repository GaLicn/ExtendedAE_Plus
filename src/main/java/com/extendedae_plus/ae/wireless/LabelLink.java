package com.extendedae_plus.ae.wireless;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import com.extendedae_plus.util.ExtendedAELogger;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 标签无线收发器的连接器。
 * - 将 BE 的 in-world 节点连接到标签网络的虚拟节点。
 * - 只维护物理连接，不负责注册/反注册标签。
 */
public class LabelLink {
    private final IWirelessEndpoint host;
    @Nullable
    private IGridConnection connection;

    @Nullable
    private LabelNetworkRegistry.LabelNetwork target;

    public LabelLink(IWirelessEndpoint host) {
        this.host = host;
    }

    public void setTarget(@Nullable LabelNetworkRegistry.LabelNetwork target) {
        if (this.target != target) {
            destroyConnection();
        }
        this.target = target;
        updateStatus();
    }

    public void clearTarget() {
        setTarget(null);
    }

    public boolean isConnected() {
        return this.connection != null && WirelessGridConnection.isAttached(this.connection);
    }

    /**
     * 在 serverTick 或标签变化时调用。
     */
    public void updateStatus() {
        if (host.isEndpointRemoved()) {
            destroyConnection();
            return;
        }
        if (target == null) {
            destroyConnection();
            return;
        }

        final ServerLevel hostLevel = host.getServerLevel();
        if (hostLevel == null) {
            destroyConnection();
            return;
        }

        // 维度校验：未开启跨维且维度不匹配则断开
        ResourceKey<Level> targetDim = target.dim();
        if (targetDim != null && targetDim != hostLevel.dimension()) {
            destroyConnection();
            return;
        }

        IGridNode hostNode = host.getGridNode();
        IGridNode targetNode = target.node();
        if (hostNode == null || targetNode == null) {
            destroyConnection();
            return;
        }

        var existing = findExistingConnection(hostNode, targetNode);
        if (this.connection != null && this.connection != existing) {
            disconnectCachedConnection();
        }
        if (existing != null) {
            this.connection = existing;
            return;
        }
        try {
            this.connection = GridHelper.createConnection(hostNode, targetNode);
        } catch (IllegalStateException ex) {
            ExtendedAELogger.LOGGER.debug("无法建立标签无线收发器连接", ex);
        }
    }

    public void onUnloadOrRemove() {
        destroyConnection();
        this.target = null;
    }

    private void destroyConnection() {
        if (this.connection != null) {
            disconnectCachedConnection();
            return;
        }
        IGridNode hostNode = this.host.getGridNode();
        IGridNode targetNode = this.target == null ? null : this.target.node();
        if (hostNode != null && targetNode != null) {
            var existing = findExistingConnection(hostNode, targetNode);
            if (existing != null) {
                WirelessGridConnection.disconnect(existing);
            }
        }
    }

    private void disconnectCachedConnection() {
        WirelessGridConnection.disconnect(this.connection);
        this.connection = null;
    }

    @Nullable
    private IGridConnection findExistingConnection(IGridNode hostNode, IGridNode targetNode) {
        for (IGridConnection existing : hostNode.getConnections()) {
            if (existing.getOtherSide(hostNode) == targetNode) {
                return existing;
            }
        }
        return null;
    }
}
