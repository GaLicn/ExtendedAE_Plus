package com.extendedae_plus.util.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.cells.BasicCellInventory;
import appeng.me.storage.DriveWatcher;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import com.extendedae_plus.api.storage.InfinityCellView;
import com.extendedae_plus.api.storage.FuzzyVariantIndex;
import com.extendedae_plus.mixin.ae2.accessor.BasicCellInventoryAccessor;
import com.extendedae_plus.mixin.ae2.accessor.KeyCounterAccessor;
import com.extendedae_plus.mixin.ae2.accessor.MEInventoryHandlerAccessor;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.ObjLongConsumer;

/** 维护一次实际挂载顺序对应的网络库存。每次挂载均独立计量，包括指向同一后端的多个挂载。 */
public final class InfinityNetworkListing {
    private static final int REBUILD_INTERVAL = 200;
    private final List<Mount> mounts;
    private final int orderedPrefixSize;
    private final Snapshot prefix = new Snapshot();
    private final KeyCounter scratch = new KeyCounter();
    private final Changes changes;
    private final Set<AEKey> listedZeros = new ObjectOpenHashSet<>();
    private boolean firstPublication = true;
    private boolean fullListing;
    private int refreshes;

    private InfinityNetworkListing(List<Mount> mounts, int orderedPrefixSize) {
        this.mounts = mounts;
        this.orderedPrefixSize = orderedPrefixSize;
        this.changes = new Changes(mounts.size());
    }

    public static boolean containsCell(Collection<List<MEStorage>> priorities) {
        for (var group : priorities) {
            for (var storage : group) {
                if (Mount.exactCell(Mount.delegate(storage)) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    public static InfinityNetworkListing create(Collection<List<MEStorage>> priorities) {
        var mounts = new ArrayList<Mount>();
        int orderedPrefixSize = 0;
        for (var group : priorities) {
            for (var storage : group) {
                var delegate = Mount.delegate(storage);
                var cell = Mount.exactCell(delegate);
                if (cell == null && usesEmptyListing(storage)) {
                    continue;
                }
                var basic = delegate.getClass() == BasicCellInventory.class ? (BasicCellInventory) delegate : null;
                mounts.add(new Mount(storage, cell, basic));
                if (cell == null && delegate.getClass() != BasicCellInventory.class) {
                    orderedPrefixSize = mounts.size();
                }
            }
        }
        return new InfinityNetworkListing(mounts, orderedPrefixSize);
    }

    private static boolean usesEmptyListing(MEStorage storage) {
        // 包括 AE2 合成服务在内的挂载可继承 MEStorage 的空列表实现。仅在挂载变更时判断。
        try {
            return storage.getClass().getMethod("getAvailableStacks", KeyCounter.class).getDeclaringClass()
                    == MEStorage.class;
        } catch (NoSuchMethodException | SecurityException | LinkageError ignored) {
            return false;
        }
    }

    public void collect(KeyCounter published, Object2LongMap<AEKey> previous) {
        fullListing = orderedPrefixSize != 0 && firstPublication
                && (containsFuzzy(previous.keySet()) || containsFuzzyIndex(published));
        // 任意第三方挂载均可读取前序挂载的累计量。其回调必须接收按原顺序构建的完整前缀。
        if (orderedPrefixSize != 0 || fullListing) {
            published.clear();
        }
        for (int i = 0; i < orderedPrefixSize; i++) {
            var mount = mounts.get(i);
            if (fullListing || mount.cell == null || mount.requiresFullListing(true)) {
                mount.storage.getAvailableStacks(published);
                fullListing |= mount.cell != null || containsFuzzy(published) || containsFuzzyIndex(published);
            } else {
                mount.refresh(scratch, null);
                if (mount.fuzzy || mount.ambiguous) {
                    fullListing = true;
                    mount.storage.getAvailableStacks(published);
                } else {
                    mount.appendTo(published);
                }
            }
        }
        if (!fullListing && orderedPrefixSize != 0) {
            prefix.replaceWith(published, changes);
        }
        for (int i = orderedPrefixSize; i < mounts.size(); i++) {
            var mount = mounts.get(i);
            if (fullListing) {
                mount.storage.getAvailableStacks(published);
                continue;
            }
            boolean direct = mount.requiresFullListing(orderedPrefixSize != 0);
            if (!direct) {
                mount.refresh(scratch, changes);
            }
            if (orderedPrefixSize == 0 && (direct || mount.ambiguous)) {
                collectFull(published);
                return;
            }
            if (direct || orderedPrefixSize != 0 && mount.fuzzy || mount.ambiguous) {
                fullListing = true;
                if (orderedPrefixSize == 0) {
                    published.clear();
                }
                for (int prior = orderedPrefixSize; prior < i; prior++) {
                    mounts.get(prior).appendTo(published);
                }
                if (!direct && mount.cell == null) {
                    mount.appendTo(published);
                } else {
                    mount.storage.getAvailableStacks(published);
                }
            }
        }
        if (orderedPrefixSize == 0 && hasAliasingChanges(published)) {
            collectFull(published);
        }
    }

    private void collectFull(KeyCounter published) {
        fullListing = true;
        published.clear();
        for (var mount : mounts) {
            mount.storage.getAvailableStacks(published);
        }
    }

    private boolean hasAliasingChanges(KeyCounter published) {
        var indexes = ((KeyCounterAccessor) (Object) published).eap$getVariantIndexes();
        var candidates = new ReferenceOpenHashSet<Object>();
        for (var key : changes.deltas.keySet()) {
            var primary = key.getPrimaryKey();
            if (key.getFuzzySearchMaxValue() > 0 || indexes.get(primary) instanceof FuzzyVariantIndex) {
                candidates.add(primary);
            }
        }
        if (candidates.isEmpty()) return false;
        var modes = new Reference2ObjectOpenHashMap<Object, Integer>();
        var changedPrimaries = new Reference2ObjectOpenHashMap<Object, AEKey>();
        var seen = new HashMap<KeySignature, AEKey>();
        for (var key : changes.deltas.keySet()) {
            var primary = key.getPrimaryKey();
            if (!candidates.contains(primary)) continue;
            var index = indexes.get(primary);
            boolean fuzzy = key.getFuzzySearchMaxValue() > 0;
            if (index != null && !firstPublication) {
                var prior = changedPrimaries.putIfAbsent(primary, key);
                if (prior != null && !prior.equals(key)) return true;
            }
            if (index == null) {
                int mode = modes.getOrDefault(primary, 0) | (fuzzy ? 1 : 2);
                if (mode == 3) return true;
                modes.put(primary, mode);
            }
            if (index instanceof FuzzyVariantIndex && index instanceof Iterable<?> entries) {
                for (var value : entries) {
                    var other = (AEKey) ((Object2LongMap.Entry<?>) value).getKey();
                    if (aliases(key, other)) return true;
                }
            }
            var signature = new KeySignature(primary, key.getFuzzySearchValue(), key.hashCode());
            var other = seen.putIfAbsent(signature, key);
            if (other != null && !other.equals(key)
                    && (fuzzy || other.getFuzzySearchMaxValue() > 0 || index instanceof FuzzyVariantIndex)) {
                return true;
            }
        }
        return false;
    }

    private static boolean aliases(AEKey first, AEKey second) {
        return !first.equals(second) && first.hashCode() == second.hashCode()
                && first.getFuzzySearchValue() == second.getFuzzySearchValue();
    }

    @SafeVarargs
    static boolean hasPotentialCollisions(Iterable<AEKey>... groups) {
        var fuzzyPrimaries = new ReferenceOpenHashSet<Object>();
        for (var group : groups) {
            for (var key : group) {
                if (key.getFuzzySearchMaxValue() > 0) fuzzyPrimaries.add(key.getPrimaryKey());
            }
        }
        if (fuzzyPrimaries.isEmpty()) return false;
        var seen = new HashMap<KeySignature, AEKey>();
        for (var group : groups) {
            for (var key : group) {
                var primary = key.getPrimaryKey();
                if (!fuzzyPrimaries.contains(primary)) continue;
                var signature = new KeySignature(primary, key.getFuzzySearchValue(), key.hashCode());
                var prior = seen.putIfAbsent(signature, key);
                if (prior != null && !prior.equals(key)) return true;
            }
        }
        return false;
    }

    private record KeySignature(Object primary, int fuzzy, int hash) {
        @Override public boolean equals(Object other) {
            return other instanceof KeySignature signature && primary == signature.primary
                    && fuzzy == signature.fuzzy && hash == signature.hash;
        }

        @Override public int hashCode() {
            return 31 * (31 * System.identityHashCode(primary) + fuzzy) + hash;
        }
    }

    private static boolean containsFuzzy(Iterable<AEKey> keys) {
        for (var key : keys) {
            if (key.getFuzzySearchMaxValue() > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsFuzzy(KeyCounter counter) {
        for (var entry : counter) {
            if (entry.getKey().getFuzzySearchMaxValue() > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsFuzzyIndex(KeyCounter counter) {
        for (var index : ((KeyCounterAccessor) (Object) counter).eap$getVariantIndexes().values()) {
            if (index instanceof FuzzyVariantIndex) return true;
        }
        return false;
    }

    public boolean usesFullListing() {
        return fullListing;
    }

    public void publish(KeyCounter published, Object2LongMap<AEKey> previous, boolean republish,
                        ObjLongConsumer<AEKey> notify, BooleanSupplier superseded) {
        if (fullListing) {
            publishFull(published, previous, notify, superseded);
            return;
        }
        // 定期重建公开计数器，修复外部调用方对缓存内容的直接修改。
        boolean rebuild = firstPublication || republish || orderedPrefixSize != 0 || ++refreshes >= REBUILD_INTERVAL;
        if (rebuild) {
            refreshes = 0;
            previous.keySet().forEach(changes::touch);
            prefix.amounts.keySet().forEach(changes::touch);
            for (int i = orderedPrefixSize; i < mounts.size(); i++) {
                mounts.get(i).snapshot.amounts.keySet().forEach(changes::touch);
            }
            published.clear();
            firstPublication = false;
        }
        // AE2 对显式列出的零数量条目也执行移除通知。
        listedZeros.forEach(changes::touch);
        Object2LongMap<AEKey> updates = null;
        List<AEKey> removals = null;
        for (var change : Object2LongMaps.fastIterable(changes.deltas)) {
            var key = change.getKey();
            long oldAmount = previous.getLong(key);
            long amount = oldAmount + change.getLongValue();
            boolean present = amount != 0;
            if (rebuild || changes.orderedKeys.contains(key)) {
                amount = prefix.amounts.getLong(key);
                present = amount != 0 || prefix.amounts.containsKey(key);
                for (int i = orderedPrefixSize; i < mounts.size(); i++) {
                    var mount = mounts.get(i);
                    long contribution = mount.snapshot.amounts.getLong(key);
                    if (contribution != 0) {
                        amount = mount.combine(key, amount, contribution);
                        present = true;
                    } else if (!present && mount.snapshot.amounts.containsKey(key)) {
                        present = true;
                    }
                }
                if (!present) {
                    changes.orderedKeys.remove(key);
                }
            }
            if (amount == 0 && (oldAmount != 0 || previous.containsKey(key))) {
                if (removals == null) {
                    removals = new ArrayList<>();
                }
                removals.add(key);
            }
            if (present) {
                published.set(key, amount);
                if (oldAmount != amount) {
                    if (updates == null) {
                        updates = new Object2LongOpenHashMap<>();
                    }
                    updates.put(key, amount);
                }
            } else if (!rebuild) {
                published.remove(key);
            }
            if (present && amount == 0) {
                listedZeros.add(key);
            } else {
                listedZeros.remove(key);
            }
        }
        if (rebuild) {
            published.removeEmptySubmaps();
        }
        // 监听器可重入读取公开库存，故所有数量须先发布，再按 AE2 的顺序发送变化及移除通知。
        if (updates != null) {
            for (var entry : Object2LongMaps.fastIterable(updates)) {
                notify.accept(entry.getKey(), entry.getLongValue());
                if (superseded.getAsBoolean()) {
                    return;
                }
            }
        }
        if (removals != null) {
            for (var key : removals) {
                notify.accept(key, 0);
                if (superseded.getAsBoolean()) {
                    return;
                }
            }
        }
        // 仅在通知全部成功后提交本次基准。监听器异常时，重试仍能与上次成功的快照比较。
        for (var key : changes.deltas.keySet()) {
            long amount = published.get(key);
            if (amount != 0 || listedZeros.contains(key)) {
                previous.put(key, amount);
            } else {
                previous.removeLong(key);
            }
        }
        changes.deltas.clear();
    }

    private static void publishFull(KeyCounter published, Object2LongMap<AEKey> previous,
                                    ObjLongConsumer<AEKey> notify, BooleanSupplier superseded) {
        published.removeEmptySubmaps();
        var current = new Object2LongOpenHashMap<AEKey>();
        var updates = new ArrayList<AEKey>();
        var removals = new ArrayList<AEKey>();
        for (var entry : published) {
            var key = entry.getKey();
            long amount = entry.getLongValue();
            current.put(key, amount);
            if (amount != previous.getLong(key)) {
                updates.add(key);
            }
        }
        for (var key : previous.keySet()) {
            if (published.get(key) == 0) {
                removals.add(key);
            }
        }
        for (var key : updates) {
            notify.accept(key, current.getLong(key));
            if (superseded.getAsBoolean()) return;
        }
        for (var key : removals) {
            notify.accept(key, 0);
            if (superseded.getAsBoolean()) return;
        }
        previous.clear();
        previous.putAll(current);
    }

    private static void clear(KeyCounter counter) {
        counter.clear();
        counter.removeEmptySubmaps();
    }

    private static final class Changes {
        final Object2LongOpenHashMap<AEKey> deltas = new Object2LongOpenHashMap<>();
        final Set<AEKey> orderedKeys = new ObjectOpenHashSet<>();
        final long perMountLimit;

        Changes(int mountCount) {
            // 各挂载均处于此范围时，全网正数之和一定可由 long 表示。
            perMountLimit = Long.MAX_VALUE / (mountCount + 1L);
        }

        void record(AEKey key, long previous, long current, boolean listedZero) {
            deltas.addTo(key, current - previous);
            if (current < 0 || current > perMountLimit || listedZero) {
                orderedKeys.add(key);
            }
        }

        void touch(AEKey key) {
            deltas.putIfAbsent(key, 0);
        }
    }

    private static final class Snapshot {
        final Object2LongMap<AEKey> amounts = new Object2LongOpenHashMap<>();

        void replaceWith(KeyCounter listing, @Nullable Changes changes) {
            var listedKeys = listing.keySet();
            var iterator = Object2LongMaps.fastIterator(amounts);
            while (iterator.hasNext()) {
                var entry = iterator.next();
                var key = entry.getKey();
                if (!listedKeys.contains(key)) {
                    if (changes != null) {
                        changes.record(key, entry.getLongValue(), 0, false);
                    }
                    iterator.remove();
                }
            }
            for (var entry : listing) {
                var key = entry.getKey();
                long amount = entry.getLongValue();
                long previous = amounts.put(key, amount);
                if (changes != null && (previous != amount || amount == 0)) {
                    changes.record(key, previous, amount, amount == 0);
                }
            }
        }
    }

    private static final class Mount {
        final MEStorage storage;
        @Nullable final InfinityBigIntegerCellInventory cell;
        @Nullable final BasicCellInventory basic;
        final Snapshot snapshot = new Snapshot();
        @Nullable Object identity;
        long version = -1;
        boolean fuzzy;
        boolean ambiguous;

        Mount(MEStorage storage, @Nullable InfinityBigIntegerCellInventory cell, @Nullable BasicCellInventory basic) {
            this.storage = storage;
            this.cell = cell;
            this.basic = basic;
        }

        static MEStorage delegate(MEStorage storage) {
            if (storage instanceof DriveWatcher drive
                    && (drive.getClass() == DriveWatcher.class || drive instanceof InfinityCellView
                    && drive.getCell().getClass() == InfinityBigIntegerCellInventory.class)) {
                return drive.getCell();
            }
            return storage;
        }

        static @Nullable InfinityBigIntegerCellInventory exactCell(MEStorage storage) {
            return storage != null && storage.getClass() == InfinityBigIntegerCellInventory.class
                    ? (InfinityBigIntegerCellInventory) storage : null;
        }

        boolean unfiltered() {
            if (storage instanceof InfinityCellView view) {
                return view.eap$hasUnfilteredCellListing();
            }
            return !(storage instanceof DriveWatcher drive)
                    || !((MEInventoryHandlerAccessor) drive).eap$filtersAvailableContents();
        }

        boolean requiresFullListing(boolean conservativeFuzzy) {
            if (cell != null) {
                return !unfiltered() || cell.getListingVersion() < 0
                        || conservativeFuzzy && cell.hasFuzzyListingKeys();
            }
            return basic != null && (!unfiltered() || conservativeFuzzy
                    && containsFuzzy(((BasicCellInventoryAccessor) basic).eap$getCellItems().keySet()));
        }

        void refresh(KeyCounter scratch, @Nullable Changes changes) {
            Object nextIdentity = cell != null && unfiltered() ? cell.getListingIdentity() : null;
            long nextVersion = nextIdentity == null ? -1 : cell.getListingVersion();
            if (nextIdentity == identity && version >= 0 && nextVersion >= 0) {
                if (version == nextVersion) {
                    return;
                }
                if (cell.visitListingChanges(version, nextVersion, (key, amount) -> {
                    fuzzy |= key.getFuzzySearchMaxValue() > 0;
                    long previous = amount == 0 ? snapshot.amounts.removeLong(key) : snapshot.amounts.put(key, amount);
                    if (changes != null) {
                        changes.record(key, previous, amount, false);
                    }
                })) {
                    version = nextVersion;
                    return;
                }
            }

            if (cell != null && cell.hasListingKeyCollisions()
                    || basic != null && hasPotentialCollisions(((BasicCellInventoryAccessor) basic).eap$getCellItems().keySet())) {
                ambiguous = true;
                return;
            }
            storage.getAvailableStacks(scratch);
            snapshot.replaceWith(scratch, changes);
            clear(scratch);
            fuzzy = containsFuzzy(snapshot.amounts.keySet());
            ambiguous = cell != null && nextIdentity != null && cell.getListingKeyCount() != snapshot.amounts.size()
                    || basic != null && unfiltered()
                    && ((BasicCellInventoryAccessor) basic).eap$getCellItems().size() != snapshot.amounts.size();
            if (cell != null && changes != null) {
                // 后端或过滤视图可能改变饱和加法语义，即使可见数量相同也需重新合计。
                snapshot.amounts.keySet().forEach(changes::touch);
            }
            identity = nextIdentity;
            version = nextVersion;
        }

        void appendTo(KeyCounter out) {
            for (var entry : Object2LongMaps.fastIterable(snapshot.amounts)) {
                var key = entry.getKey();
                out.set(key, combine(key, out.get(key), entry.getLongValue()));
            }
        }

        long combine(AEKey key, long existing, long contribution) {
            if (identity instanceof InfinityDataStorage data) {
                return data.combineListedAmount(key, existing, contribution);
            }
            // AE2 普通盘及启用列表过滤的驱动器逐项调用 KeyCounter.add，采用 long 加法。
            return existing + contribution;
        }
    }
}
