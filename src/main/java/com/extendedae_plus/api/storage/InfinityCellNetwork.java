package com.extendedae_plus.api.storage;

import appeng.api.stacks.KeyCounter;
import com.extendedae_plus.util.storage.InfinityNetworkListing;
import org.jetbrains.annotations.Nullable;

public interface InfinityCellNetwork {
    boolean eap$hasInfinityCell();

    @Nullable InfinityNetworkListing eap$collectCellChanges(KeyCounter published);

    void eap$invalidateCellListing();
}
