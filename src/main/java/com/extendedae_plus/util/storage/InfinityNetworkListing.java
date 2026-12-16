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
import java.util.Map;
import java.util.Set;

/** 按实际挂载顺序维护网络库存，同一吞噬盘后端的可见资源只计入一次。 */
public final class InfinityNetworkListing {
    private static final int REBUILD_INTERVAL = 200;
    private static final ThreadLocal<KeyCounter> LISTING_OUTPUT = new ThreadLocal<>();
    private final List<Mount> mounts;
    private final int orderedPrefixSize;
    private final Snapshot prefix = new Snapshot();
    private final Set<Object> retainedIndexes = new ReferenceOpenHashSet<>();
    private final KeyCounter scratch = new KeyCounter();
    private final SharedCellListings sharedCells = new SharedCellListings();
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

    public static void withSaturation(KeyCounter output, Runnable action) {
        KeyCounter outer = LISTING_OUTPUT.get();
        LISTING_OUTPUT.set(output);
        try {
            action.run();
        } finally {
            if (outer == null) {
                LISTING_OUTPUT.remove();
            } else {
                LISTING_OUTPUT.set(outer);
            }
        }
    }

    public static boolean isListingIndex(Object index, AEKey key) {
        KeyCounter output = LISTING_OUTPUT.get();
        return output != null
                && ((KeyCounterAccessor) (Object) output).eap$getVariantIndexes().get(key.getPrimaryKey()) == index;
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

    @Nullable
    public static InfinityBigIntegerCellInventory getCellInventory(MEStorage storage) {
        return Mount.exactCell(Mount.delegate(storage));
    }

    public static void listAvailableStacks(Collection<List<MEStorage>> priorities, KeyCounter output) {
        var sharedCells = new SharedCellListings();
        for (var group : priorities) {
            for (var storage : group) {
                sharedCells.track(getCellInventory(storage));
            }
        }
        for (var group : priorities) {
            for (var storage : group) {
                sharedCells.list(storage, getCellInventory(storage), output);
            }
        }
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
        sharedCells.clear();
        for (var mount : mounts) {
            sharedCells.track(mount.cell);
        }
        if (sharedCells.hasDuplicates()) {
            collectFull(published);
            return;
        }
        if (orderedPrefixSize != 0) {
            collectMixed(published, previous);
            return;
        }
        for (var mount : mounts) {
            if (mount.requiresFullListing(false)) {
                collectFull(published);
                return;
            }
            mount.refresh(scratch, changes);
            if (mount.ambiguous) {
                collectFull(published);
                return;
            }
        }
        if (!changes.deltas.isEmpty() && hasAliasingChanges(published)) {
            collectFull(published);
        }
    }

    private void collectMixed(KeyCounter published, Object2LongMap<AEKey> previous) {
        // 任意第三方挂载均可读取前序挂载的累计量。其回调必须接收按原顺序构建的完整前缀。
        published.clear();
        boolean direct = containsFuzzyIndex(published);
        for (int index = 0; index < orderedPrefixSize; index++) {
            var mount = mounts.get(index);
            if (mount.cell == null || direct || mount.requiresFullListing(true)) {
                mount.storage.getAvailableStacks(published);
                direct = direct || containsFuzzyIndex(published);
            } else {
                mount.refresh(scratch, null);
                mount.appendTo(published);
            }
        }

        if (orderedPrefixSize == mounts.size()) {
            return;
        }
        var indexes = ((KeyCounterAccessor) (Object) published).eap$getVariantIndexes().values();
        boolean unchanged = !firstPublication && matches(published, prefix.amounts);
        if (!unchanged) {
            prefix.replaceWith(published, null);
        }
        unchanged &= indexes.size() == retainedIndexes.size() && retainedIndexes.containsAll(indexes);
        boolean ordered = direct;
        for (int index = orderedPrefixSize; index < mounts.size(); index++) {
            var mount = mounts.get(index);
            unchanged &= mount.refreshTail(scratch, ordered);
            ordered |= mount.directTail || mount.ambiguous;
        }
        if (unchanged) {
            restore(published, previous);
        } else {
            for (int index = orderedPrefixSize; index < mounts.size(); index++) {
                var mount = mounts.get(index);
                if (mount.directTail || mount.ambiguous) {
                    mount.storage.getAvailableStacks(published);
                } else {
                    mount.appendTo(published);
                }
            }
            published.removeEmptySubmaps();
            retainedIndexes.clear();
            retainedIndexes.addAll(indexes);
        }
        firstPublication = false;
    }

    private static boolean matches(KeyCounter counter, Object2LongMap<AEKey> expected) {
        int count = 0;
        for (var entry : counter) {
            long value = entry.getLongValue();
            if (expected.getLong(entry.getKey()) != value || value == 0 && !expected.containsKey(entry.getKey())) {
                return false;
            }
            count++;
        }
        return count == expected.size();
    }

    private static void restore(KeyCounter counter, Object2LongMap<AEKey> amounts) {
        for (var entry : Object2LongMaps.fastIterable(amounts)) {
            counter.set(entry.getKey(), entry.getLongValue());
        }
        counter.removeEmptySubmaps();
    }

    private void collectFull(KeyCounter published) {
        fullListing = true;
        published.clear();
        for (var mount : mounts) {
            sharedCells.list(mount.storage, mount.cell, published);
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
                        Object2LongMap<AEKey> notifications) {
        if (fullListing || orderedPrefixSize != 0) {
            publishFull(published, previous, notifications);
            return;
        }
        if (firstPublication) {
            published.clear();
            for (var mount : mounts) {
                mount.appendTo(published);
            }
            firstPublication = false;
            changes.deltas.clear();
            for (var entry : published) {
                if (entry.getLongValue() == 0) {
                    listedZeros.add(entry.getKey());
                }
            }
            publishFull(published, previous, notifications);
            return;
        }
        if (republish || ++refreshes >= REBUILD_INTERVAL) {
            refreshes = 0;
            if (!matches(published, previous)) {
                published.clear();
                restore(published, previous);
            }
        }
        // AE2 对显式列出的零数量条目也执行移除通知。
        listedZeros.forEach(changes::touch);
        for (var change : Object2LongMaps.fastIterable(changes.deltas)) {
            var key = change.getKey();
            long oldAmount = previous.getLong(key);
            long amount = oldAmount + change.getLongValue();
            boolean present = amount != 0;
            if (changes.orderedKeys.contains(key)) {
                amount = 0;
                present = false;
                for (var mount : mounts) {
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
            if (oldAmount != amount || amount == 0 && previous.containsKey(key)) {
                notifications.put(key, amount);
            }
            if (present) {
                published.set(key, amount);
                previous.put(key, amount);
            } else {
                published.remove(key);
                previous.removeLong(key);
            }
            if (present && amount == 0) {
                listedZeros.add(key);
            } else {
                listedZeros.remove(key);
            }
        }
        changes.deltas.clear();
    }

    public static void publishFull(KeyCounter published, Object2LongMap<AEKey> previous,
                                    Object2LongMap<AEKey> notifications) {
        published.removeEmptySubmaps();
        if (!previous.containsValue(0L) && matches(published, previous)) {
            return;
        }
        for (var entry : published) {
            var key = entry.getKey();
            long amount = entry.getLongValue();
            if (amount != previous.getLong(key)) {
                notifications.put(key, amount);
            }
        }
        for (var key : previous.keySet()) {
            if (published.get(key) == 0) {
                notifications.put(key, 0);
            }
        }
        previous.clear();
        for (var entry : published) {
            previous.put(entry.getKey(), entry.getLongValue());
        }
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

    private static final class SharedCellListings {
        private final Set<InfinityDataStorage> seen = new ReferenceOpenHashSet<>();
        private final Map<InfinityDataStorage, SharedCell> duplicates = new Reference2ObjectOpenHashMap<>();

        void clear() {
            seen.clear();
            duplicates.clear();
        }

        void track(@Nullable InfinityBigIntegerCellInventory cell) {
            if (cell != null && cell.getListingIdentity() instanceof InfinityDataStorage backend && !seen.add(backend)) {
                duplicates.computeIfAbsent(backend, key -> new SharedCell());
            }
        }

        boolean hasDuplicates() {
            return !duplicates.isEmpty();
        }

        void list(MEStorage storage, @Nullable InfinityBigIntegerCellInventory cell, KeyCounter output) {
            if (duplicates.isEmpty() || cell == null || !(cell.getListingIdentity() instanceof InfinityDataStorage backend)) {
                storage.getAvailableStacks(output);
                return;
            }
            var shared = duplicates.get(backend);
            if (shared == null) {
                storage.getAvailableStacks(output);
            } else if (!shared.fullyListed) {
                if (Mount.isUnfiltered(storage)) {
                    if (shared.keys.isEmpty()) {
                        storage.getAvailableStacks(output);
                    } else {
                        backend.addAvailableStacks(output, shared.keys);
                    }
                    shared.fullyListed = true;
                } else {
                    // 各过滤视图依次贡献此前未计入的可见资源，保留挂载顺序及饱和加法。
                    for (var entry : storage.getAvailableStacks()) {
                        if (shared.keys.add(entry.getKey())) {
                            output.add(entry.getKey(), entry.getLongValue());
                        }
                    }
                }
            }
        }

        private static final class SharedCell {
            private final Set<AEKey> keys = new ObjectOpenHashSet<>();
            private boolean fullyListed;
        }
    }

    private static final class Mount {
        final MEStorage storage;
        @Nullable final InfinityBigIntegerCellInventory cell;
        @Nullable final BasicCellInventory basic;
        final Snapshot snapshot = new Snapshot();
        @Nullable Object identity;
        long version = -1;
        boolean directTail;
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
            return isUnfiltered(storage);
        }

        static boolean isUnfiltered(MEStorage storage) {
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

        boolean refreshTail(KeyCounter scratch, boolean ordered) {
            boolean previouslyDirect = directTail;
            directTail = ordered || requiresFullListing(true);
            if (directTail) {
                if (!previouslyDirect) {
                    snapshot.amounts.clear();
                }
                Object backend = cell != null && unfiltered() ? cell.getListingIdentity() : null;
                long current = backend == null ? -1 : cell.getListingVersion();
                boolean stable = previouslyDirect && current >= 0 && identity == backend && version == current;
                identity = backend;
                version = current;
                return stable;
            }
            if (previouslyDirect) {
                identity = null;
                version = -1;
            }
            if (basic != null) {
                storage.getAvailableStacks(scratch);
                boolean stable = !previouslyDirect && matches(scratch, snapshot.amounts);
                if (!stable) {
                    snapshot.replaceWith(scratch, null);
                }
                clear(scratch);
                return stable;
            }
            Object oldIdentity = identity;
            long oldVersion = version;
            refresh(scratch, null);
            return !ambiguous && identity == oldIdentity && version == oldVersion;
        }

        void refresh(KeyCounter scratch, @Nullable Changes changes) {
            Object nextIdentity = cell != null && unfiltered() ? cell.getListingIdentity() : null;
            long nextVersion = nextIdentity == null ? -1 : cell.getListingVersion();
            if (nextIdentity == identity && version >= 0 && nextVersion >= 0) {
                if (version == nextVersion) {
                    return;
                }
                if (cell.visitListingChanges(version, nextVersion, (key, amount) -> {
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
            return contribution > 0 && existing > Long.MAX_VALUE - contribution
                    ? Long.MAX_VALUE : existing + contribution;
        }
    }
}
