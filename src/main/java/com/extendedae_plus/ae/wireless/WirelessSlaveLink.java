package com.extendedae_plus.ae.wireless;

import appeng.api.networking.IGridNode;
import com.extendedae_plus.config.ModConfigs;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** 从端在节点就绪后订阅频道，主端变更时直接更新连接。 */
public class WirelessSlaveLink {
    private final IWirelessEndpoint host;
    private final WirelessConnection connection = new WirelessConnection();
    private final Runnable stateChanged;
    @Nullable
    private WirelessMasterRegistry.Key subscription;
    @Nullable
    private UUID placerId;
    private long frequency;
    private boolean connected;

    public WirelessSlaveLink(IWirelessEndpoint host, Runnable stateChanged) {
        this.host = host;
        this.stateChanged = stateChanged;
    }

    public void setTarget(long frequency, @Nullable UUID placerId) {
        this.frequency = frequency;
        this.placerId = placerId;
        updateStatus();
    }

    public void updateStatus() {
        updateSubscription();
        refreshConnection();
    }

    void updateSubscription() {
        var level = host.getServerLevel();
        if (frequency == 0 || level == null || host.isEndpointRemoved() || host.getGridNode() == null) {
            unsubscribe();
            return;
        }
        var key = WirelessMasterRegistry.key(level, frequency, placerId);
        if (!key.equals(subscription)) {
            unsubscribe();
            subscription = key;
            WirelessMasterRegistry.subscribe(key, this);
        }
    }

    void disconnectIfTargetChanged() {
        var target = matchingMasterNode();
        if (target == null || !connection.connects(host.getGridNode(), target)) {
            connection.disconnect();
        }
    }

    void refreshConnection() {
        var node = host.getGridNode();
        var target = matchingMasterNode();
        if (node == null || target == null) {
            connection.disconnect();
        } else {
            connection.connect(node, target);
        }
        boolean live = connection.isConnected();
        if (connected != live) {
            connected = live;
            stateChanged.run();
        }
    }

    private @Nullable IGridNode matchingMasterNode() {
        var master = subscription == null ? null : WirelessMasterRegistry.get(subscription);
        return master == null || host.isEndpointRemoved() || !withinRange(master) ? null : master.getGridNode();
    }

    private boolean withinRange(IWirelessEndpoint master) {
        if (subscription.dimension() == null) {
            return true;
        }
        double range = ModConfigs.WIRELESS_MAX_RANGE.get();
        return master.getServerLevel() == host.getServerLevel()
                && master.getBlockPos().distSqr(host.getBlockPos()) <= range * range;
    }

    public boolean isConnected() {
        return connection.isConnected();
    }

    public void onUnloadOrRemove() {
        unsubscribe();
        connection.disconnect();
        connected = false;
    }

    private void unsubscribe() {
        if (subscription != null) {
            WirelessMasterRegistry.unsubscribe(subscription, this);
            subscription = null;
        }
    }
}
