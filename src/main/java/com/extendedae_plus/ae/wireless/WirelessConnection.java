package com.extendedae_plus.ae.wireless;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import org.jetbrains.annotations.Nullable;

/** 维护单条无线虚拟连接，统一处理节点销毁后的失效引用。 */
final class WirelessConnection {
    @Nullable
    private IGridConnection connection;

    boolean isConnected() {
        return isLive(connection);
    }

    void connect(IGridNode host, IGridNode target) {
        if (isLive(connection) && (connection.a() == host && connection.b() == target
                || connection.a() == target && connection.b() == host)) {
            return;
        }
        disconnect();
        if (host == target || !hasGrid(host) || !hasGrid(target)) {
            return;
        }
        for (var existing : host.getConnections()) {
            if (existing.getOtherSide(host) == target) {
                if (!existing.isInWorld() && isLive(existing)) {
                    connection = existing;
                }
                return;
            }
        }
        connection = GridHelper.createConnection(host, target);
        wake(host);
        wake(target);
    }

    void disconnect() {
        var previous = connection;
        connection = null;
        if (isLive(previous)) {
            previous.destroy();
            wake(previous.a());
            wake(previous.b());
        }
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
