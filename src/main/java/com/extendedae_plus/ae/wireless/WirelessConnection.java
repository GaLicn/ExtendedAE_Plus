package com.extendedae_plus.ae.wireless;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import com.extendedae_plus.content.wireless.WirelessTransceiverBlockEntity;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/** 维护单条无线虚拟连接，统一处理节点销毁后的失效引用。 */
public final class WirelessConnection {
    private static final Map<IGridConnection, WeakReference<WirelessConnection>> WIRELESS_CONNECTIONS =
            new WeakHashMap<>();

    @Nullable
    private IGridConnection connection;
    private boolean handingOff;

    boolean isConnected() {
        return isLive(connection);
    }

    boolean connects(IGridNode host, IGridNode target) {
        return connection != null && (connection.a() == host && connection.b() == target
                || connection.a() == target && connection.b() == host) && isLive(connection);
    }

    void connect(IGridNode host, IGridNode target) {
        if (handingOff || connects(host, target)) {
            return;
        }
        disconnect();
        if (host == target || !hasGrid(host) || !hasGrid(target)) {
            return;
        }
        for (var existing : host.getConnections()) {
            if (existing.getOtherSide(host) == target) {
                return;
            }
        }
        connection = GridHelper.createConnection(host, target);
        if (target.getOwner() instanceof WirelessTransceiverBlockEntity) {
            WIRELESS_CONNECTIONS.put(connection, new WeakReference<>(this));
        }
        wake(host);
        wake(target);
    }

    void disconnect() {
        var previous = connection;
        connection = null;
        if (previous != null) {
            WIRELESS_CONNECTIONS.remove(previous);
        }
        if (isLive(previous)) {
            previous.destroy();
            wake(previous.a());
            wake(previous.b());
        }
    }

    /** 实体连线建立前释放由本模组维护的同节点对虚拟连接。 */
    public static @Nullable WirelessConnection beginPhysicalHandoff(IGridNode a, IGridNode b) {
        if (WIRELESS_CONNECTIONS.isEmpty()) {
            return null;
        }
        IGridNode other;
        if (a.getOwner() instanceof WirelessTransceiverBlockEntity) {
            other = b;
        } else if (b.getOwner() instanceof WirelessTransceiverBlockEntity) {
            other = a;
        } else {
            return null;
        }
        var master = other == a ? b : a;
        for (var existing : other.getConnections()) {
            if (existing.getOtherSide(other) != master) {
                continue;
            }
            var reference = WIRELESS_CONNECTIONS.get(existing);
            var wireless = reference == null ? null : reference.get();
            if (wireless != null && wireless.connection == existing) {
                wireless.handingOff = true;
                wireless.disconnect();
                return wireless;
            }
        }
        return null;
    }

    public void endPhysicalHandoff() {
        handingOff = false;
    }

    private static void wake(IGridNode node) {
        node.getGrid().getTickManager().wakeDevice(node);
    }

    private static boolean isLive(@Nullable IGridConnection connection) {
        // AE2 销毁节点时会先摘除对端连接，连接对象仍保留两端引用。
        // 对已失效的连接再次调用 destroy 会在已销毁的节点上重新创建网格。
        return connection != null
                && connection.a().getConnections().contains(connection)
                && connection.b().getConnections().contains(connection)
                && hasGrid(connection.a()) && hasGrid(connection.b());
    }

    private static boolean hasGrid(IGridNode node) {
        try {
            return node.getGrid() != null;
        } catch (IllegalStateException destroyed) {
            return false;
        }
    }
}
