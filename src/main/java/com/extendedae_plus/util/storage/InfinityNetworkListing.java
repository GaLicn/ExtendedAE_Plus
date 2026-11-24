package com.extendedae_plus.util.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.cells.BasicCellInventory;
import appeng.me.storage.DriveWatcher;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import com.extendedae_plus.api.storage.InfinityCellView;
import com.extendedae_plus.mixin.ae2.accessor.MEInventoryHandlerAccessor;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.ObjLongConsumer;

/** 维护一次实际挂载顺序对应的网络库存。每次挂载均独立计量，包括指向同一后端的多个挂载。 */
public final class InfinityNetworkListing {
    private final List<Mount> mounts;
    private final int orderedPrefixSize;
    private final Snapshot prefix = new Snapshot();
    private final KeyCounter scratch = new KeyCounter();
    private final Changes changes;
    private final Set<AEKey> listedZeros = new ObjectOpenHashSet<>();
    private boolean firstPublication = true;

    private InfinityNetworkListing(List<Mount> mounts, int orderedPrefixSize) {
        this.mounts = mounts;
        this.orderedPrefixSize = orderedPrefixSize;
        this.changes = new Changes(mounts.size());
    }

    public static boolean containsCell(Collection<List<MEStorage>> priorities) {
        for (var group : priorities) {
            for (var storage : group) {
                if (Mount.delegate(storage) instanceof InfinityBigIntegerCellInventory) {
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
                var cell = delegate instanceof InfinityBigIntegerCellInventory infinity ? infinity : null;
                if (cell == null && usesEmptyListing(storage)) {
                    continue;
                }
                mounts.add(new Mount(storage, cell));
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

    public void collect(KeyCounter published) {
        // 任意第三方挂载均可读取前序挂载的累计量。其回调必须接收按原顺序构建的完整前缀。
        if (orderedPrefixSize != 0) {
            clear(published);
            for (int i = 0; i < orderedPrefixSize; i++) {
                var mount = mounts.get(i);
                if (mount.cell == null) {
                    mount.storage.getAvailableStacks(published);
                } else {
                    mount.refresh(scratch, null);
                    mount.appendTo(published);
                }
            }
            prefix.replaceWith(published, changes);
        }
        for (int i = orderedPrefixSize; i < mounts.size(); i++) {
            mounts.get(i).refresh(scratch, changes);
        }
    }

    public void publish(KeyCounter published, Object2LongMap<AEKey> previous, boolean republish,
                        ObjLongConsumer<AEKey> notify, BooleanSupplier superseded) {
        boolean rebuild = firstPublication || republish || orderedPrefixSize != 0;
        if (rebuild) {
            previous.keySet().forEach(changes::touch);
            prefix.amounts.keySet().forEach(changes::touch);
            for (int i = orderedPrefixSize; i < mounts.size(); i++) {
                mounts.get(i).snapshot.amounts.keySet().forEach(changes::touch);
            }
            clear(published);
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
            } else {
                published.remove(key);
            }
            if (present && amount == 0) {
                listedZeros.add(key);
            } else {
                listedZeros.remove(key);
            }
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
            var iterator = Object2LongMaps.fastIterator(amounts);
            while (iterator.hasNext()) {
                var entry = iterator.next();
                var key = entry.getKey();
                if (listing.get(key) == 0) {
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
        final Snapshot snapshot = new Snapshot();
        @Nullable Object identity;
        long version = -1;

        Mount(MEStorage storage, @Nullable InfinityBigIntegerCellInventory cell) {
            this.storage = storage;
            this.cell = cell;
        }

        static MEStorage delegate(MEStorage storage) {
            if (storage instanceof DriveWatcher drive
                    && (drive.getClass() == DriveWatcher.class || drive instanceof InfinityCellView)) {
                return drive.getCell();
            }
            return storage;
        }

        boolean unfiltered() {
            if (storage instanceof InfinityCellView view) {
                return view.eap$hasUnfilteredCellListing();
            }
            return !(storage instanceof DriveWatcher drive)
                    || !((MEInventoryHandlerAccessor) drive).eap$filtersAvailableContents();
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

            storage.getAvailableStacks(scratch);
            snapshot.replaceWith(scratch, changes);
            clear(scratch);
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
