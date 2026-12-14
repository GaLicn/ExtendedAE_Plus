package com.extendedae_plus.util.smartDoubling;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout.Connection;
import org.jetbrains.annotations.Nullable;

/** 通过 AE2 外部存储适配单种资源的缓冲区。 */
record ExternalBatchSlots(PatternProviderTarget adapter) implements SlotBatchLayout.Slots {
    static @Nullable Connection connect(@Nullable PatternProviderTarget adapter) {
        return adapter == null ? null : new Connection(adapter, new ExternalBatchSlots(adapter), false);
    }

    @Override
    public int size() {
        return 1;
    }

    @Override
    public void probeSlot(int slot, AEKey[] keys, long[] limits, long[] accepted) {
        for (int i = 0; i < keys.length; i++) {
            var key = keys[i];
            accepted[i] = SlotBatchLayout.probe(amount -> insert(slot, key, amount, true), limits[i]);
        }
    }

    @Override
    public long insert(int slot, AEKey key, long amount, boolean simulate) {
        long inserted = adapter.insert(key, amount, Actionable.ofSimulate(simulate));
        return Math.max(0, Math.min(amount, inserted));
    }
}
