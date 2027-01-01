package com.extendedae_plus.ae.wireless;

import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** 主端只在节点就绪后注册，注销使用注册时的完整键。 */
public class WirelessMasterLink {
    private final IWirelessEndpoint host;
    @Nullable
    private WirelessMasterRegistry.Key registeredKey;
    @Nullable
    private UUID placerId;
    private long frequency;

    public WirelessMasterLink(IWirelessEndpoint host) {
        this.host = host;
    }

    public void updateStatus(long frequency, @Nullable UUID placerId) {
        this.frequency = frequency;
        this.placerId = placerId;
        refreshRegistration();
    }

    void refreshRegistration() {
        var key = resolveKey();
        if (key != null && key.equals(registeredKey) && WirelessMasterRegistry.get(key) == host) {
            return;
        }
        onUnloadOrRemove();
        if (key != null && WirelessMasterRegistry.register(key, this)) {
            registeredKey = key;
            WirelessMasterRegistry.notifySubscribers(key);
        }
    }

    void unregisterIfKeyChanged() {
        if (registeredKey != null && !registeredKey.equals(resolveKey())) {
            onUnloadOrRemove();
        }
    }

    private @Nullable WirelessMasterRegistry.Key resolveKey() {
        var level = host.getServerLevel();
        if (frequency == 0 || level == null || host.isEndpointRemoved() || host.getGridNode() == null) {
            return null;
        }
        return WirelessMasterRegistry.key(level, frequency, placerId);
    }

    IWirelessEndpoint endpoint() {
        return host;
    }

    public void refreshSubscribers() {
        if (registeredKey != null) {
            WirelessMasterRegistry.notifySubscribers(registeredKey);
        }
    }

    public void scheduleSubscriberRefresh() {
        if (registeredKey != null) {
            WirelessMasterRegistry.scheduleSubscriberRefresh(registeredKey);
        }
    }

    public void onUnloadOrRemove() {
        if (registeredKey != null) {
            var key = registeredKey;
            registeredKey = null;
            WirelessMasterRegistry.unregister(key, this);
        }
    }
}
