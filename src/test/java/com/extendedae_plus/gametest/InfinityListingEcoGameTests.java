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
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.me.service.StorageService;
import appeng.me.storage.DriveWatcher;
import cn.dancingsnow.neoecoae.storage.NetworkInventoryCache;
import cn.dancingsnow.neoecoae.storage.StorageListingDelta;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory;
import com.extendedae_plus.init.ModItems;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;

@GameTestHolder("eap_machine_batch_test")
@PrefixGameTestTemplate(false)
public final class InfinityListingEcoGameTests {
    private static final AEKey STONE = AEItemKey.of(Items.STONE);
    private static final AEKey DIRT = AEItemKey.of(Items.DIRT);
    private static final IActionSource SOURCE = IActionSource.empty();

    @GameTest(template = "machine_batch_test")
    public static void ecoDriveFallsBackToFullListing(GameTestHelper helper) throws ReflectiveOperationException {
        helper.assertTrue(ModList.get().isLoaded("neoecoae"), "NeoECO must be loaded");
        var position = new BlockPos(2, 1, 2);
        helper.setBlock(position, AEBlocks.DRIVE.block());
        var drive = (DriveBlockEntity) helper.getBlockEntity(position);
        var stack = ModItems.INFINITY_BIGINTEGER_CELL.get().getDefaultInstance();
        drive.getInternalInventory().setItemDirect(0, stack);
        var update = DriveBlockEntity.class.getDeclaredMethod("updateStateForSlot", int.class);
        update.setAccessible(true);
        update.invoke(drive, 0);
        var disk = (DriveWatcher) Objects.requireNonNull(drive.getCellInventory(0));
        var cell = (InfinityBigIntegerCellInventory) disk.getCell();
        helper.assertTrue(disk.getClass() == DriveWatcher.class, "drive must retain the native watcher");
        helper.assertTrue(!(cell instanceof StorageListingDelta), "cell must not implement the ECO listing interface");
        helper.assertTrue(!(disk instanceof StorageListingDelta), "drive must not implement the ECO listing interface");
        var cache = new CacheProbe(disk);
        cache.refresh(0, 1);
        cache.refresh(0, 2);
        disk.insert(STONE, 4, Actionable.MODULATE, SOURCE);
        cache.refresh(4, 3);
        disk.insert(STONE, 5, Actionable.SIMULATE, SOURCE);
        cache.refresh(4, 4);
        disk.insert(STONE, 6, Actionable.MODULATE, SOURCE);
        cache.refresh(10, 5);
        disk.extract(STONE, 3, Actionable.MODULATE, SOURCE);
        cache.refresh(7, 6);
        disk.setAllowExtraction(false);
        disk.setExtractFiltering(true, true);
        cache.refresh(0, 7);
        disk.setAllowExtraction(true);
        disk.setExtractFiltering(false, false);
        cache.refresh(7, 8);
        disk.extract(STONE, 7, Actionable.MODULATE, SOURCE);
        cache.refresh(0, 9);
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void ecoMixedListingPreservesPrefixAndSaturates(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            grid.insert(STONE, Long.MAX_VALUE);
            var external = new MEStorage() {
                @Override
                public void getAvailableStacks(KeyCounter out) {
                    equal(out.get(STONE), Long.MAX_VALUE, "preceding disk remains visible");
                    out.add(STONE, 1);
                    equal(out.get(STONE), Long.MAX_VALUE, "saturated external addition");
                }

                @Override public Component getDescription() { return Component.literal("Saturation probe"); }
            };
            IStorageProvider provider = mounts -> mounts.mount(external, -10);
            grid.service.addGlobalStorageProvider(provider);
            grid.service.onServerEndTick();
            equal(grid.service.getCachedInventory().get(STONE), Long.MAX_VALUE, "cached saturated total");
            equal(grid.service.getInventory().getAvailableStacks().get(STONE), Long.MAX_VALUE, "direct saturated total");
            grid.service.removeGlobalStorageProvider(provider);
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void ecoNetworkMatchesNativeCollidingKeys(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            var firstStack = new ItemStack(Items.DIAMOND_PICKAXE);
            firstStack.getOrCreateTag().putString("probe", "Aa");
            var secondStack = new ItemStack(Items.DIAMOND_PICKAXE);
            secondStack.getOrCreateTag().putString("probe", "BB");
            var first = Objects.requireNonNull(AEItemKey.of(firstStack));
            var second = Objects.requireNonNull(AEItemKey.of(secondStack));
            helper.assertTrue(!first.equals(second) && first.hashCode() == second.hashCode(), "collision fixture");
            grid.insert(first, 1);
            var other = new MEStorage() {
                @Override public void getAvailableStacks(KeyCounter out) { out.add(second, 1); }
                @Override public Component getDescription() {
                    return Component.literal("Collision probe");
                }
            };
            IStorageProvider provider = mounts -> mounts.mount(other, -10);
            grid.service.addGlobalStorageProvider(provider);
            grid.service.onServerEndTick();
            var actual = grid.service.getCachedInventory();
            var expected = new KeyCounter();
            grid.service.getInventory().getAvailableStacks(expected);
            equal(actual.get(first), expected.get(first), "ECO mixed-mount collision");
            equal(actual.get(first), 2L, "merged collision amount");
            equal(actual.keySet(), expected.keySet(), "ECO collision representative");
            grid.service.removeGlobalStorageProvider(provider);
            grid.disk.extract(first, 1, Actionable.MODULATE, SOURCE);
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void ecoNestedWatcherSuppressesStaleNotification(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            grid.insert(STONE, 1);
            grid.insert(DIRT, 1);
            grid.onChange = (key, amount) -> {
                if (grid.events.size() == 1) {
                    equal(amount, 1L, "first notification");
                    var other = STONE.equals(key) ? DIRT : STONE;
                    equal(grid.service.getCachedInventory().get(other), 1L, "other key before mutation");
                    grid.insert(other, 1);
                    grid.service.invalidateCache();
                    equal(grid.service.getCachedInventory().get(other), 2L, "nested publication");
                }
            };
            grid.service.onServerEndTick();
            helper.assertTrue(!grid.events.isEmpty(), "watcher must trigger");
            var first = grid.events.get(0).key();
            var other = STONE.equals(first) ? DIRT : STONE;
            equal(grid.amountsFor(other), List.of(2L), "nested notifications");
            equal(grid.service.getCachedInventory().get(other), 2L, "final amount");
            int count = grid.events.size();
            grid.service.onServerEndTick();
            equal(grid.events.size(), count, "idle refresh notifications");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void ecoFailedWatcherRetriesNotification(GameTestHelper helper) {
        try (var grid = new ProbeGrid(helper)) {
            grid.insert(STONE, 2);
            grid.insert(DIRT, 3);
            var injected = new IllegalStateException("injected watcher failure");
            var failNext = new AtomicBoolean(true);
            grid.onChange = (key, amount) -> {
                if (failNext.getAndSet(false)) {
                    throw injected;
                }
            };
            try {
                grid.service.onServerEndTick();
                helper.fail("watcher failure must propagate");
            } catch (RuntimeException failure) {
                if (failure != injected) throw failure;
            }
            equal(grid.events.size(), 1, "first notification attempt");
            grid.events.clear();
            grid.service.onServerEndTick();
            equal(grid.amountsFor(STONE), List.of(2L), "retried stone");
            equal(grid.amountsFor(DIRT), List.of(3L), "retried dirt");
            grid.events.clear();
            grid.service.onServerEndTick();
            helper.assertTrue(grid.events.isEmpty(), "successful retry must commit notifications");
        }
        helper.succeed();
    }

    private static void equal(Object actual, Object expected, String detail) {
        if (!Objects.equals(actual, expected)) {
            throw new AssertionError(detail + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static final class CacheProbe {
        private final NetworkInventoryCache cache = new NetworkInventoryCache();
        private final KeyCounter published = new KeyCounter();
        private final Object2LongOpenHashMap<AEKey> amounts = new Object2LongOpenHashMap<>();
        private final NetworkInventoryCache.Mounts mounts;
        private int enumerations;

        private CacheProbe(DriveWatcher disk) {
            mounts = new NetworkInventoryCache.Mounts() {
                @Override
                public long neoecoae$mountGeneration() { return 0; }

                @Override
                public boolean neoecoae$withMounts(Consumer<List<MEStorage>> consumer) {
                    consumer.accept(List.of(disk));
                    return true;
                }

                @Override
                public boolean neoecoae$distinctMountsGuaranteed() { return true; }
            };
        }

        private void refresh(long amount, int fullListings) {
            if (!cache.refresh(mounts, published, amounts, (key, value) -> {}, (inventory, result) -> {
                enumerations++;
                inventory.getAvailableStacks(result);
            })) {
                throw new AssertionError("ECO cache refresh failed");
            }
            equal(published.get(STONE), amount, "published amount");
            equal(enumerations, fullListings, "full listing count");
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

        private ProbeGrid(GameTestHelper helper) {
            this.helper = helper;
            helper.assertTrue(ModList.get().isLoaded("neoecoae"), "NeoECO must be loaded");
            var stack = ModItems.INFINITY_BIGINTEGER_CELL.get().getDefaultInstance();
            var cell = (InfinityBigIntegerCellInventory) Objects.requireNonNull(StorageCells.getCellInventory(stack, null));
            disk = new DriveWatcher(cell, () -> {});
            node = GridHelper.createManagedNode(this, (owner, gridNode) -> {});
            node.addService(IStorageWatcherNode.class, this);
            node.addService(IStorageProvider.class, mounts -> mounts.mount(disk, 0));
            node.create(helper.getLevel(), null);
            service = (StorageService) Objects.requireNonNull(node.getGrid()).getStorageService();
            service.getCachedInventory();
        }

        private void insert(AEKey key, long amount) {
            equal(disk.insert(key, amount, Actionable.MODULATE, SOURCE), amount, "inserted amount");
        }

        private List<Long> amountsFor(AEKey key) {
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
            node.destroy();
            disk.extract(STONE, Long.MAX_VALUE, Actionable.MODULATE, SOURCE);
            disk.extract(DIRT, Long.MAX_VALUE, Actionable.MODULATE, SOURCE);
        }
    }
}
