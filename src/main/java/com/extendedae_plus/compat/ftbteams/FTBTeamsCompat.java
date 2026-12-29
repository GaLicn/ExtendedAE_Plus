package com.extendedae_plus.compat.ftbteams;

import com.extendedae_plus.ae.wireless.WirelessMasterRegistry;
import dev.ftb.mods.ftbteams.api.event.TeamEvent;
import dev.ftb.mods.ftbteams.api.event.TeamManagerEvent;

/** 在队伍归属变化时安排无线频道重新匹配。 */
public final class FTBTeamsCompat {
    private FTBTeamsCompat() {
    }

    public static void registerWirelessListeners() {
        TeamManagerEvent.LOADED.register(event -> WirelessMasterRegistry.requestRefresh());
        TeamEvent.PLAYER_CHANGED.register(event -> WirelessMasterRegistry.requestRefresh());
        TeamEvent.PLAYER_LOGGED_IN.register(event -> WirelessMasterRegistry.requestRefresh());
    }
}
