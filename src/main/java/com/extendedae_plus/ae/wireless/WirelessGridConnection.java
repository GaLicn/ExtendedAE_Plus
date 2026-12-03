package com.extendedae_plus.ae.wireless;

import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;

final class WirelessGridConnection {
    private WirelessGridConnection() {
    }

    static boolean isAttached(IGridConnection connection) {
        // AE2 拆除节点时会从两端移除连接，链路仍可能持有旧引用。
        return connection.a().getConnections().contains(connection)
                && connection.b().getConnections().contains(connection);
    }

    static void disconnect(IGridConnection connection) {
        if (!isAttached(connection)) {
            return;
        }
        connection.destroy();
        wake(connection.a());
        wake(connection.b());
    }

    private static void wake(IGridNode node) {
        node.getGrid().getTickManager().wakeDevice(node);
    }
}
