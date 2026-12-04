package com.extendedae_plus.client.jei;

import appeng.api.stacks.AEKey;
import com.extendedae_plus.network.jei.SyncNetworkInventoryS2CPacket;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class NetworkItemCache {
    public static final NetworkItemCache INSTANCE = new NetworkItemCache();

    private final Long2ObjectOpenHashMap<CacheEntry> bySerial = new Long2ObjectOpenHashMap<>();
    private final Map<AEKey, Long> keyToSerial = new HashMap<>();
    /** 同一主键的缓存条目索引，仅用于组件差异下的可合成状态查询。 */
    private final Map<Object, Map<AEKey, CacheEntry>> byPrimaryKey = new HashMap<>();
    private boolean connected;

    private NetworkItemCache() {
    }

    public void handleUpdate(boolean fullUpdate, List<SyncNetworkInventoryS2CPacket.Entry> entries) {
        if (fullUpdate) {
            clear();
        }
        for (var entry : entries) {
            if (entry.amount() == 0 && !entry.craftable()) {
                CacheEntry removed = bySerial.remove(entry.serial());
                if (removed != null) {
                    keyToSerial.remove(removed.key);
                    removeByPrimaryKey(removed);
                }
            } else if (entry.key() != null) {
                CacheEntry updated = new CacheEntry(entry.key(), entry.amount(), entry.craftable());
                CacheEntry previous = bySerial.put(entry.serial(), updated);
                if (previous != null) {
                    keyToSerial.remove(previous.key);
                    removeByPrimaryKey(previous);
                }
                keyToSerial.put(entry.key(), entry.serial());
                byPrimaryKey.computeIfAbsent(entry.key().getPrimaryKey(), k -> new HashMap<>())
                        .put(entry.key(), updated);
            } else {
                CacheEntry existing = bySerial.get(entry.serial());
                if (existing != null) {
                    existing.amount = entry.amount();
                    existing.craftable = entry.craftable();
                }
            }
        }
        connected = true;
    }

    public long getAmount(AEKey key) {
        Long serial = keyToSerial.get(key);
        CacheEntry entry = serial == null ? null : bySerial.get(serial.longValue());
        return entry == null ? 0 : entry.amount;
    }

    public boolean isCraftable(AEKey key) {
        Long serial = keyToSerial.get(key);
        CacheEntry entry = serial == null ? null : bySerial.get(serial.longValue());
        if (entry != null && entry.craftable) {
            return true;
        }

        Map<AEKey, CacheEntry> variants = byPrimaryKey.get(key.getPrimaryKey());
        if (variants == null) {
            return false;
        }
        for (CacheEntry variant : variants.values()) {
            if (variant.craftable) {
                return true;
            }
        }
        return false;
    }

    public boolean isConnected() {
        return connected;
    }

    public void clear() {
        bySerial.clear();
        keyToSerial.clear();
        byPrimaryKey.clear();
        connected = false;
    }

    private void removeByPrimaryKey(CacheEntry entry) {
        Object primaryKey = entry.key.getPrimaryKey();
        Map<AEKey, CacheEntry> variants = byPrimaryKey.get(primaryKey);
        if (variants == null) {
            return;
        }
        variants.remove(entry.key);
        if (variants.isEmpty()) {
            byPrimaryKey.remove(primaryKey);
        }
    }

    private static final class CacheEntry {
        private final AEKey key;
        private long amount;
        private boolean craftable;

        private CacheEntry(AEKey key, long amount, boolean craftable) {
            this.key = key;
            this.amount = amount;
            this.craftable = craftable;
        }
    }
}
