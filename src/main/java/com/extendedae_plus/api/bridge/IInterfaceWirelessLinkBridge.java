package com.extendedae_plus.api.bridge;

import com.extendedae_plus.util.wireless.ChannelCardConnectionController;
import org.jetbrains.annotations.Nullable;

/** 将无线频道卡逻辑暴露给宿主的生命周期回调。 */
public interface IInterfaceWirelessLinkBridge {
    @Nullable ChannelCardConnectionController eap$getChannelCardController();

    default boolean eap$isWirelessConnected() {
        var controller = eap$getChannelCardController();
        return controller != null && controller.isConnected();
    }

    default void eap$setClientWirelessState(boolean connected) {
        var controller = eap$getChannelCardController();
        if (controller != null) {
            controller.setClientConnected(connected);
        }
    }
}
