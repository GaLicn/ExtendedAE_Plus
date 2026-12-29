package com.extendedae_plus.ae.wireless;

import org.jetbrains.annotations.Nullable;

/** 将收发器节点连接至标签网络的虚拟节点。 */
public class LabelLink {
    private final IWirelessEndpoint host;
    private final WirelessConnection connection = new WirelessConnection();
    @Nullable
    private LabelNetworkRegistry.LabelNetwork target;

    public LabelLink(IWirelessEndpoint host) {
        this.host = host;
    }

    public void setTarget(@Nullable LabelNetworkRegistry.LabelNetwork target) {
        if (this.target != target) {
            clearTarget();
            this.target = target;
        }
        updateStatus();
    }

    public void clearTarget() {
        connection.disconnect();
        if (target != null) {
            target.releaseIfIdle();
            target = null;
        }
    }

    public boolean isConnected() {
        return connection.isConnected();
    }

    public void updateStatus() {
        var level = host.getServerLevel();
        var hostNode = host.getGridNode();
        var targetNode = target == null ? null : target.node();
        if (host.isEndpointRemoved() || level == null || hostNode == null || targetNode == null
                || (target.dim() != null && !target.dim().equals(level.dimension()))) {
            connection.disconnect();
            return;
        }
        connection.connect(hostNode, targetNode);
    }
}
