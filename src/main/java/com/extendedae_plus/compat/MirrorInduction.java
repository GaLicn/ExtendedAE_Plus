package com.extendedae_plus.compat;

import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionSource;
import com.extendedae_plus.api.bridge.MirrorPatternProviderMasterBridge;
import com.extendedae_plus.content.ae2.MirrorPatternProviderBlockEntity;
import com.glodblock.github.appflux.common.AFSingletons;
import com.glodblock.github.appflux.common.me.energy.EnergyTicker;
import com.glodblock.github.appflux.common.me.service.IEnergyDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/** Only loaded with Applied Flux. The card stays on the master; FE comes from the mirror's grid. */
public final class MirrorInduction implements Consumer<MirrorPatternProviderMasterBridge> {
    private final EnergyTicker ticker;
    private boolean enabled;

    public MirrorInduction(MirrorPatternProviderBlockEntity mirror, IManagedGridNode node, IActionSource source) {
        ticker = new EnergyTicker(mirror::getBlockEntity, mirror, () -> enabled, node, source) {
            @Override
            public boolean isActive() {
                // A removed card or unloaded master must stop output between scheduled syncs.
                return super.isActive() && hasCard(mirror.getMirrorMaster());
            }
        };
        // Replace the local-slot ticker before node creation. Only one distributor is registered.
        node.addService(IEnergyDistributor.class, ticker);
    }

    private static boolean hasCard(@Nullable MirrorPatternProviderMasterBridge master) {
        return master != null && master.eap$hasMirrorUpgrade(AFSingletons.INDUCTION_CARD);
    }

    @Override
    public void accept(@Nullable MirrorPatternProviderMasterBridge master) {
        boolean next = hasCard(master);
        if (enabled != next) {
            enabled = next;
            ticker.updateSleep();
        }
    }
}
