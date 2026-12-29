package com.extendedae_plus.util.wireless;

import appeng.api.upgrades.IUpgradeInventory;
import com.extendedae_plus.ae.wireless.IWirelessEndpoint;
import com.extendedae_plus.ae.wireless.WirelessSlaveLink;
import com.extendedae_plus.api.bridge.InterfaceChannelCardOwner;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** 根据宿主和升级槽的生命周期维护频道订阅。 */
public final class ChannelCardConnectionController {
    private final Supplier<IUpgradeInventory> upgrades;
    private final Supplier<UUID> fallbackOwner;
    private final Supplier<IWirelessEndpoint> endpoint;
    private final Runnable stateChanged;
    private final BooleanSupplier clientSide;
    @Nullable
    private WirelessSlaveLink link;
    private boolean clientConnected;
    private boolean closed;

    public ChannelCardConnectionController(
            Supplier<IUpgradeInventory> upgrades,
            Supplier<UUID> fallbackOwner,
            Supplier<IWirelessEndpoint> endpoint,
            Runnable stateChanged,
            BooleanSupplier clientSide) {
        this.upgrades = upgrades;
        this.fallbackOwner = fallbackOwner;
        this.endpoint = endpoint;
        this.stateChanged = stateChanged;
        this.clientSide = clientSide;
    }

    public void onUpgradesChanged() {
        if (closed || clientSide.getAsBoolean()) {
            return;
        }
        var target = ChannelCardLinkHelper.findBoundChannel(upgrades.get(), fallbackOwner);
        if (target == null || target.channel() == 0) {
            if (link != null) {
                link.setTarget(0, null);
                link = null;
            }
            return;
        }
        if (link == null) {
            link = new WirelessSlaveLink(endpoint.get(), stateChanged);
        }
        link.setTarget(target.channel(), target.owner());
    }

    public void onLoaded() {
        closed = false;
        onUpgradesChanged();
    }

    public void onUnloaded() {
        closed = true;
        if (link != null) {
            link.onUnloadOrRemove();
            link = null;
        }
    }

    public boolean isConnected() {
        return clientSide.getAsBoolean() ? clientConnected : link != null && link.isConnected();
    }

    public void setClientConnected(boolean connected) {
        clientConnected = connected;
    }

    public static void register(BlockEntity owner, ChannelCardConnectionController controller) {
        if (owner instanceof InterfaceChannelCardOwner holder) {
            var controllers = holder.eap$getChannelCardControllers(true);
            synchronized (controllers) {
                controllers.add(controller);
            }
        }
    }

    public static void unregister(BlockEntity owner, ChannelCardConnectionController controller) {
        if (owner instanceof InterfaceChannelCardOwner holder) {
            var controllers = holder.eap$getChannelCardControllers(false);
            if (controllers == null) {
                return;
            }
            synchronized (controllers) {
                controllers.remove(controller);
            }
        }
    }
}
