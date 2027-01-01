package com.extendedae_plus.ae.wireless;

import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.util.wireless.WirelessTeamUtil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** 服务端按维度、频率及网络所有者匹配主端和从端。 */
public final class WirelessMasterRegistry {
    public static final UUID PUBLIC_NETWORK_UUID = new UUID(0, 0);
    private static final Map<Key, WeakReference<WirelessMasterLink>> MASTERS = new HashMap<>();
    private static final Map<Key, WeakHashMap<WirelessSlaveLink, Boolean>> SUBSCRIBERS = new HashMap<>();
    private static final Set<Key> TOPOLOGY_CHANGES = new HashSet<>();
    private static final AtomicBoolean REFRESH_REQUESTED = new AtomicBoolean();
    private static boolean crossDimension;
    private static double maxRange;
    private static boolean refreshingKeys;

    private WirelessMasterRegistry() {
    }

    record Key(@Nullable ResourceKey<Level> dimension, long frequency, UUID owner) {
    }

    static Key key(ServerLevel level, long frequency, @Nullable UUID placerId) {
        UUID owner = placerId == null ? PUBLIC_NETWORK_UUID : WirelessTeamUtil.getNetworkOwnerUUID(level, placerId);
        return new Key(ModConfigs.WIRELESS_CROSS_DIM_ENABLE.get() ? null : level.dimension(), frequency, owner);
    }

    static boolean register(Key key, WirelessMasterLink link) {
        var existing = get(key);
        if (existing != null && existing != link.endpoint()) {
            return false;
        }
        MASTERS.put(key, new WeakReference<>(link));
        return true;
    }

    static void unregister(Key key, WirelessMasterLink link) {
        var ref = MASTERS.get(key);
        if (ref != null && ref.get() == link) {
            MASTERS.remove(key);
            notifySubscribers(key);
        }
    }

    public static @Nullable IWirelessEndpoint get(ServerLevel level, long frequency, @Nullable UUID placerId) {
        return level == null || frequency == 0 ? null : get(key(level, frequency, placerId));
    }

    static @Nullable IWirelessEndpoint get(Key key) {
        var ref = MASTERS.get(key);
        var link = ref == null ? null : ref.get();
        var endpoint = link == null ? null : link.endpoint();
        if (endpoint == null || endpoint.isEndpointRemoved() || endpoint.getGridNode() == null) {
            MASTERS.remove(key);
            return null;
        }
        return endpoint;
    }

    static void subscribe(Key key, WirelessSlaveLink link) {
        SUBSCRIBERS.computeIfAbsent(key, ignored -> new WeakHashMap<>()).put(link, Boolean.TRUE);
    }

    static void unsubscribe(Key key, WirelessSlaveLink link) {
        var links = SUBSCRIBERS.get(key);
        if (links != null) {
            links.remove(link);
            if (links.isEmpty()) {
                SUBSCRIBERS.remove(key);
            }
        }
    }

    static void notifySubscribers(Key key) {
        var links = SUBSCRIBERS.get(key);
        if (links != null) {
            if (refreshingKeys) {
                TOPOLOGY_CHANGES.add(key);
                return;
            }
            // 连接变更会同步触发宿主回调，回调可能修改当前订阅集合。
            for (var link : List.copyOf(links.keySet())) {
                link.refreshConnection();
            }
        }
    }

    static void scheduleSubscriberRefresh(Key key) {
        if (SUBSCRIBERS.containsKey(key)) {
            // AE2 尚在调整连接两端的节点与网格，必须延后重新匹配。
            TOPOLOGY_CHANGES.add(key);
        }
    }

    /** 在服务端主线程处理队伍归属及配置变更。 */
    public static void requestRefresh() {
        REFRESH_REQUESTED.set(true);
    }

    public static boolean refreshIfRequested() {
        boolean refresh = REFRESH_REQUESTED.getAndSet(false)
                || crossDimension != ModConfigs.WIRELESS_CROSS_DIM_ENABLE.get() || maxRange != ModConfigs.WIRELESS_MAX_RANGE.get();
        if (refresh) {
            crossDimension = ModConfigs.WIRELESS_CROSS_DIM_ENABLE.get();
            maxRange = ModConfigs.WIRELESS_MAX_RANGE.get();
            refreshNetworkKeys();
        }
        if (!TOPOLOGY_CHANGES.isEmpty()) {
            var changed = List.copyOf(TOPOLOGY_CHANGES);
            TOPOLOGY_CHANGES.clear();
            changed.forEach(WirelessMasterRegistry::notifySubscribers);
        }
        return refresh;
    }

    private static void refreshNetworkKeys() {
        var masters = new ArrayList<WirelessMasterLink>();
        for (var reference : MASTERS.values()) {
            var link = reference.get();
            if (link != null) {
                masters.add(link);
            }
        }
        var links = new ArrayList<WirelessSlaveLink>();
        for (var group : SUBSCRIBERS.values()) {
            links.addAll(group.keySet());
        }
        refreshingKeys = true;
        try {
            // 先释放失效键，允许主端交换键或合并维度后重新注册。
            masters.forEach(WirelessMasterLink::unregisterIfKeyChanged);
            masters.forEach(WirelessMasterLink::refreshRegistration);
            links.forEach(WirelessSlaveLink::updateSubscription);
            // 先解除失效连接，防止原所有者与新所有者的网格在迁移期间合并。
            links.forEach(WirelessSlaveLink::disconnectIfTargetChanged);
            links.forEach(WirelessSlaveLink::refreshConnection);
        } finally {
            refreshingKeys = false;
        }
    }

    public static void clear() {
        MASTERS.clear();
        SUBSCRIBERS.clear();
        TOPOLOGY_CHANGES.clear();
        REFRESH_REQUESTED.set(false);
    }
}
