package com.extendedae_plus.ae.wireless;

import appeng.api.networking.IGridNode;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.util.wireless.WirelessTeamUtil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** 服务端按维度、频率及网络所有者匹配主端和从端。 */
public final class WirelessMasterRegistry {
    public static final UUID PUBLIC_NETWORK_UUID = new UUID(0, 0);
    private static final Map<Key, WeakReference<IWirelessEndpoint>> MASTERS = new HashMap<>();
    private static final Map<Key, WeakHashMap<WirelessSlaveLink, Boolean>> SUBSCRIBERS = new HashMap<>();
    private static final AtomicBoolean REFRESH_REQUESTED = new AtomicBoolean();

    private WirelessMasterRegistry() {
    }

    record Key(@Nullable ResourceKey<Level> dimension, long frequency, UUID owner) {
    }

    static Key key(ServerLevel level, long frequency, @Nullable UUID placerId) {
        UUID owner = placerId == null ? PUBLIC_NETWORK_UUID : WirelessTeamUtil.getNetworkOwnerUUID(level, placerId);
        return new Key(ModConfigs.WIRELESS_CROSS_DIM_ENABLE.get() ? null : level.dimension(), frequency, owner);
    }

    static boolean register(Key key, IWirelessEndpoint endpoint) {
        var existing = get(key);
        if (existing != null && existing != endpoint) {
            return false;
        }
        MASTERS.put(key, new WeakReference<>(endpoint));
        notifySubscribers(key);
        return true;
    }

    static void unregister(Key key, IWirelessEndpoint endpoint) {
        var ref = MASTERS.get(key);
        if (ref != null && ref.get() == endpoint) {
            MASTERS.remove(key);
            notifySubscribers(key);
        }
    }

    public static @Nullable IWirelessEndpoint get(ServerLevel level, long frequency, @Nullable UUID placerId) {
        return level == null || frequency == 0 ? null : get(key(level, frequency, placerId));
    }

    static @Nullable IWirelessEndpoint get(Key key) {
        var ref = MASTERS.get(key);
        var endpoint = ref == null ? null : ref.get();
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

    static void releaseForPhysicalConnection(Key key, IGridNode first, IGridNode second) {
        var links = SUBSCRIBERS.get(key);
        if (links != null) {
            for (var link : List.copyOf(links.keySet())) {
                if (link.releaseForPhysicalConnection(first, second)) {
                    return;
                }
            }
        }
    }

    static void notifySubscribers(Key key) {
        var links = SUBSCRIBERS.get(key);
        if (links != null) {
            // 连接变更会同步触发宿主回调，回调可能修改当前订阅集合。
            for (var link : List.copyOf(links.keySet())) {
                link.refreshConnection();
            }
        }
    }

    /** 在服务端主线程处理队伍归属及配置变更。 */
    public static void requestRefresh() {
        REFRESH_REQUESTED.set(true);
    }

    public static void refreshIfRequested() {
        if (!REFRESH_REQUESTED.getAndSet(false)) {
            return;
        }
        var links = new ArrayList<WirelessSlaveLink>();
        for (var group : SUBSCRIBERS.values()) {
            links.addAll(group.keySet());
        }
        for (var link : links) {
            link.updateStatus();
        }
    }

    public static void clear() {
        MASTERS.clear();
        SUBSCRIBERS.clear();
        REFRESH_REQUESTED.set(false);
    }
}
