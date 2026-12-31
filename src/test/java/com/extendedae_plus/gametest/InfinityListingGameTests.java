package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.IStackWatcher;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageWatcherNode;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.IStorageProvider;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageCells;
import appeng.core.definitions.AEItems;
import appeng.me.service.StorageService;
import appeng.me.storage.DriveWatcher;
import appeng.util.prioritylist.IPartitionList;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import com.extendedae_plus.api.storage.InfinityCellView;
import com.extendedae_plus.api.storage.FuzzyVariantIndex;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.mixin.ae2.accessor.KeyCounterAccessor;
import com.extendedae_plus.util.storage.InfinityConstants;
import com.extendedae_plus.util.storage.InfinityDataStorage;
import com.extendedae_plus.util.storage.InfinityStorageManager;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class InfinityListingGameTests {
    private static final AEKey STONE = AEItemKey.of(Items.STONE);
    private static final AEKey DIRT = AEItemKey.of(Items.DIRT);
    private static final IActionSource SOURCE = IActionSource.empty();

    @GameTest(template = "machine_batch_test")
    public static void failedSaveRemainsPendingAndRetries(GameTestHelper helper) throws IOException {
        var level = helper.getLevel();
        var parent = Files.createTempDirectory("eap-devourer-retry-");
        var directory = Files.createDirectory(parent.resolve("data"));
        var storage = new DimensionDataStorage(directory.toFile(), level.getServer().getFixerUpper(), level.registryAccess());
        var manager = Objects.requireNonNull(InfinityStorageManager.open(storage, directory, level.registryAccess()));
        var uuid = UUID.randomUUID();
        manager.getOrCreateCell(uuid).insert(STONE, 7);

        Files.move(directory, parent.resolve("unavailable"));
        storage.save();
        IOUtilities.waitUntilIOWorkerComplete();
        helper.assertTrue(manager.isDirty(), "a failed write must remain pending");

        Files.createDirectory(directory);
        storage.save();
        IOUtilities.waitUntilIOWorkerComplete();
        helper.assertTrue(!manager.isDirty(), "the retry must clear the pending state");
        var fresh = new DimensionDataStorage(directory.toFile(), level.getServer().getFixerUpper(), level.registryAccess());
        var loaded = Objects.requireNonNull(InfinityStorageManager.open(fresh, directory, level.registryAccess()));
        equal(loaded.getCell(uuid).getItemCount(), BigInteger.valueOf(7), "retry without changing inventory");
        loaded.close();

        var releaseWriter = new CompletableFuture<Void>();
        IOUtilities.withIOWorker(releaseWriter::join);
        try {
            manager.getCell(uuid).insert(STONE, 1);
            storage.save();
            helper.assertTrue(manager.isDirty(), "a queued snapshot is still pending");
            manager.getCell(uuid).insert(STONE, 2);
            storage.save();
        } finally {
            releaseWriter.complete(null);
            IOUtilities.waitUntilIOWorkerComplete();
        }
        helper.assertTrue(!manager.isDirty(), "the newer snapshot finished");
        var updated = new DimensionDataStorage(directory.toFile(), level.getServer().getFixerUpper(), level.registryAccess());
        var newest = Objects.requireNonNull(InfinityStorageManager.open(updated, directory, level.registryAccess()));
        equal(newest.getCell(uuid).getItemCount(), BigInteger.TEN, "mutation during an outstanding write is saved");
        newest.close();
        manager.close();
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void repeatedUuidContributesOnceAcrossFilteredMounts(GameTestHelper helper) {
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var cell = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        equal(cell.insert(STONE, 64, Actionable.MODULATE, SOURCE), 64L, "stock stone");
        equal(cell.insert(DIRT, 8, Actionable.MODULATE, SOURCE), 8L, "stock dirt");
        var copy = Objects.requireNonNull(StorageCells.getCellInventory(stack.copy(), null));
        var first = new DriveWatcher(cell, () -> {});
        var second = new DriveWatcher(copy, () -> {});
        var dirtOnly = IPartitionList.builder();
        dirtOnly.add(DIRT);
        first.setPartitionList(dirtOnly.build());
        first.setExtractFiltering(true, true);

        var service = new StorageService();
        IStorageProvider primary = mounts -> mounts.mount(first, 10);
        IStorageProvider duplicate = mounts -> mounts.mount(second, 0);
        service.addGlobalStorageProvider(primary);
        service.addGlobalStorageProvider(duplicate);
        var inventory = service.getInventory();
        equal(readAfterTick(service, STONE), 64L, "cached stone from the other view");
        equal(service.getCachedInventory().get(DIRT), 8L, "cached dirt shared by both views");
        equal(inventory.getAvailableStacks().get(DIRT), 8L, "direct dirt listing");
        equal(inventory.extract(STONE, 128, Actionable.SIMULATE, SOURCE), 64L, "simulation falls through a rejecting view");
        equal(inventory.extract(DIRT, 16, Actionable.SIMULATE, SOURCE), 8L, "simulation counts shared stock once");

        service.removeGlobalStorageProvider(duplicate);
        IStorageProvider later = mounts -> mounts.mount(second, 20);
        service.addGlobalStorageProvider(later);
        equal(readAfterTick(service, STONE), 64L, "cached stone when the filtered view lists first");
        equal(service.getCachedInventory().get(DIRT), 8L, "cached union when the filtered view lists first");
        equal(inventory.getAvailableStacks().get(DIRT), 8L, "direct union when the filtered view lists first");

        service.removeGlobalStorageProvider(primary);
        equal(readAfterTick(service, DIRT), 8L, "the remaining mount still lists the shared stock");
        equal(inventory.extract(STONE, 128, Actionable.MODULATE, SOURCE), 64L, "actual extraction conserves stock");
        equal(inventory.extract(DIRT, 16, Actionable.MODULATE, SOURCE), 8L, "drain the remaining stock");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void existingInventoryFollowsRefilledStack(GameTestHelper helper) {
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var first = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        equal(first.insert(STONE, 7, Actionable.MODULATE, SOURCE), 7L, "initial stock");
        var second = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        var previousUuid = first.getUUID();
        equal(second.getAvailableStacks().get(STONE), 7L, "both handles see the initial backend");
        equal(first.extract(STONE, 7, Actionable.MODULATE, SOURCE), 7L, "empty the stack through the first handle");
        helper.assertTrue(second.getUUID() == null, "the old handle sees the UUID removal");
        equal(second.insert(STONE, 9, Actionable.MODULATE, SOURCE), 9L, "refill through the old handle");
        helper.assertTrue(!previousUuid.equals(first.getUUID()), "the first handle follows the replacement UUID");
        equal(first.getUUID(), second.getUUID(), "both handles bind to the replacement backend");
        equal(first.getAvailableStacks().get(STONE), 9L, "the first handle reads the new stock");
        equal(first.insert(STONE, 1, Actionable.SIMULATE, SOURCE), 1L, "the first handle can still insert");
        equal(first.extract(STONE, 9, Actionable.MODULATE, SOURCE), 9L, "drain the test stock");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void pendingWatchersSurviveRemovalOfLastDevourer(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            var ordinary = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(AEItems.ITEM_CELL_1K.stack(), null)), () -> {});
            grid.service.addGlobalStorageProvider(mounts -> mounts.mount(ordinary, 0));
            equal(ordinary.insert(STONE, 5, Actionable.MODULATE, SOURCE), 5L, "stock stone");
            equal(ordinary.insert(DIRT, 3, Actionable.MODULATE, SOURCE), 3L, "stock dirt");

            grid.onChange = (key, amount) -> {
                if (grid.events.size() == 1) {
                    grid.includeDisk = false;
                    grid.service.refreshNodeStorageProvider(grid.node.getNode());
                    var other = key.equals(STONE) ? DIRT : STONE;
                    long expected = other.equals(STONE) ? 7L : 5L;
                    equal(ordinary.insert(other, 2, Actionable.MODULATE, SOURCE), 2L, "change the pending key");
                    grid.service.invalidateCache();
                    equal(grid.service.getCachedInventory().get(other), expected, "nested refresh publishes the latest amount");
                }
            };
            readAfterTick(grid.service, STONE);
            equal(grid.events.size(), 2, "both watchers are notified once");
            boolean stoneFirst = grid.events.get(0).key().equals(STONE);
            equal(grid.amountsFor(STONE), List.of(stoneFirst ? 5L : 7L), "stone notification");
            equal(grid.amountsFor(DIRT), List.of(stoneFirst ? 5L : 3L), "dirt notification");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void damagedSaveEntriesDoNotDiscardValidStock(GameTestHelper helper) {
        var uuid = UUID.randomUUID();
        var manager = new InfinityStorageManager();
        manager.getOrCreateCell(uuid).insert(STONE, 9);
        var registries = helper.getLevel().registryAccess();
        var saved = manager.save(new CompoundTag(), registries);
        var disks = saved.getList(InfinityConstants.INFINITY_CELL_LIST, Tag.TAG_COMPOUND);
        var diskData = disks.getCompound(0).getCompound(InfinityConstants.INFINITY_CELL_DATA);
        diskData.getList(InfinityConstants.INFINITY_CELL_KEYS, Tag.TAG_COMPOUND).add(DIRT.toTagGeneric(registries));
        diskData.getList(InfinityConstants.INFINITY_CELL_AMOUNTS, Tag.TAG_COMPOUND).add(new CompoundTag());

        var invalidUuid = new CompoundTag();
        invalidUuid.putString(InfinityConstants.INFINITY_CELL_UUID, "invalid");
        invalidUuid.put(InfinityConstants.INFINITY_CELL_DATA, new CompoundTag());
        disks.add(0, invalidUuid);
        var invalidData = new CompoundTag();
        invalidData.putUUID(InfinityConstants.INFINITY_CELL_UUID, uuid);
        invalidData.putString(InfinityConstants.INFINITY_CELL_DATA, "invalid");
        disks.add(invalidData);

        var loaded = InfinityStorageManager.readNbt(saved, registries);
        equal(loaded.getAllLoadedUUIDs(), Set.of(uuid), "valid disk identity");
        var stock = Objects.requireNonNull(loaded.getCell(uuid));
        equal(stock.getListedAmount(STONE), 9L, "valid stock");
        equal(stock.getListedAmount(DIRT), 0L, "missing quantity is skipped");
        equal(stock.getItemCount(), BigInteger.valueOf(9), "total is recalculated");
        helper.assertTrue(!loaded.isDirty(), "loading does not mark the saved data dirty");
        loaded.removeCell(uuid);
        helper.assertTrue(loaded.isDirty(), "removing a disk marks the saved data dirty");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void mixedAmountsSaturateInBothOrders(GameTestHelper helper) {
        for (int priority : List.of(10, -10)) {
            var infinity = new DriveWatcher(Objects.requireNonNull(
                    StorageCells.getCellInventory(ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance(), null)), () -> {});
            var basic = new DriveWatcher(Objects.requireNonNull(
                    StorageCells.getCellInventory(AEItems.ITEM_CELL_1K.stack(), null)), () -> {});
            var service = new StorageService();
            service.addGlobalStorageProvider(mounts -> {
                mounts.mount(infinity, 0);
                mounts.mount(basic, priority);
            });
            equal(infinity.insert(STONE, Long.MAX_VALUE, Actionable.MODULATE, SOURCE), Long.MAX_VALUE, "fill");
            equal(basic.insert(STONE, 2, Actionable.MODULATE, SOURCE), 2L, "mixed contribution");
            equal(readAfterTick(service, STONE), Long.MAX_VALUE, "saturated cache");
            equal(service.getInventory().getAvailableStacks().get(STONE), Long.MAX_VALUE, "saturated full view");
            infinity.setExtractFiltering(true, true);
            equal(readAfterTick(service, STONE), Long.MAX_VALUE, "saturated filtered view");
            infinity.setExtractFiltering(false, false);
            equal(readAfterTick(service, STONE), Long.MAX_VALUE, "unfiltered cache");
            infinity.extract(STONE, 5, Actionable.MODULATE, SOURCE);
            equal(readAfterTick(service, STONE), Long.MAX_VALUE - 3, "decrease after saturation");
            infinity.extract(STONE, Long.MAX_VALUE, Actionable.MODULATE, SOURCE);
            equal(readAfterTick(service, STONE), 2L, "only ordinary stock remains");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void opaqueAdditionsAreScopedToNetwork(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            grid.insert(STONE, Long.MAX_VALUE);
            grid.mountOpaque(-10, output -> {
                var extra = new KeyCounter();
                extra.add(STONE, 1);
                output.addAll(extra);
                equal(output.get(STONE), Long.MAX_VALUE, "opaque additions saturate");
                extra.add(STONE, Long.MAX_VALUE);
                equal(extra.get(STONE), Long.MIN_VALUE, "independent counters retain native addition");
            });
            equal(readAfterTick(grid.service, STONE), Long.MAX_VALUE, "opaque cache");
            equal(grid.service.getInventory().getAvailableStacks().get(STONE), Long.MAX_VALUE, "opaque full view");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void failedReadCannotReplaceExistingFile(GameTestHelper helper) throws IOException {
        var level = helper.getLevel();
        var directory = Files.createTempDirectory("eap-devourer-");
        var file = directory.resolve(InfinityConstants.SAVE_FILE_NAME + ".dat");
        byte[] truncated = { 31, -117, 8, 0 };
        Files.write(file, truncated, StandardOpenOption.CREATE_NEW);
        var storage = new DimensionDataStorage(directory.toFile(), level.getServer().getFixerUpper(), level.registryAccess());
        var manager = InfinityStorageManager.open(storage, directory, level.registryAccess());
        helper.assertTrue(manager == null, "unreadable file blocks storage creation");
        storage.save();
        helper.assertTrue(Arrays.equals(truncated, Files.readAllBytes(file)), "original file remains intact");
        Files.move(file, directory.resolve("unreadable.dat"));
        helper.assertTrue(InfinityStorageManager.open(storage, directory, level.registryAccess()) == null,
                "failed storage remains unavailable for the lifetime of the world");
        storage.save();
        helper.assertTrue(Files.notExists(file), "a failed load must not create a replacement");
        var fresh = Files.createDirectory(directory.resolve("fresh"));
        var emptyStorage = new DimensionDataStorage(fresh.toFile(), level.getServer().getFixerUpper(), level.registryAccess());
        var created = InfinityStorageManager.open(emptyStorage, fresh, level.registryAccess());
        helper.assertTrue(created != null && created.isOpen(), "new world can create storage");
        helper.assertTrue(created == InfinityStorageManager.open(emptyStorage, fresh, level.registryAccess()),
                "one manager per world");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void unsupportedOrAmbiguousStorageIsRejected(GameTestHelper helper) {
        var manager = new InfinityStorageManager();
        manager.getOrCreateCell(UUID.randomUUID()).insert(STONE, 9);
        var root = manager.save(new CompoundTag(), helper.getLevel().registryAccess());
        var future = root.copy();
        future.putInt(InfinityConstants.FORMAT_VERSION_FIELD, InfinityConstants.FORMAT_VERSION + 1);
        var duplicate = root.copy();
        var disks = duplicate.getList(InfinityConstants.INFINITY_CELL_LIST, Tag.TAG_COMPOUND);
        disks.add(disks.getCompound(0).copy());
        var mismatch = root.copy();
        mismatch.getList(InfinityConstants.INFINITY_CELL_LIST, Tag.TAG_COMPOUND).getCompound(0)
                .getCompound(InfinityConstants.INFINITY_CELL_DATA)
                .getList(InfinityConstants.INFINITY_CELL_AMOUNTS, Tag.TAG_COMPOUND).clear();
        var missing = root.copy();
        missing.remove(InfinityConstants.INFINITY_CELL_LIST);
        for (var invalid : List.of(new CompoundTag(), future, duplicate, mismatch, missing)) {
            try {
                InfinityStorageManager.readNbt(invalid, helper.getLevel().registryAccess());
                throw new AssertionError("Invalid storage accepted");
            } catch (IllegalArgumentException expected) {
                helper.assertTrue(!expected.getMessage().isEmpty(), "diagnostic message");
            }
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void unavailableKeysSurviveMutationAndReload(GameTestHelper helper) {
        var data = new InfinityDataStorage();
        data.insert(STONE, 5);
        var raw = data.serializeNBT(helper.getLevel().registryAccess());
        var key = DIRT.toTagGeneric(helper.getLevel().registryAccess());
        key.putString("#t", "unavailable:storage");
        key.putString("custom", "original");
        var amount = new CompoundTag();
        amount.putByteArray("value", BigInteger.TEN.pow(40).toByteArray());
        raw.getList(InfinityConstants.INFINITY_CELL_KEYS, Tag.TAG_COMPOUND).add(key);
        raw.getList(InfinityConstants.INFINITY_CELL_AMOUNTS, Tag.TAG_COMPOUND).add(amount);
        var loaded = InfinityDataStorage.loadFromNBT(raw, helper.getLevel().registryAccess());
        equal(loaded.extract(STONE, 5, true), 5L, "last available resource");
        equal(loaded.size(), 0, "unavailable stock is hidden");
        helper.assertTrue(loaded.hasItems(), "retain the disk reference");
        var saved = loaded.serializeNBT(helper.getLevel().registryAccess());
        equal(saved.getList(InfinityConstants.INFINITY_CELL_KEYS, Tag.TAG_COMPOUND).getCompound(0),
                key, "exact original key");
        equal(saved.getList(InfinityConstants.INFINITY_CELL_AMOUNTS, Tag.TAG_COMPOUND).getCompound(0),
                amount, "exact original amount");
        saved.getList(InfinityConstants.INFINITY_CELL_KEYS, Tag.TAG_COMPOUND).set(0, DIRT.toTagGeneric(helper.getLevel().registryAccess()));
        var restored = InfinityDataStorage.loadFromNBT(saved, helper.getLevel().registryAccess());
        equal(restored.getItemCount(), BigInteger.TEN.pow(40), "recovered amount");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void multipleHandlesCannotReplaceTheFirstDiskReference(GameTestHelper helper) {
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var first = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        var second = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        equal(second.insert(DIRT, 1, Actionable.SIMULATE, SOURCE), 1L, "simulate before first allocation");
        first.insert(STONE, 3, Actionable.MODULATE, SOURCE);
        second.insert(DIRT, 1, Actionable.MODULATE, SOURCE);
        equal(second.getUUID(), first.getUUID(), "shared reference");
        var remounted = Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        equal(remounted.extract(STONE, 3, Actionable.MODULATE, SOURCE), 3L, "first handle stock");
        equal(remounted.extract(DIRT, 1, Actionable.MODULATE, SOURCE), 1L, "second handle stock");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void storageCallbackCannotClearTheListingBaseline(GameTestHelper helper) {
        var service = new StorageService();
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var armed = new AtomicBoolean(false);
        var cell = Objects.requireNonNull(StorageCells.getCellInventory(stack, () -> {
            if (armed.getAndSet(false)) {
                service.invalidateCache();
                equal(service.getCachedInventory().get(STONE), 7L, "preserve published listing during insertion");
            }
        }));
        var disk = new DriveWatcher(cell, () -> {});
        service.addGlobalStorageProvider(mounts -> mounts.mount(disk, 0));
        disk.insert(STONE, 7, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 7L, "initial stock");
        armed.set(true);
        equal(service.getInventory().insert(STONE, 1, Actionable.MODULATE, SOURCE), 1L, "network insertion");
        helper.assertTrue(!armed.get(), "save callback must execute");
        equal(service.getCachedInventory().get(STONE), 8L, "cache after deferred refresh");
        equal(readAfterTick(service, STONE), 8L, "baseline after insertion");
        disk.extract(STONE, 8, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void brokenDiskReferencesNeverBecomeEmptyWritableCells(GameTestHelper helper) {
        for (boolean malformed : List.of(false, true)) {
            var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
            var tag = new CompoundTag();
            if (malformed) {
                tag.putString(InfinityConstants.INFINITY_CELL_UUID, "invalid");
            } else {
                tag.putUUID(InfinityConstants.INFINITY_CELL_UUID, UUID.randomUUID());
            }
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            var disk = Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
            var original = stack.get(DataComponents.CUSTOM_DATA);
            equal(disk.insert(STONE, 1, Actionable.SIMULATE, SOURCE), 0L, "simulation cannot replace a broken reference");
            equal(disk.insert(STONE, 1, Actionable.MODULATE, SOURCE), 0L, "cannot replace a broken reference");
            equal(stack.get(DataComponents.CUSTOM_DATA), original, "original disk reference");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void savedSnapshotsAreReusedUntilMutation(GameTestHelper helper) {
        var manager = new InfinityStorageManager();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        manager.getOrCreateCell(first).insert(STONE, 1);
        manager.getOrCreateCell(second).insert(DIRT, BigInteger.TEN.pow(30));
        var saved = manager.save(new CompoundTag(), helper.getLevel().registryAccess());
        var loaded = InfinityStorageManager.readNbt(saved, helper.getLevel().registryAccess());
        var data = Objects.requireNonNull(loaded.getCell(first));
        data.insert(STONE, 2);
        helper.assertTrue(loaded.isDirty(), "direct data writes invalidate the snapshot");
        var changed = loaded.save(new CompoundTag(), helper.getLevel().registryAccess());
        helper.assertTrue(!diskData(saved, first).equals(diskData(changed, first)), "changed disk re-encoded");
        equal(diskData(saved, second), diskData(changed, second), "untouched disk retained");
        diskData(saved, second).getList(InfinityConstants.INFINITY_CELL_KEYS, Tag.TAG_COMPOUND).clear();
        diskData(changed, second).getList(InfinityConstants.INFINITY_CELL_AMOUNTS, Tag.TAG_COMPOUND).clear();
        loaded.setDirty(false);
        data.extract(STONE, 1, true);
        helper.assertTrue(loaded.isDirty(), "second mutation invalidates the new snapshot");
        var updated = loaded.save(new CompoundTag(), helper.getLevel().registryAccess());
        var restored = InfinityStorageManager.readNbt(updated, helper.getLevel().registryAccess());
        equal(restored.getCell(first).getListedAmount(STONE), 2L, "new data");
        equal(restored.getCell(second).getItemCount(), BigInteger.TEN.pow(30), "untouched data");
        loaded.close();
        helper.assertTrue(!loaded.isOpen() && !loaded.isDirty(), "closed manager");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void worldSaveOnlyEncodesModifiedDisks(GameTestHelper helper) throws IOException {
        var level = helper.getLevel();
        var directory = Files.createTempDirectory("eap-devourer-save-");
        var world = new DimensionDataStorage(directory.toFile(), level.getServer().getFixerUpper(), level.registryAccess());
        var manager = Objects.requireNonNull(InfinityStorageManager.open(world, directory, level.registryAccess()));
        var stable = new CountingStorage();
        var changing = new CountingStorage();
        manager.updateCell(UUID.randomUUID(), stable);
        manager.updateCell(UUID.randomUUID(), changing);
        stable.insert(STONE, BigInteger.TEN.pow(50));
        changing.insert(DIRT, 1);
        world.save();
        equal(stable.encodings, 1, "first stable disk encoding");
        equal(changing.encodings, 1, "first changing disk encoding");
        changing.insert(DIRT, 2);
        world.save();
        equal(stable.encodings, 1, "untouched disk reuses its encoded data");
        equal(changing.encodings, 2, "changed disk encoded again");
        IOUtilities.waitUntilIOWorkerComplete();
        helper.assertTrue(!manager.isDirty(), "a completed world save clears dirty status");
        manager.save(new CompoundTag(), helper.getLevel().registryAccess());
        equal(stable.encodings, 1, "public export retains the clean snapshot");
        equal(changing.encodings, 2, "public export retains the updated snapshot");
        manager.close();
        helper.succeed();
    }

    private static final class CountingStorage extends InfinityDataStorage {
        private int encodings;

        @Override
        public CompoundTag serializeNBT(HolderLookup.Provider registries) {
            encodings++;
            return super.serializeNBT(registries);
        }
    }

    private static CompoundTag diskData(CompoundTag saved, UUID uuid) {
        for (var entry : saved.getList(InfinityConstants.INFINITY_CELL_LIST, Tag.TAG_COMPOUND)) {
            var disk = (CompoundTag) entry;
            if (uuid.equals(disk.getUUID(InfinityConstants.INFINITY_CELL_UUID))) {
                return disk.getCompound(InfinityConstants.INFINITY_CELL_DATA);
            }
        }
        throw new AssertionError("Missing disk " + uuid);
    }

    @GameTest(template = "machine_batch_test")
    public static void emptiedDiskCanBeStoredInAnotherDisk(GameTestHelper helper) {
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var inner = Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        var outer = Objects.requireNonNull(StorageCells.getCellInventory(
                ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance(), null));
        equal(inner.insert(STONE, 1, Actionable.MODULATE, SOURCE), 1L, "populate inner disk");
        equal(outer.insert(Objects.requireNonNull(AEItemKey.of(stack)), 1, Actionable.SIMULATE, SOURCE),
                0L, "occupied disk must be rejected");
        equal(inner.extract(STONE, 1, Actionable.MODULATE, SOURCE), 1L, "empty inner disk");
        helper.assertTrue(stack.get(DataComponents.CUSTOM_DATA) == null, "empty storage tag is removed");
        equal(outer.insert(Objects.requireNonNull(AEItemKey.of(stack)), 1, Actionable.SIMULATE, SOURCE),
                1L, "emptied disk can be stored");

        stack.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        equal(outer.insert(Objects.requireNonNull(AEItemKey.of(stack)), 1, Actionable.SIMULATE, SOURCE),
                1L, "existing disk with an empty storage tag can be stored");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void largeQuantityFormattingPreservesMagnitude(GameTestHelper helper) {
        var formatted = InfinityBigIntegerCellInventory.formatBigInteger(BigInteger.TEN.pow(400));
        helper.assertTrue(formatted.endsWith("Y"), "maximum unit is retained");
        equal(formatted.length(), 378, "all digits of the scaled count are displayed");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void historyRetainsExactChangesAndFallsBack(GameTestHelper helper) {
        var data = new InfinityDataStorage();
        data.insert(STONE, Long.MAX_VALUE);
        equal(data.getListedAmount(STONE), Long.MAX_VALUE, "initial quantity");
        equal(data.getListingVersion(), 0L, "initial version");
        data.insert(STONE, 5);
        data.insert(DIRT, 2);
        equal(data.extract(DIRT, 1, false), 1L, "simulated extraction");
        equal(data.getListingVersion(), 2L, "simulation does not change version");
        var amounts = new Object2LongOpenHashMap<AEKey>();
        helper.assertTrue(data.visitListingChanges(0, 2, amounts::put), "recent history should be available");
        equal(amounts.getLong(STONE), Long.MAX_VALUE, "large quantity saturation");
        equal(amounts.getLong(DIRT), 2L, "changed dirt quantity");
        var combined = new KeyCounter();
        combined.set(STONE, -6);
        combined.set(DIRT, Long.MAX_VALUE - 1);
        data.addAvailableStacks(combined);
        equal(combined.get(STONE), Long.MAX_VALUE - 1, "negative prefix and large quantity");
        equal(combined.get(DIRT), Long.MAX_VALUE, "positive overflow saturation");
        data.extract(STONE, 7, true);
        data.extract(DIRT, 2, true);
        helper.assertTrue(data.visitListingChanges(2, 4, amounts::put), "demotion and removal history");
        equal(amounts.getLong(STONE), Long.MAX_VALUE - 2, "large quantity demotion");
        equal(amounts.getLong(DIRT), 0L, "removed quantity");
        var loaded = InfinityDataStorage.loadFromNBT(data.serializeNBT(helper.getLevel().registryAccess()),
                helper.getLevel().registryAccess());
        equal(loaded.getListedAmount(STONE), Long.MAX_VALUE - 2, "save round trip");
        for (int i = 0; i < 2048; i++) {
            data.insert(DIRT, 1);
        }
        var visited = new AtomicInteger();
        helper.assertTrue(data.visitListingChanges(4, 2052, (key, amount) -> visited.incrementAndGet()),
                "complete history boundary");
        equal(visited.get(), 1, "repeated changes merge");
        helper.assertTrue(data.visitListingChanges(2051, 2052, (key, amount) -> equal(amount, 2048L, "latest value")),
                "each observer sees the latest change");
        for (int index = 0; index < 2049; index++) {
            var stack = new ItemStack(Items.STONE);
            int variant = index;
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("variant", variant));
            data.insert(Objects.requireNonNull(AEItemKey.of(stack)), 1);
        }
        long version = data.getListingVersion();
        helper.assertTrue(!data.visitListingChanges(2052, version, (key, amount) -> visited.incrementAndGet()),
                "evicted keys require a full listing");
        equal(visited.get(), 1, "expired history must not emit partial changes");
        helper.assertTrue(data.visitListingChanges(version - 2048, version, (key, amount) -> visited.incrementAndGet()),
                "exact capacity remains available");
        equal(visited.get(), 2049, "each retained key is delivered once");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void cachedListingUsesDeltasAndHandlesMounts(GameTestHelper helper) {
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var cell = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        var disk = new CountingDrive(cell);
        var service = new StorageService();
        IStorageProvider primary = mounts -> mounts.mount(disk, 10);
        service.addGlobalStorageProvider(primary);
        equal(readAfterTick(service, STONE), 0L, "initial empty listing");
        equal(disk.enumerations, 1, "initial full listing");
        disk.insert(STONE, 4, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 4L, "first insertion");
        equal(disk.enumerations, 2, "new backend requires a full listing");
        disk.insert(STONE, 5, Actionable.SIMULATE, SOURCE);
        equal(readAfterTick(service, STONE), 4L, "simulated insertion");
        disk.insert(STONE, 6, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 10L, "incremental insertion");
        equal(disk.enumerations, 2, "incremental refresh avoids full listings");
        for (int i = 0; i < 2049; i++) {
            disk.insert(STONE, 1, Actionable.MODULATE, SOURCE);
        }
        equal(readAfterTick(service, STONE), 2059L, "coalesced history amount");
        equal(disk.enumerations, 2, "repeated writes do not evict history");
        IStorageProvider duplicate = mounts -> mounts.mount(disk, -10);
        service.addGlobalStorageProvider(duplicate);
        equal(readAfterTick(service, STONE), 2059L, "duplicate mounts share one backend");
        service.removeGlobalStorageProvider(duplicate);
        equal(readAfterTick(service, STONE), 0L, "unmount removes matching delegate instances");
        service.refreshGlobalStorageProvider(primary);
        equal(readAfterTick(service, STONE), 2059L, "remount restores one contribution");
        disk.setAllowExtraction(false);
        disk.setExtractFiltering(true, true);
        equal(readAfterTick(service, STONE), 0L, "filtered view");
        disk.setAllowExtraction(true);
        disk.setExtractFiltering(false, false);
        equal(readAfterTick(service, STONE), 2059L, "restored view");
        disk.extract(STONE, 2059, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 0L, "cleared backend");
        disk.insert(STONE, 8, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 8L, "replacement backend");
        service.removeGlobalStorageProvider(primary);
        disk.extract(STONE, 8, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void collidingDurabilityKeysMatchFullNetworkListing(GameTestHelper helper) {
        var firstStack = new ItemStack(Items.DIAMOND_PICKAXE);
        CustomData.update(DataComponents.CUSTOM_DATA, firstStack, tag -> tag.putString("probe", "Aa"));
        var secondStack = new ItemStack(Items.DIAMOND_PICKAXE);
        CustomData.update(DataComponents.CUSTOM_DATA, secondStack, tag -> tag.putString("probe", "BB"));
        var first = Objects.requireNonNull(AEItemKey.of(firstStack));
        var second = Objects.requireNonNull(AEItemKey.of(secondStack));
        helper.assertTrue(!first.equals(second) && first.hashCode() == second.hashCode(), "collision fixture");
        var counter = new KeyCounter();
        counter.add(first, 1);
        counter.add(second, 1);
        equal(counter.get(first), 2L, "AE2 merges the colliding keys");

        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var disk = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(stack, null)), () -> {});
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> mounts.mount(disk, 0));
        disk.insert(first, 1, Actionable.MODULATE, SOURCE);
        assertFullListing(service, first, "first tool");
        disk.insert(second, 1, Actionable.MODULATE, SOURCE);
        assertFullListing(service, first, "both tools");
        disk.extract(first, 1, Actionable.MODULATE, SOURCE);
        assertFullListing(service, second, "remove the first tool");
        disk.extract(second, 1, Actionable.MODULATE, SOURCE);
        assertFullListing(service, second, "remove both tools");
        disk.insert(STONE, 3, Actionable.MODULATE, SOURCE);
        assertFullListing(service, STONE, "ordinary stock after fallback");
        disk.extract(STONE, 3, Actionable.MODULATE, SOURCE);

        var data = new InfinityDataStorage();
        equal(data.getListingVersion(), 0L, "zero-valued tool does not block deltas");
        data.insert(first, 1);
        helper.assertTrue(data.hasFuzzyKeys(), "tool is visible to conservative consumers");
        var loaded = InfinityDataStorage.loadFromNBT(data.serializeNBT(helper.getLevel().registryAccess()),
                helper.getLevel().registryAccess());
        helper.assertTrue(loaded.hasFuzzyKeys(), "loaded tool is visible to conservative consumers");
        equal(loaded.getListingVersion(), 0L, "loaded version starts at zero");
        loaded.extract(first, 1, true);
        equal(loaded.getListingVersion(), 1L, "deltas resume after removing a loaded tool");
        helper.assertTrue(!loaded.hasFuzzyKeys(), "loaded tool count is cleared");
        data.extract(first, 1, true);
        equal(data.getListingVersion(), 2L, "deltas resume after removing the tool");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void fuzzyListingEnumeratesDriveOnce(GameTestHelper helper) {
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var cell = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        var disk = new CountingDrive(cell);
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> mounts.mount(disk, 0));
        var tool = Objects.requireNonNull(AEItemKey.of(new ItemStack(Items.DIAMOND_PICKAXE)));
        disk.insert(tool, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, tool), 1L, "fuzzy stock");
        equal(disk.enumerations, 1, "first fuzzy listing");
        disk.insert(tool, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, tool), 2L, "updated fuzzy stock");
        equal(disk.enumerations, 1, "ordinary fuzzy changes use deltas");
        disk.extract(tool, 2, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, tool), 0L, "removed fuzzy stock");
        equal(disk.enumerations, 2, "removal listing after the backend is cleared");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void distinctDurabilityVariantsResumeDeltasAfterFallback(GameTestHelper helper) {
        var firstStack = new ItemStack(Items.DIAMOND_PICKAXE);
        var secondStack = new ItemStack(Items.DIAMOND_PICKAXE);
        secondStack.setDamageValue(1);
        var first = Objects.requireNonNull(AEItemKey.of(firstStack));
        var second = Objects.requireNonNull(AEItemKey.of(secondStack));
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var cell = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
        var disk = new CountingDrive(cell);
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> mounts.mount(disk, 0));
        disk.insert(first, 1, Actionable.MODULATE, SOURCE);
        disk.insert(second, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, first), 1L, "initial first variant");
        equal(disk.enumerations, 1, "initial full listing");
        disk.insert(first, 1, Actionable.MODULATE, SOURCE);
        disk.insert(second, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, second), 2L, "simultaneous variant changes");
        equal(disk.enumerations, 2, "conservative full listing");
        equal(readAfterTick(service, first), 2L, "fresh snapshot after fallback");
        equal(disk.enumerations, 3, "snapshot rebuilt once");
        disk.insert(first, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, first), 3L, "later incremental change");
        equal(readAfterTick(service, second), 2L, "idle refresh");
        equal(disk.enumerations, 3, "distinct variants continue using deltas");
        disk.extract(first, 3, Actionable.MODULATE, SOURCE);
        disk.extract(second, 2, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void externallyModifiedCounterIsRebuilt(GameTestHelper helper) {
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var disk = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(stack, null)), () -> {});
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> mounts.mount(disk, 0));
        disk.insert(STONE, 4, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 4L, "initial stock");
        var published = service.getCachedInventory();
        published.set(STONE, 99);
        published.set(DIRT, 7);
        for (int i = 0; i < 200; i++) {
            service.onServerEndTick();
            service.getCachedInventory();
        }
        equal(published.get(STONE), 4L, "restored stock");
        equal(published.get(DIRT), 0L, "removed external entry");
        disk.extract(STONE, 4, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void customDriveViewRemainsAuthoritative(GameTestHelper helper) {
        var customStack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var custom = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(customStack, null)),
                () -> {}) {
            @Override
            public void getAvailableStacks(KeyCounter out) {
                super.getAvailableStacks(out);
                out.remove(DIRT);
            }
        };
        var normalStack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var normal = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(normalStack, null)), () -> {});
        var service = new StorageService();
        IStorageProvider customProvider = mounts -> mounts.mount(custom, 10);
        service.addGlobalStorageProvider(customProvider);
        custom.insert(STONE, 2, Actionable.MODULATE, SOURCE);
        custom.insert(DIRT, 3, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, DIRT), 0L, "custom-only filter");
        service.addGlobalStorageProvider(mounts -> mounts.mount(normal, 0));
        normal.insert(DIRT, 4, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, DIRT), 4L, "custom filter with a standard cell");
        custom.insert(DIRT, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, DIRT), 4L, "custom filter after mutation");
        custom.extract(STONE, 2, Actionable.MODULATE, SOURCE);
        custom.extract(DIRT, 4, Actionable.MODULATE, SOURCE);
        normal.extract(DIRT, 4, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void customBasicDriveReadsNetworkPrefix(GameTestHelper helper) {
        var infinityStack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var infinity = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(infinityStack, null)),
                () -> {});
        var basic = Objects.requireNonNull(StorageCells.getCellInventory(AEItems.ITEM_CELL_1K.stack(), null));
        class PrefixDrive extends DriveWatcher implements InfinityCellView {
            PrefixDrive() { super(basic, () -> {}); }
            @Override public boolean eap$hasUnfilteredCellListing() { return false; }
            @Override public void getAvailableStacks(KeyCounter out) {
                if (out.get(STONE) > 0) super.getAvailableStacks(out);
            }
        }
        var custom = new PrefixDrive();
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> {
            mounts.mount(infinity, 10);
            mounts.mount(custom, -10);
        });
        infinity.insert(STONE, 1, Actionable.MODULATE, SOURCE);
        custom.insert(DIRT, 4, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, DIRT), 4L, "custom basic drive sees the preceding cell");
        infinity.extract(STONE, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, DIRT), 0L, "custom basic drive observes prefix removal");
        custom.extract(DIRT, 4, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void collidingKeysAcrossOpaqueMountsKeepNativeOrder(GameTestHelper helper) {
        var firstStack = new ItemStack(Items.DIAMOND_PICKAXE);
        CustomData.update(DataComponents.CUSTOM_DATA, firstStack, tag -> tag.putString("probe", "Aa"));
        var secondStack = new ItemStack(Items.DIAMOND_PICKAXE);
        CustomData.update(DataComponents.CUSTOM_DATA, secondStack, tag -> tag.putString("probe", "BB"));
        var first = Objects.requireNonNull(AEItemKey.of(firstStack));
        var second = Objects.requireNonNull(AEItemKey.of(secondStack));
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var disk = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(stack, null)), () -> {});
        var service = new StorageService();
        var calls = new AtomicInteger();
        var opaque = new MEStorage() {
            @Override
            public void getAvailableStacks(KeyCounter out) {
                calls.incrementAndGet();
                out.add(first, 1);
                out.add(second, 1);
            }

            @Override
            public Component getDescription() {
                return Component.literal("Collision probe");
            }
        };
        service.addGlobalStorageProvider(mounts -> {
            mounts.mount(opaque, 10);
            mounts.mount(disk, 0);
        });
        disk.insert(STONE, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, first), 2L, "opaque collision total");
        equal(calls.get(), 1, "opaque mount is listed once");
        disk.insert(STONE, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, first), 2L, "opaque collision after disk change");
        equal(calls.get(), 2, "opaque mount is listed once on later refresh");
        assertFullListing(service, first, "opaque collision comparison");
        disk.extract(STONE, 2, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void basicAndInfinityCellsFollowNativeKeyOrder(GameTestHelper helper) {
        var firstStack = new ItemStack(Items.DIAMOND_PICKAXE);
        CustomData.update(DataComponents.CUSTOM_DATA, firstStack, tag -> tag.putString("probe", "Aa"));
        var secondStack = new ItemStack(Items.DIAMOND_PICKAXE);
        CustomData.update(DataComponents.CUSTOM_DATA, secondStack, tag -> tag.putString("probe", "BB"));
        var first = Objects.requireNonNull(AEItemKey.of(firstStack));
        var second = Objects.requireNonNull(AEItemKey.of(secondStack));
        for (int priority : List.of(10, -10)) {
            var infinityStack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
            var infinity = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(infinityStack, null)),
                    () -> {});
            var basic = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(AEItems.ITEM_CELL_1K.stack(), null)),
                    () -> {});
            var service = new StorageService();
            service.addGlobalStorageProvider(mounts -> {
                mounts.mount(infinity, 0);
                mounts.mount(basic, priority);
            });
            infinity.insert(STONE, 1, Actionable.MODULATE, SOURCE);
            assertFullListing(service, STONE, "ordinary mixed storage");
            infinity.insert(first, 1, Actionable.MODULATE, SOURCE);
            basic.insert(second, 1, Actionable.MODULATE, SOURCE);
            assertFullListing(service, first, "mixed colliding tools at priority " + priority);
            equal(service.getCachedInventory().get(first), 2L, "mixed collision amount");
            basic.extract(second, 1, Actionable.MODULATE, SOURCE);
            infinity.extract(first, 1, Actionable.MODULATE, SOURCE);
            assertFullListing(service, STONE, "mixed storage after tool removal");
            infinity.extract(STONE, 1, Actionable.MODULATE, SOURCE);
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void retainedFuzzyIndexFollowsNativeSemantics(GameTestHelper helper) {
        var fuzzy = variableTool("AaAa");
        var first = variableTool("BBBB");
        var second = variableTool("AaBB");
        helper.assertTrue(fuzzy.getFuzzySearchMaxValue() > 0 && first.getFuzzySearchMaxValue() == 0
                && second.getFuzzySearchMaxValue() == 0, "dynamic durability fixture");
        helper.assertTrue(!first.equals(second) && first.hashCode() == second.hashCode(), "colliding dynamic durability fixture");
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var disk = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(stack, null)), () -> {});
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> mounts.mount(disk, 0));
        disk.insert(fuzzy, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, fuzzy), 1L, "initial fuzzy index");
        disk.insert(first, 1, Actionable.MODULATE, SOURCE);
        disk.insert(second, 1, Actionable.MODULATE, SOURCE);
        disk.extract(fuzzy, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, first), 2L, "retained fuzzy index merges non-fuzzy keys");
        disk.insert(first, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, first), 3L, "later refresh preserves the retained index");
        disk.extract(first, 2, Actionable.MODULATE, SOURCE);
        disk.extract(second, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, first), 0L, "empty index is removed");
        disk.insert(first, 1, Actionable.MODULATE, SOURCE);
        disk.insert(second, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, first), 1L, "new non-fuzzy index keeps the first key separate");
        equal(readAfterTick(service, second), 1L, "new non-fuzzy index keeps the second key separate");
        disk.extract(first, 1, Actionable.MODULATE, SOURCE);
        disk.extract(second, 1, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void basicCellReplacesCollidingKeyWithoutRetainingTheOldKey(GameTestHelper helper) {
        var oldKey = variableTool("BBBB");
        var newKey = variableTool("AaAa");
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var infinity = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(stack, null)), () -> {});
        var basic = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(AEItems.ITEM_CELL_1K.stack(), null)),
                () -> {});
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> {
            mounts.mount(infinity, 10);
            mounts.mount(basic, 0);
        });
        infinity.insert(STONE, 1, Actionable.MODULATE, SOURCE);
        basic.insert(oldKey, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, oldKey), 1L, "initial non-fuzzy key");
        basic.extract(oldKey, 1, Actionable.MODULATE, SOURCE);
        basic.insert(newKey, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, oldKey), 0L, "old key is absent from the retained unordered index");
        equal(service.getCachedInventory().get(newKey), 1L, "replacement fuzzy key");
        basic.extract(newKey, 1, Actionable.MODULATE, SOURCE);
        infinity.extract(STONE, 1, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void remountRetainsExistingVariantIndexType(GameTestHelper helper) {
        for (boolean fuzzyFirst : List.of(true, false)) {
            var fuzzy = variableTool("AaAa");
            var ordinary = variableTool("ordinary");
            var first = fuzzyFirst ? fuzzy : ordinary;
            var second = fuzzyFirst ? ordinary : fuzzy;
            var firstStack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
            var secondStack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
            var firstDisk = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(firstStack, null)), () -> {});
            var secondDisk = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(secondStack, null)), () -> {});
            var service = new StorageService();
            IStorageProvider firstProvider = mounts -> mounts.mount(firstDisk, 0);
            IStorageProvider secondProvider = mounts -> mounts.mount(secondDisk, 0);
            firstDisk.insert(first, 1, Actionable.MODULATE, SOURCE);
            secondDisk.insert(second, 1, Actionable.MODULATE, SOURCE);
            service.addGlobalStorageProvider(firstProvider);
            equal(readAfterTick(service, first), 1L, "initial index source");
            service.removeGlobalStorageProvider(firstProvider);
            service.addGlobalStorageProvider(secondProvider);
            equal(readAfterTick(service, second), 1L, "replacement mount");
            var index = ((KeyCounterAccessor) (Object) service.getCachedInventory())
                    .eap$getVariantIndexes().get(second.getPrimaryKey());
            equal(index instanceof FuzzyVariantIndex, fuzzyFirst, "variant index survives the remount");
            firstDisk.extract(first, 1, Actionable.MODULATE, SOURCE);
            secondDisk.extract(second, 1, Actionable.MODULATE, SOURCE);
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void opaqueMountCanLeaveFuzzyIndexWithoutFuzzyKeys(GameTestHelper helper) {
        var fuzzy = markedFuzzyTool();
        var first = variableTool("BBBB");
        var second = variableTool("AaBB");
        helper.assertTrue(fuzzy.hashCode() != first.hashCode(), "fuzzy marker remains a distinct index entry");
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var disk = new DriveWatcher(Objects.requireNonNull(StorageCells.getCellInventory(stack, null)), () -> {});
        var opaque = new MEStorage() {
            @Override public void getAvailableStacks(KeyCounter out) {
                out.add(fuzzy, 1);
                out.add(first, 1);
                out.add(second, 1);
                out.remove(fuzzy);
            }
            @Override public Component getDescription() { return Component.literal("Fuzzy index probe"); }
        };
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> {
            mounts.mount(opaque, 10);
            mounts.mount(disk, 0);
        });
        disk.insert(second, 1, Actionable.MODULATE, SOURCE);
        assertFullListing(service, first, "opaque retained fuzzy index");
        equal(service.getCachedInventory().get(first), 3L, "opaque and disk collision total");
        disk.extract(second, 1, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    private static AEItemKey markedFuzzyTool() {
        var fuzzyStack = new ItemStack(Items.STICK);
        fuzzyStack.set(DataComponents.MAX_DAMAGE, 64);
        CustomData.update(DataComponents.CUSTOM_DATA, fuzzyStack, tag -> tag.putString("probe", "AaAa"));
        CustomData.update(DataComponents.CUSTOM_DATA, fuzzyStack, tag -> tag.putInt("marker", 42));
        return Objects.requireNonNull(AEItemKey.of(fuzzyStack));
    }

    private static AEItemKey variableTool(String probe) {
        var stack = new ItemStack(Items.STICK);
        if (probe.equals("AaAa")) {
            stack.set(DataComponents.MAX_DAMAGE, 64);
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putString("probe", probe));
        return Objects.requireNonNull(AEItemKey.of(stack));
    }

    private static void assertFullListing(StorageService service, AEKey key, String detail) {
        service.onServerEndTick();
        var actual = service.getCachedInventory();
        var expected = new KeyCounter();
        service.getInventory().getAvailableStacks(expected);
        equal(actual.get(key), expected.get(key), detail + " amount");
        equal(actual.keySet(), expected.keySet(), detail + " representative keys");
    }

    private static long readAfterTick(StorageService service, AEKey key) {
        service.onServerEndTick();
        return service.getCachedInventory().get(key);
    }

    private static final class CountingDrive extends DriveWatcher implements InfinityCellView {
        private int enumerations;
        private boolean filtered;

        private CountingDrive(InfinityBigIntegerCellInventory cell) {
            super(cell, () -> {});
        }

        @Override
        public void setExtractFiltering(boolean filterOnExtraction, boolean filterAvailableContents) {
            super.setExtractFiltering(filterOnExtraction, filterAvailableContents);
            filtered = filterAvailableContents;
        }

        @Override
        public boolean eap$hasUnfilteredCellListing() {
            return !filtered;
        }

        @Override
        public void getAvailableStacks(KeyCounter out) {
            enumerations++;
            super.getAvailableStacks(out);
        }
    }

    @GameTest(template = "machine_batch_test")
    public static void changedPrefixIndexInvalidatesMixedSnapshot(GameTestHelper helper) {
        var first = variableTool("BBBB");
        var second = variableTool("AaBB");
        var fuzzy = markedFuzzyTool();
        var useFuzzy = new AtomicBoolean(false);
        try (var grid = new ProbeGrid(helper)) {
            grid.insert(second, 1);
            grid.mountOpaque(10, out -> {
                out.removeEmptySubmaps();
                if (useFuzzy.get()) {
                    out.add(fuzzy, 1);
                }
                out.add(first, 1);
                if (useFuzzy.get()) {
                    out.remove(fuzzy);
                }
            });
            equal(readAfterTick(grid.service, first), 1L, "ordinary index");
            equal(grid.service.getCachedInventory().get(second), 1L, "separate second key");
            useFuzzy.set(true);
            assertFullListing(grid.service, first, "same prefix with a fuzzy index");
            equal(grid.service.getCachedInventory().get(first), 2L, "merged prefix and tail");
            useFuzzy.set(false);
            equal(readAfterTick(grid.service, first), 1L, "restored ordinary index");
            equal(grid.service.getCachedInventory().get(second), 1L, "restored second key");
            grid.disk.extract(second, 1, Actionable.MODULATE, SOURCE);
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void opaqueBasicAndMultipleDrivesUseDeltas(GameTestHelper helper) {
        var first = new CountingDrive((InfinityBigIntegerCellInventory) Objects.requireNonNull(
                StorageCells.getCellInventory(ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance(), null)));
        var second = new CountingDrive((InfinityBigIntegerCellInventory) Objects.requireNonNull(
                StorageCells.getCellInventory(ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance(), null)));
        var basic = new DriveWatcher(Objects.requireNonNull(
                StorageCells.getCellInventory(AEItems.ITEM_CELL_1K.stack(), null)), () -> {});
        var quantity = new AtomicInteger(1);
        var opaque = new MEStorage() {
            @Override public void getAvailableStacks(KeyCounter out) { out.add(STONE, quantity.get()); }
            @Override public Component getDescription() { return Component.literal("Mixed listing probe"); }
        };
        var service = new StorageService();
        service.addGlobalStorageProvider(mounts -> {
            mounts.mount(opaque, 30);
            mounts.mount(first, 20);
            mounts.mount(basic, 10);
            mounts.mount(second, 0);
        });
        first.insert(STONE, 2, Actionable.MODULATE, SOURCE);
        basic.insert(STONE, 4, Actionable.MODULATE, SOURCE);
        second.insert(STONE, 8, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 15L, "combined stock");
        equal(readAfterTick(service, STONE), 15L, "idle stock");
        first.insert(STONE, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 16L, "one changed disk");
        basic.extract(STONE, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 15L, "changed ordinary disk");
        quantity.set(3);
        equal(readAfterTick(service, STONE), 17L, "changed external mount");
        first.insert(STONE, Long.MAX_VALUE, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), Long.MAX_VALUE, "mixed saturation");
        first.extract(STONE, Long.MAX_VALUE, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 17L, "recovered exact stock");
        equal(first.enumerations, 1, "changed disk uses deltas");
        equal(second.enumerations, 1, "unchanged disk keeps its snapshot");
        first.extract(STONE, 3, Actionable.MODULATE, SOURCE);
        second.extract(STONE, 8, Actionable.MODULATE, SOURCE);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void stableOpaquePrefixReusesFuzzyTail(GameTestHelper helper) {
        var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
        var disk = new CountingDrive((InfinityBigIntegerCellInventory) Objects.requireNonNull(
                StorageCells.getCellInventory(stack, null)));
        var calls = new AtomicInteger();
        var amount = new AtomicInteger(2);
        var opaque = new MEStorage() {
            @Override
            public void getAvailableStacks(KeyCounter out) {
                calls.incrementAndGet();
                equal(out.get(STONE), 0L, "prefix remains independent of the tail");
                out.add(STONE, amount.get());
            }

            @Override
            public Component getDescription() {
                return Component.literal("Changing prefix");
            }
        };
        var service = new StorageService();
        var tool = AEItemKey.of(Items.DIAMOND_PICKAXE);
        disk.insert(STONE, 10, Actionable.MODULATE, SOURCE);
        disk.insert(tool, 1, Actionable.MODULATE, SOURCE);
        service.addGlobalStorageProvider(mounts -> {
            mounts.mount(opaque, 10);
            mounts.mount(disk, 0);
        });
        for (int refresh = 0; refresh < 6; refresh++) {
            equal(readAfterTick(service, STONE), 12L, "mixed stock");
            equal(service.getCachedInventory().get(tool), 1L, "fuzzy tail");
        }
        equal(calls.get(), 6, "opaque mount must execute exactly once per refresh");
        equal(disk.enumerations, 1, "stable fuzzy tail reuses the combined result");
        amount.set(3);
        equal(readAfterTick(service, STONE), 13L, "changed prefix");
        disk.insert(STONE, 2, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 15L, "changed disk");
        disk.extract(STONE, 12, Actionable.MODULATE, SOURCE);
        disk.extract(tool, 1, Actionable.MODULATE, SOURCE);
        equal(readAfterTick(service, STONE), 3L, "cleared tail");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void opaqueMountReadsPublishedPrefix(GameTestHelper helper) {
        for (int priority : List.of(10, -10)) {
            try (var grid = new ProbeGrid(helper)) {
                grid.insert(STONE, 7);
                var prefixes = new ArrayList<Long>();
                grid.mountOpaque(priority, out -> {
                    var published = grid.service.getCachedInventory();
                    helper.assertTrue(out == published, "Opaque mount must receive the published KeyCounter");
                    long prefix = published.get(STONE);
                    prefixes.add(prefix);
                    if (prefix > 0) {
                        out.add(DIRT, 1);
                    }
                });
                long expectedPrefix = priority > 0 ? 0 : 7;
                long expectedDirt = priority > 0 ? 0 : 1;
                for (int refresh = 0; refresh < 2; refresh++) {
                    grid.service.onServerEndTick();
                    var published = grid.service.getCachedInventory();
                    equal(published.get(STONE), 7L, "disk amount");
                    equal(published.get(DIRT), expectedDirt, "opaque contribution at priority " + priority);
                }
                equal(prefixes, List.of(expectedPrefix, expectedPrefix), "prefixes at priority " + priority);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void nestedListingRestoresOuterSnapshot(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            var armed = new AtomicBoolean();
            var nestedReads = new ArrayList<Long>();
            grid.mountOpaque(10, out -> {
                if (armed.getAndSet(false)) {
                    grid.service.invalidateCache();
                    nestedReads.add(grid.service.getCachedInventory().get(STONE));
                }
            });
            grid.insert(STONE, 7);
            grid.service.onServerEndTick();
            var published = grid.service.getCachedInventory();
            equal(published.get(STONE), 7L, "initial published amount");
            grid.events.clear();
            armed.set(true);

            grid.service.onServerEndTick();
            equal(nestedReads, List.of(0L), "nested read while mounts are in use");
            equal(published.get(STONE), 7L, "outer publication before any further cache read");
            helper.assertTrue(grid.events.isEmpty(), "Nested reads must not publish a transient removal");
            grid.events.clear();
            grid.service.onServerEndTick();
            equal(published.get(STONE), 7L, "following idle tick");
            helper.assertTrue(grid.events.isEmpty(), "The next refresh must keep the same watcher amounts");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void nestedFuzzyListingRestoresOuterPrefix(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            var tool = Objects.requireNonNull(AEItemKey.of(new ItemStack(Items.DIAMOND_PICKAXE)));
            grid.insert(STONE, 7);
            grid.insert(tool, 1);
            var armed = new AtomicBoolean();
            var nested = new ArrayList<Long>();
            var calls = new AtomicInteger();
            grid.mountOpaque(-10, out -> {
                calls.incrementAndGet();
                if (armed.getAndSet(false)) {
                    grid.service.invalidateCache();
                    var nestedInventory = grid.service.getCachedInventory();
                    helper.assertTrue(nestedInventory == out, "nested read returns the shared AE2 counter");
                    nested.add(nestedInventory.get(STONE));
                }
            });
            grid.service.onServerEndTick();
            var actual = grid.service.getCachedInventory();
            int before = calls.get();
            armed.set(true);
            grid.service.onServerEndTick();
            equal(nested, List.of(7L), "nested read preserves the shared prefix");
            equal(actual.get(STONE), 7L, "outer prefix after nested listing");
            equal(actual.get(tool), 1L, "outer tool after nested listing");
            equal(calls.get(), before + 1, "opaque mount is not repeated during the outer refresh");
            equal(grid.service.getCachedInventory().get(STONE), 7L, "deferred refresh keeps the amount");
            grid.disk.extract(tool, 1, Actionable.MODULATE, SOURCE);
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void nestedWatcherCanRemoveTheNotifiedKey(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            grid.insert(STONE, 1);
            grid.onChange = (key, amount) -> {
                if (amount == 1) {
                    equal(grid.disk.extract(key, 1, Actionable.MODULATE, SOURCE), 1L, "remove notified item");
                    grid.service.invalidateCache();
                    equal(grid.service.getCachedInventory().get(key), 0L, "nested removal");
                }
            };
            equal(readAfterTick(grid.service, STONE), 0L, "published removal");
            equal(readAfterTick(grid.service, STONE), 0L, "removal after idle refresh");
            equal(grid.amountsFor(STONE), List.of(1L, 0L), "same key notifications");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void nestedWatcherSuppressesStaleEvent(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            grid.insert(STONE, 1);
            grid.insert(DIRT, 1);
            grid.onChange = (key, amount) -> {
                if (grid.events.size() == 1) {
                    equal(amount, 1L, "first watcher notification");
                    var other = STONE.equals(key) ? DIRT : STONE;
                    equal(grid.service.getCachedInventory().get(other), 1L, "other key before mutation");
                    grid.insert(other, 1);
                    grid.service.invalidateCache();
                    equal(grid.service.getCachedInventory().get(other), 2L, "nested watcher publication");
                }
            };

            grid.service.onServerEndTick();
            helper.assertTrue(!grid.events.isEmpty(), "The watcher must trigger the nested refresh");
            var first = grid.events.get(0).key();
            var other = STONE.equals(first) ? DIRT : STONE;
            equal(grid.amountsFor(other), List.of(2L), "notifications for the key changed by the watcher");
            var published = grid.service.getCachedInventory();
            equal(published.get(first), 1L, "unchanged key after reentry");
            equal(published.get(other), 2L, "changed key after reentry");
            int notifications = grid.events.size();
            grid.service.onServerEndTick();
            equal(grid.events.size(), notifications, "notification count after an idle refresh");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void failedWatcherRetriesUncommittedAmounts(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            grid.insert(STONE, 2);
            grid.insert(DIRT, 3);
            var injected = new IllegalStateException("injected first watcher failure");
            var failNext = new AtomicBoolean(true);
            grid.onChange = (key, amount) -> {
                if (failNext.getAndSet(false)) {
                    throw injected;
                }
            };
            try {
                grid.service.onServerEndTick();
                helper.fail("The first watcher exception must propagate");
            } catch (RuntimeException failure) {
                if (failure != injected) {
                    throw failure;
                }
            }
            equal(grid.events.size(), 1, "callbacks attempted before failure");
            grid.events.clear();
            grid.service.onServerEndTick();
            equal(grid.amountsFor(STONE), List.of(2L), "retried stone notifications");
            equal(grid.amountsFor(DIRT), List.of(3L), "retried dirt notifications");
            var published = grid.service.getCachedInventory();
            equal(published.get(STONE), 2L, "stone after retry");
            equal(published.get(DIRT), 3L, "dirt after retry");
            grid.events.clear();
            grid.service.onServerEndTick();
            helper.assertTrue(grid.events.isEmpty(), "Successful retry must commit both watcher amounts");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void watcherCannotChangeTheDeltaBaseline(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            grid.onChange = (key, amount) -> grid.service.getCachedInventory().set(key, 99);
            grid.insert(STONE, 4);
            grid.service.onServerEndTick();

            grid.onChange = (key, amount) -> {};
            grid.insert(STONE, 1);
            equal(readAfterTick(grid.service, STONE), 5L, "next delta uses the actual previous amount");
            equal(grid.amountsFor(STONE), List.of(4L, 5L), "watchers receive actual amounts");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void collidingAmountsSaturateOnFullListing(GameTestHelper helper) {
        var firstStack = new ItemStack(Items.DIAMOND_PICKAXE);
        var secondStack = new ItemStack(Items.DIAMOND_PICKAXE);
        CustomData.update(DataComponents.CUSTOM_DATA, firstStack, tag -> tag.putString("probe", "Aa"));
        CustomData.update(DataComponents.CUSTOM_DATA, secondStack, tag -> tag.putString("probe", "BB"));
        var first = Objects.requireNonNull(AEItemKey.of(firstStack));
        var second = Objects.requireNonNull(AEItemKey.of(secondStack));
        helper.assertTrue(!first.equals(second) && first.hashCode() == second.hashCode(), "collision fixture");

        var cellData = new InfinityDataStorage();
        cellData.insert(first, Long.MAX_VALUE);
        cellData.insert(second, 1);
        var listing = new KeyCounter();
        cellData.addAvailableStacks(listing);
        equal(listing.size(), 1, "fuzzy index merges the two keys");
        equal(listing.get(first), Long.MAX_VALUE, "listing quantity saturates");
        equal(cellData.getListedAmount(first), Long.MAX_VALUE, "first stored amount");
        equal(cellData.getListedAmount(second), 1L, "second stored amount");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void idleLargeNetworkDoesNotEnumerateItsCells(GameTestHelper helper) {
        int diskCount = 37;
        int variantsPerDisk = 64;
        var service = new StorageService();
        var disks = new ArrayList<CountingDrive>();
        var keys = new ArrayList<List<AEKey>>();
        try {
            for (int diskIndex = 0; diskIndex < diskCount; diskIndex++) {
                var cellStack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
                var cell = (InfinityBigIntegerCellInventory) Objects.requireNonNull(
                        StorageCells.getCellInventory(cellStack, null));
                var disk = new CountingDrive(cell);
                disks.add(disk);
                var diskKeys = new ArrayList<AEKey>();
                keys.add(diskKeys);
                int marker = diskIndex;
                for (int variant = 0; variant < variantsPerDisk; variant++) {
                    var tool = new ItemStack(Items.DIAMOND_PICKAXE);
                    tool.setDamageValue(variant);
                    CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> tag.putInt("disk", marker));
                    var key = Objects.requireNonNull(AEItemKey.of(tool));
                    diskKeys.add(key);
                    equal(disk.insert(key, 1, Actionable.MODULATE, SOURCE), 1L, "populate disk");
                }
            }
            service.addGlobalStorageProvider(mounts -> disks.forEach(disk -> mounts.mount(disk, 0)));
            var changedKey = keys.getFirst().getFirst();
            equal(readAfterTick(service, changedKey), 1L, "initial amount");
            equal(service.getCachedInventory().size(), diskCount * variantsPerDisk, "initial key count");
            for (int tick = 0; tick < 205; tick++) {
                equal(readAfterTick(service, changedKey), 1L, "idle amount");
            }
            disks.getFirst().insert(changedKey, 1, Actionable.MODULATE, SOURCE);
            equal(readAfterTick(service, changedKey), 2L, "one changed key");
            for (var disk : disks) {
                equal(disk.enumerations, 1, "one initial listing per disk");
            }
        } finally {
            for (int index = 0; index < disks.size(); index++) {
                for (var key : keys.get(index)) {
                    disks.get(index).extract(key, Long.MAX_VALUE, Actionable.MODULATE, SOURCE);
                }
            }
        }
        helper.succeed();
    }

    private static void equal(Object actual, Object expected, String detail) {
        if (!Objects.equals(actual, expected)) {
            throw new AssertionError(detail + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private record Change(AEKey key, long amount) {}

    private static final class ProbeGrid implements IStorageWatcherNode, AutoCloseable {
        private final GameTestHelper helper;
        private final DriveWatcher disk;
        private final IManagedGridNode node;
        private final StorageService service;
        private final List<Change> events = new ArrayList<>();
        private ObjLongConsumer<AEKey> onChange = (key, amount) -> {};
        private IStorageProvider opaque;
        private boolean includeDisk = true;

        ProbeGrid(GameTestHelper helper) {
            this.helper = helper;
            equal(ModList.get().isLoaded("neoecoae"), Boolean.getBoolean("extendedae_plus.test.neoeco"),
                    "NeoECO listing test profile");
            var stack = ModItems.INFINITY_BIGINTEGER_CELL_ITEM.get().getDefaultInstance();
            var cell = StorageCells.getCellInventory(stack, null);
            helper.assertTrue(cell instanceof InfinityBigIntegerCellInventory, "Expected the EAP infinity cell");
            disk = new DriveWatcher(Objects.requireNonNull(cell), () -> {});
            node = GridHelper.createManagedNode(this, (owner, gridNode) -> {});
            node.addService(IStorageWatcherNode.class, this);
            node.addService(IStorageProvider.class, mounts -> {
                if (includeDisk) {
                    mounts.mount(disk, 0);
                }
            });
            node.create(helper.getLevel(), null);
            service = (StorageService) Objects.requireNonNull(node.getGrid()).getStorageService();
            service.getCachedInventory();
        }

        void mountOpaque(int priority, Consumer<KeyCounter> collect) {
            var inventory = new MEStorage() {
                @Override
                public void getAvailableStacks(KeyCounter out) {
                    collect.accept(out);
                }

                @Override
                public Component getDescription() {
                    return Component.literal("Opaque probe storage");
                }
            };
            opaque = mounts -> mounts.mount(inventory, priority);
            service.addGlobalStorageProvider(opaque);
        }

        void insert(AEKey key, long amount) {
            equal(disk.insert(key, amount, Actionable.MODULATE, SOURCE), amount, "inserted " + key);
        }

        List<Long> amountsFor(AEKey key) {
            return events.stream().filter(event -> key.equals(event.key())).map(Change::amount).toList();
        }

        @Override
        public void updateWatcher(IStackWatcher watcher) {
            watcher.add(STONE);
            watcher.add(DIRT);
        }

        @Override
        public void onStackChange(AEKey key, long amount) {
            events.add(new Change(key, amount));
            onChange.accept(key, amount);
        }

        @Override
        public void close() {
            if (opaque != null) {
                service.removeGlobalStorageProvider(opaque);
            }
            node.destroy();
            disk.extract(STONE, Long.MAX_VALUE, Actionable.MODULATE, SOURCE);
            disk.extract(DIRT, Long.MAX_VALUE, Actionable.MODULATE, SOURCE);
        }
    }
}
