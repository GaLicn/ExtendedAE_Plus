package com.extendedae_plus.ae.wireless;

import appeng.api.networking.IGridNode;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** 主端只在节点就绪后注册，注销使用注册时的完整键。 */
public class WirelessMasterLink {
    private final IWirelessEndpoint host;
    @Nullable
    private WirelessMasterRegistry.Key registeredKey;

    public WirelessMasterLink(IWirelessEndpoint host) {
        this.host = host;
    }

    public void updateStatus(long frequency, @Nullable UUID placerId) {
        var level = host.getServerLevel();
        if (frequency == 0 || level == null || host.isEndpointRemoved() || host.getGridNode() == null) {
            onUnloadOrRemove();
            return;
        }
        var key = WirelessMasterRegistry.key(level, frequency, placerId);
        if (key.equals(registeredKey)) {
            return;
        }
        onUnloadOrRemove();
        if (WirelessMasterRegistry.register(key, host)) {
            registeredKey = key;
        }
    }

    public void refreshSubscribers() {
        if (registeredKey != null) {
            WirelessMasterRegistry.notifySubscribers(registeredKey);
        }
    }

    public void releaseForPhysicalConnection(IGridNode first, IGridNode second) {
        if (registeredKey != null) {
            WirelessMasterRegistry.releaseForPhysicalConnection(registeredKey, first, second);
        }
    }

    public void onUnloadOrRemove() {
        if (registeredKey != null) {
            var key = registeredKey;
            registeredKey = null;
            WirelessMasterRegistry.unregister(key, host);
        }
    }
}
