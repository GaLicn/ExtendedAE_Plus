package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEItemKey;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.HashMap;
import java.util.Map;

/** 单台供应器的手动批量设置，使用包含编码内容的样板键，以保留换槽后的设置。 */
public final class PatternBatchLimits {
    private static final String TAG = "extendedae_plus:pattern_batch_limits";
    public static final PatternBatchLimits EMPTY = new PatternBatchLimits(Map.of());
    private final Map<AEItemKey, Integer> limits;

    private PatternBatchLimits(Map<AEItemKey, Integer> limits) {
        this.limits = limits;
    }

    public int get(AEItemKey definition) {
        return limits.getOrDefault(definition, 0);
    }

    public PatternBatchLimits with(AEItemKey definition, int limit) {
        int value = Math.max(0, limit);
        if (get(definition) == value) {
            return this;
        }
        if (value == 0 && limits.size() == 1) {
            return EMPTY;
        }
        var updated = new HashMap<>(limits);
        if (value == 0) {
            updated.remove(definition);
        } else {
            updated.put(definition, value);
        }
        return new PatternBatchLimits(updated);
    }

    public void write(CompoundTag tag, HolderLookup.Provider registries) {
        if (limits.isEmpty()) {
            tag.remove(TAG);
            return;
        }
        var entries = new ListTag();
        limits.forEach((definition, limit) -> {
            var entry = new CompoundTag();
            entry.put("pattern", definition.toTag(registries));
            entry.putInt("limit", limit);
            entries.add(entry);
        });
        tag.put(TAG, entries);
    }

    public static PatternBatchLimits read(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains(TAG, Tag.TAG_LIST)) {
            return EMPTY;
        }
        var entries = tag.getList(TAG, Tag.TAG_COMPOUND);
        Map<AEItemKey, Integer> decoded = new HashMap<>();
        for (int index = 0; index < entries.size(); index++) {
            var entry = entries.getCompound(index);
            int limit = entry.getInt("limit");
            if (limit > 0 && entry.contains("pattern", Tag.TAG_COMPOUND)) {
                var definition = AEItemKey.fromTag(registries, entry.getCompound("pattern"));
                if (definition != null) {
                    decoded.put(definition, limit);
                }
            }
        }
        return decoded.isEmpty() ? EMPTY : new PatternBatchLimits(decoded);
    }
}
