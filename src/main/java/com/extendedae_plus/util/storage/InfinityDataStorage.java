package com.extendedae_plus.util.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.core.AELog;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.ObjLongConsumer;

/** Runtime and persistent data for one infinity storage cell. */
public class InfinityDataStorage {
    public static final InfinityDataStorage EMPTY = new InfinityDataStorage();

    private static final BigInteger BI_LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final int LONG_MAX_BIT_LENGTH = Long.SIZE - 1;
    private static final int LISTING_HISTORY_CAPACITY = 2048;

    /** Quantities that fit in a positive long. */
    private final Object2LongMap<AEKey> longAmounts;
    /** Quantities that exceed the positive long range. */
    private final Object2ObjectMap<AEKey, BigInteger> bigAmounts;

    // The total is split in the same way as the per-key quantities. This avoids a
    // BigInteger allocation for every ordinary insert/extract operation.
    private long longItemCount;
    private BigInteger bigItemCount;
    private BigInteger cachedItemCount;
    private boolean listingObserved;
    private long listingVersion;
    private Object2LongLinkedOpenHashMap<AEKey> listingChanges;
    private long discardedThrough;
    private Runnable changeListener;
    private int fuzzyKeyCount;
    private List<UnresolvedStack> unresolved = List.of();

    public InfinityDataStorage() {
        this(new Object2LongOpenHashMap<>(), new Object2ObjectOpenHashMap<>(), BigInteger.ZERO);
    }

    private InfinityDataStorage(Object2LongMap<AEKey> longAmounts,
                                Object2ObjectMap<AEKey, BigInteger> bigAmounts,
                                BigInteger itemCount) {
        this.longAmounts = longAmounts;
        this.bigAmounts = bigAmounts;
        this.setItemCount(itemCount);
        for (var entry : Object2LongMaps.fastIterable(longAmounts)) {
            if (entry.getLongValue() > 0 && entry.getKey().getFuzzySearchMaxValue() > 0) this.fuzzyKeyCount++;
        }
        for (var entry : Object2ObjectMaps.fastIterable(bigAmounts)) {
            if (entry.getValue() != null && entry.getValue().signum() > 0
                    && entry.getKey().getFuzzySearchMaxValue() > 0) this.fuzzyKeyCount++;
        }
    }

    /** Builds storage from an already populated long map without per-entry BigIntegers. */
    public static InfinityDataStorage fromLongAmounts(Object2LongMap<AEKey> longAmounts) {
        if (longAmounts == null) {
            throw new IllegalArgumentException("longAmounts must not be null");
        }
        Object2LongMap<AEKey> copiedAmounts = new Object2LongOpenHashMap<>(longAmounts);
        Object2ObjectMap<AEKey, BigInteger> emptyBigAmounts = new Object2ObjectOpenHashMap<>();
        return new InfinityDataStorage(copiedAmounts, emptyBigAmounts,
                calculateItemCount(copiedAmounts, emptyBigAmounts));
    }

    /** Returns the exact total, calculating the mixed representation lazily. */
    public BigInteger getItemCount() {
        BigInteger cached = this.cachedItemCount;
        if (cached != null) {
            return cached;
        }

        BigInteger itemCount;
        if (this.bigItemCount == null) {
            itemCount = BigInteger.valueOf(this.longItemCount);
        } else if (this.longItemCount == 0) {
            itemCount = this.bigItemCount;
        } else {
            itemCount = this.bigItemCount.add(BigInteger.valueOf(this.longItemCount));
            if (itemCount.bitLength() <= LONG_MAX_BIT_LENGTH) {
                this.setItemCount(itemCount);
            }
        }

        this.cachedItemCount = itemCount;
        return itemCount;
    }

    public boolean hasItems() {
        return !this.longAmounts.isEmpty() || !this.bigAmounts.isEmpty() || !this.unresolved.isEmpty();
    }

    public int size() {
        return this.longAmounts.size() + this.bigAmounts.size();
    }

    public void addAvailableStacks(KeyCounter out) {
        addAvailableStacks(out, Set.of());
    }

    void addAvailableStacks(KeyCounter out, Set<AEKey> excludedKeys) {
        // 即使计数器为空，盘内不同模糊键也可能共用索引项。仅在总量可由 long 表示时直接累加。
        boolean canAddDirectly = this.bigItemCount == null && out.isEmpty();
        for (var entry : Object2LongMaps.fastIterable(this.longAmounts)) {
            AEKey key = entry.getKey();
            long amount = entry.getLongValue();
            if (amount <= 0 || excludedKeys.contains(key)) {
                continue;
            }
            if (canAddDirectly) {
                out.add(key, amount);
                continue;
            }
            long existing = out.get(key);
            if (existing < Long.MAX_VALUE) {
                out.set(key, existing > Long.MAX_VALUE - amount ? Long.MAX_VALUE : existing + amount);
            }
        }
        for (var entry : Object2ObjectMaps.fastIterable(this.bigAmounts)) {
            AEKey key = entry.getKey();
            BigInteger value = entry.getValue();
            if (value == null || value.signum() <= 0 || excludedKeys.contains(key)) {
                continue;
            }
            long existing = out.get(key);
            if (existing < 0) {
                BigInteger sum = value.add(BigInteger.valueOf(existing));
                out.set(key, sum.compareTo(BI_LONG_MAX) > 0 ? Long.MAX_VALUE : sum.longValue());
            } else if (existing < Long.MAX_VALUE) {
                out.set(key, Long.MAX_VALUE);
            }
        }
    }

    public long getListingVersion() {
        this.listingObserved = true;
        return this.listingVersion;
    }

    public boolean hasFuzzyKeys() {
        return this.fuzzyKeyCount != 0;
    }

    public boolean hasListingKeyCollisions() {
        return this.fuzzyKeyCount != 0
                && InfinityNetworkListing.hasPotentialCollisions(this.longAmounts.keySet(), this.bigAmounts.keySet());
    }

    public long getListedAmount(AEKey key) {
        long amount = this.longAmounts.getLong(key);
        return amount == 0 && this.bigAmounts.containsKey(key) ? Long.MAX_VALUE : amount;
    }

    long combineListedAmount(AEKey key, long existing, long listed) {
        if (existing < 0 && listed == Long.MAX_VALUE) {
            var exact = this.bigAmounts.get(key);
            if (exact != null) {
                return exact.add(BigInteger.valueOf(existing)).min(BI_LONG_MAX).longValue();
            }
        }
        return existing > Long.MAX_VALUE - listed ? Long.MAX_VALUE : existing + listed;
    }

    public boolean visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor) {
        if (since < this.discardedThrough || current < since || current != this.listingVersion) {
            return false;
        }
        if (since == current) {
            return true;
        }
        var changes = this.listingChanges;
        if (changes == null) {
            return false;
        }
        var iterator = changes.keySet().iterator(changes.lastKey());
        while (iterator.hasPrevious()) {
            AEKey key = iterator.previous();
            if (changes.getLong(key) <= since) {
                break;
            }
            visitor.accept(key, this.getListedAmount(key));
        }
        return true;
    }

    void onChange(Runnable listener) {
        if (listener != null && this.changeListener != null) {
            throw new IllegalStateException("Devourer storage is already attached to a cell");
        }
        this.changeListener = listener;
    }

    private void recordListingChange(AEKey key) {
        if (this.changeListener != null) {
            this.changeListener.run();
        }
        if (!this.listingObserved || this.listingVersion < 0) {
            return;
        }
        if (this.listingVersion == Long.MAX_VALUE) {
            this.listingVersion = Long.MIN_VALUE;
            this.listingChanges = null;
            return;
        }
        if (this.listingChanges == null) {
            this.listingChanges = new Object2LongLinkedOpenHashMap<>();
        }
        this.listingChanges.putAndMoveToLast(key, ++this.listingVersion);
        if (this.listingChanges.size() > LISTING_HISTORY_CAPACITY) {
            this.discardedThrough = this.listingChanges.removeFirstLong();
        }
    }

    /** Inserts a positive amount using the long fast path whenever possible. */
    public void insert(AEKey key, long amount) {
        if (amount <= 0) {
            return;
        }

        long currentAmount = this.longAmounts.getLong(key);
        if (currentAmount > 0) {
            if (amount <= Long.MAX_VALUE - currentAmount) {
                this.longAmounts.put(key, currentAmount + amount);
            } else {
                this.longAmounts.removeLong(key);
                this.bigAmounts.put(key,
                        BigInteger.valueOf(currentAmount).add(BigInteger.valueOf(amount)));
            }
        } else {
            BigInteger currentBigAmount = this.bigAmounts.get(key);
            if (currentBigAmount == null) {
                this.longAmounts.put(key, amount);
                if (key.getFuzzySearchMaxValue() > 0) this.fuzzyKeyCount++;
            } else {
                this.bigAmounts.put(key, currentBigAmount.add(BigInteger.valueOf(amount)));
            }
        }

        this.addToItemCount(amount);
        this.recordListingChange(key);
    }

    public void insert(AEKey key, BigInteger amount) {
        if (amount.signum() <= 0) {
            return;
        }
        if (amount.bitLength() <= LONG_MAX_BIT_LENGTH) {
            this.insert(key, amount.longValueExact());
            return;
        }

        long currentAmount = this.longAmounts.getLong(key);
        BigInteger currentBigAmount = this.bigAmounts.get(key);
        BigInteger previousAmount = currentBigAmount == null ? BigInteger.valueOf(currentAmount) : currentBigAmount;
        BigInteger newAmount = previousAmount.add(amount);
        BigInteger newItemCount = this.getItemCount().add(amount);
        boolean newFuzzyKey = currentBigAmount == null && currentAmount == 0 && key.getFuzzySearchMaxValue() > 0;

        this.longAmounts.removeLong(key);
        this.bigAmounts.put(key, newAmount);
        if (newFuzzyKey) {
            this.fuzzyKeyCount++;
        }
        this.setItemCount(newItemCount);
        this.recordListingChange(key);
    }

    /** Returns the amount available for a simulated extraction without mutation. */
    public long getExtractableAmount(AEKey key, long amount) {
        if (amount <= 0) {
            return 0;
        }

        long currentAmount = this.longAmounts.getLong(key);
        if (currentAmount > 0) {
            return Math.min(currentAmount, amount);
        }

        // Every entry in bigAmounts is above Long.MAX_VALUE by invariant.
        BigInteger currentBigAmount = this.bigAmounts.get(key);
        return currentBigAmount != null && currentBigAmount.signum() > 0 ? amount : 0;
    }

    /** Extracts an amount; only the modulating path mutates maps and totals. */
    public long extract(AEKey key, long amount, boolean modulate) {
        if (!modulate) {
            return this.getExtractableAmount(key, amount);
        }
        if (amount <= 0) {
            return 0;
        }

        long currentAmount = this.longAmounts.getLong(key);
        if (currentAmount > 0) {
            long extractedAmount = Math.min(currentAmount, amount);
            if (extractedAmount == currentAmount) {
                this.longAmounts.removeLong(key);
                if (key.getFuzzySearchMaxValue() > 0) this.fuzzyKeyCount--;
            } else {
                this.longAmounts.put(key, currentAmount - extractedAmount);
            }
            this.subtractFromItemCount(extractedAmount);
            this.recordListingChange(key);
            return extractedAmount;
        }

        BigInteger currentBigAmount = this.bigAmounts.get(key);
        if (currentBigAmount == null || currentBigAmount.signum() <= 0) {
            return 0;
        }

        BigInteger removedAmount = amount == Long.MAX_VALUE
                ? BI_LONG_MAX
                : BigInteger.valueOf(amount);
        BigInteger remainingAmount = currentBigAmount.subtract(removedAmount);
        if (remainingAmount.signum() <= 0) {
            this.bigAmounts.remove(key);
            if (key.getFuzzySearchMaxValue() > 0) this.fuzzyKeyCount--;
        } else if (remainingAmount.bitLength() <= LONG_MAX_BIT_LENGTH) {
            this.bigAmounts.remove(key);
            this.longAmounts.put(key, remainingAmount.longValue());
        } else {
            this.bigAmounts.put(key, remainingAmount);
        }
        this.subtractFromItemCount(amount);
        this.recordListingChange(key);
        return amount;
    }

    /** Serializes using the legacy list layout shared by all 1.20 saves. */
    public CompoundTag serializeNBT() {
        CompoundTag nbt = new CompoundTag();
        ListTag keys = new ListTag();
        ListTag amountsTag = new ListTag();

        for (var entry : Object2LongMaps.fastIterable(this.longAmounts)) {
            long amount = entry.getLongValue();
            if (amount <= 0) {
                continue;
            }

            keys.add(entry.getKey().toTagGeneric());
            CompoundTag amountTag = new CompoundTag();
            amountTag.putByteArray("value", encodePositiveLong(amount));
            amountsTag.add(amountTag);
        }

        for (var entry : Object2ObjectMaps.fastIterable(this.bigAmounts)) {
            BigInteger amount = entry.getValue();
            if (amount == null || amount.signum() <= 0) {
                continue;
            }

            keys.add(entry.getKey().toTagGeneric());
            CompoundTag amountTag = new CompoundTag();
            amountTag.putByteArray("value", amount.toByteArray());
            amountsTag.add(amountTag);
        }

        for (var entry : this.unresolved) {
            keys.add(entry.key().copy());
            amountsTag.add(entry.amount().copy());
        }
        nbt.put(InfinityConstants.INFINITY_CELL_KEYS, keys);
        nbt.put(InfinityConstants.INFINITY_CELL_AMOUNTS, amountsTag);
        nbt.putByteArray(InfinityConstants.INFINITY_CELL_ITEM_COUNT, this.getItemCount().toByteArray());
        return nbt;
    }

    /** Loads both old BigInteger-only entries and the optimized representation. */
    public static InfinityDataStorage loadFromNBT(CompoundTag nbt) {
        ListTag keys = requireList(nbt, InfinityConstants.INFINITY_CELL_KEYS);
        ListTag amounts = requireList(nbt, InfinityConstants.INFINITY_CELL_AMOUNTS);
        if (keys.size() != amounts.size()) {
            throw new IllegalArgumentException("Mismatched Devourer keys and amounts");
        }

        Object2LongMap<AEKey> storedLongAmounts = new Object2LongOpenHashMap<>(Math.max(2, keys.size()));
        Object2ObjectMap<AEKey, BigInteger> storedBigAmounts = new Object2ObjectOpenHashMap<>();
        List<UnresolvedStack> unresolved = null;
        for (int index = 0; index < keys.size(); index++) {
            CompoundTag rawKey = keys.getCompound(index);
            CompoundTag rawAmount = amounts.getCompound(index);
            byte[] bytes = rawAmount.getByteArray("value");
            BigInteger amount = bytes.length == 0 ? BigInteger.ZERO : new BigInteger(bytes);
            AEKey key = null;
            if (amount.signum() > 0) {
                try {
                    key = AEKey.fromTagGeneric(rawKey.copy());
                } catch (RuntimeException failure) {
                    AELog.warn(failure, "Failed to decode a Devourer resource key");
                }
            }
            if (key == null) {
                if (unresolved == null) {
                    unresolved = new ArrayList<>();
                }
                unresolved.add(new UnresolvedStack(rawKey.copy(), rawAmount.copy()));
                continue;
            }

            long earlier = storedLongAmounts.removeLong(key);
            if (earlier > 0) {
                amount = amount.add(BigInteger.valueOf(earlier));
            } else {
                BigInteger large = storedBigAmounts.remove(key);
                if (large != null) {
                    amount = amount.add(large);
                }
            }
            if (amount.bitLength() <= LONG_MAX_BIT_LENGTH) {
                storedLongAmounts.put(key, amount.longValue());
            } else {
                storedBigAmounts.put(key, amount);
            }
        }

        var storage = new InfinityDataStorage(storedLongAmounts, storedBigAmounts,
                calculateItemCount(storedLongAmounts, storedBigAmounts));
        if (unresolved != null) {
            storage.unresolved = unresolved;
            AELog.warn("Preserving %d unavailable Devourer entries", unresolved.size());
        }
        return storage;
    }

    static ListTag requireList(CompoundTag parent, String name) {
        if (!(parent.get(name) instanceof ListTag list) || !list.isEmpty() && !(list.get(0) instanceof CompoundTag)) {
            throw new IllegalArgumentException("Invalid Devourer list: " + name);
        }
        return list;
    }

    private record UnresolvedStack(CompoundTag key, CompoundTag amount) {
    }

    private static BigInteger calculateItemCount(Object2LongMap<AEKey> longAmounts,
                                                  Object2ObjectMap<AEKey, BigInteger> bigAmounts) {
        long longItemCount = 0;
        BigInteger bigItemCount = null;

        for (var entry : Object2LongMaps.fastIterable(longAmounts)) {
            long amount = entry.getLongValue();
            if (amount <= 0) {
                continue;
            }

            if (bigItemCount == null && amount <= Long.MAX_VALUE - longItemCount) {
                longItemCount += amount;
            } else {
                if (bigItemCount == null) {
                    bigItemCount = BigInteger.valueOf(longItemCount);
                }
                bigItemCount = bigItemCount.add(BigInteger.valueOf(amount));
                longItemCount = 0;
            }
        }

        for (var entry : Object2ObjectMaps.fastIterable(bigAmounts)) {
            BigInteger amount = entry.getValue();
            if (amount == null || amount.signum() <= 0) {
                continue;
            }

            if (bigItemCount == null) {
                bigItemCount = BigInteger.valueOf(longItemCount);
                longItemCount = 0;
            }
            bigItemCount = bigItemCount.add(amount);
        }

        return bigItemCount == null ? BigInteger.valueOf(longItemCount) : bigItemCount;
    }

    /** Encodes a positive long exactly like BigInteger.toByteArray(). */
    private static byte[] encodePositiveLong(long value) {
        int byteCount = (64 - Long.numberOfLeadingZeros(value) + 7) >>> 3;
        if (byteCount == 0) {
            byteCount = 1;
        }
        if ((value & (1L << (byteCount * 8 - 1))) != 0) {
            byteCount++;
        }

        byte[] encoded = new byte[byteCount];
        for (int index = byteCount - 1; index >= 0; index--) {
            encoded[index] = (byte) value;
            value >>>= 8;
        }
        return encoded;
    }

    private void setItemCount(BigInteger itemCount) {
        this.cachedItemCount = null;
        if (itemCount == null || itemCount.signum() <= 0) {
            this.longItemCount = 0;
            this.bigItemCount = null;
        } else if (itemCount.bitLength() <= LONG_MAX_BIT_LENGTH) {
            this.longItemCount = itemCount.longValue();
            this.bigItemCount = null;
        } else {
            this.longItemCount = 0;
            this.bigItemCount = itemCount;
        }
    }

    private void addToItemCount(long amount) {
        this.cachedItemCount = null;
        if (this.bigItemCount != null) {
            if (this.longItemCount <= Long.MAX_VALUE - amount) {
                this.longItemCount += amount;
            } else {
                this.bigItemCount = this.bigItemCount
                        .add(BigInteger.valueOf(this.longItemCount))
                        .add(BigInteger.valueOf(amount));
                this.longItemCount = 0;
            }
        } else if (amount <= Long.MAX_VALUE - this.longItemCount) {
            this.longItemCount += amount;
        } else {
            this.bigItemCount = BigInteger.valueOf(this.longItemCount).add(BigInteger.valueOf(amount));
            this.longItemCount = 0;
        }
    }

    private void subtractFromItemCount(long amount) {
        this.cachedItemCount = null;
        if (this.bigItemCount != null) {
            if (this.longItemCount >= Long.MIN_VALUE + amount) {
                this.longItemCount -= amount;
            } else {
                this.setItemCount(this.bigItemCount
                        .add(BigInteger.valueOf(this.longItemCount))
                        .subtract(BigInteger.valueOf(amount)));
            }
        } else {
            this.longItemCount -= amount;
        }
    }
}
