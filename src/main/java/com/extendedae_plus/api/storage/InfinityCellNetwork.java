package com.extendedae_plus.api.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.extendedae_plus.util.storage.InfinityNetworkListing;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import org.jetbrains.annotations.Nullable;

public interface InfinityCellNetwork {
    boolean eap$hasInfinityCell();

    @Nullable InfinityNetworkListing eap$collectCellChanges(KeyCounter published, Object2LongMap<AEKey> previous);

    void eap$invalidateCellListing();

    boolean eap$isCollectingCellListing();
}
