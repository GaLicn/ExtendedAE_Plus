package com.extendedae_plus.compat;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout.Connection;
import org.jetbrains.annotations.Nullable;

/** 通过 AE2 外部存储适配魔力、魔源、FE 和压缩空气的缓冲区。 */
public final class AppliedExternalBatchCompat {
    private AppliedExternalBatchCompat() {}

    public static @Nullable Connection connect(@Nullable PatternProviderTarget adapter) {
        return adapter == null ? null : new Connection(adapter, new ExternalSlots(adapter), false);
    }

    private record ExternalSlots(PatternProviderTarget adapter) implements SlotBatchLayout.Slots {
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
            return Math.clamp(adapter.insert(key, amount, Actionable.ofSimulate(simulate)), 0L, amount);
        }
    }
}
