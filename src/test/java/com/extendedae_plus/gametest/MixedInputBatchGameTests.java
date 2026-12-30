package com.extendedae_plus.gametest;

import appeng.api.AECapabilities;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.AEKeySlotFilter;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import appeng.helpers.externalstorage.GenericStackInv;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.util.smartDoubling.ActualInputPlan;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets;
import com.mojang.logging.LogUtils;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.INPUT_FACE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.countItems;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = "extendedae_plus")
public final class MixedInputBatchGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TEMPLATE = "machine_batch_test";
    private static final AEItemKey IRON = AEItemKey.of(Items.IRON_INGOT);
    private static final AEItemKey REDSTONE = AEItemKey.of(Items.REDSTONE);
    private static final AEFluidKey WATER = AEFluidKey.of(Fluids.WATER);
    private static final AEFluidKey LAVA = AEFluidKey.of(Fluids.LAVA);
    private static final GenericStack OUTPUT = new GenericStack(AEItemKey.of(Items.COMPASS), 1);
    private static final Map<BlockEntity, Handlers> MACHINES = new WeakHashMap<>();

    @SubscribeEvent
    public static void registerMachine(RegisterCapabilitiesEvent event) {
        event.registerBlock(Capabilities.ItemHandler.BLOCK, (level, pos, state, blockEntity, side) -> {
            var machine = MACHINES.get(blockEntity);
            return machine == null ? null : machine.items;
        }, Blocks.STRUCTURE_BLOCK);
        event.registerBlock(Capabilities.FluidHandler.BLOCK, (level, pos, state, blockEntity, side) -> {
            var machine = MACHINES.get(blockEntity);
            return machine == null ? null : machine.fluids;
        }, Blocks.STRUCTURE_BLOCK);
        event.registerBlock(AECapabilities.GENERIC_INTERNAL_INV, (level, pos, state, blockEntity, side) -> {
            var machine = MACHINES.get(blockEntity);
            return machine == null ? null : machine.shared;
        }, Blocks.STRUCTURE_BLOCK);
    }

    @GameTest(template = TEMPLATE, batch = "actual_input_plan", timeoutTicks = 600)
    public static void adaptedBatchUsesTheSameCapacityAndCommitPlan(GameTestHelper helper) {
        var retained = AEItemKey.of(Items.REDSTONE);
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK,
                List.of(new GenericStack(IRON, 1), new GenericStack(retained, 1)),
                OUTPUT, 4);
        var inventory = new ItemStackHandler(1) {
            @Override
            public int getSlotLimit(int slot) {
                return 4;
            }

            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return IRON.matches(stack);
            }
        };
        MACHINES.put(network.target(), new Handlers(inventory, null, null));
        helper.getLevel().invalidateCapabilities(network.target().getBlockPos());
        var settled = new AtomicInteger();
        var inputAdapter = new ProviderBatchTargets.InputAdapter() {
            @Override
            public ActualInputPlan plan(Direction side, KeyCounter[] held) {
                return ActualInputPlan.of(Map.of(IRON, held == null ? 1L : 4L),
                        Map.of(retained, 1L), Map.of(OUTPUT.what(), 1L));
            }

            @Override
            public void accepted(ActualInputPlan plan) {
                settled.incrementAndGet();
            }
        };
        helper.startSequence().thenExecute(() -> {
            var logic = network.providerLogic();
            var pattern = logic.getAvailablePatterns().iterator().next();
            var side = INPUT_FACE.getOpposite();
            var held = new KeyCounter();
            held.add(IRON, 4);
            var capacity = ProviderBatchTargets.capacity(network.providerBlockEntity(), logic.getConfigManager(),
                    (ISmartDoublingHolder) logic, () -> Set.of(side), ignored -> null, false, Set.of(),
                    pattern, 8, false, inputAdapter);
            helper.assertTrue(capacity.copies() == 4, "容量计算应仅包含逐份运输的输入");
            var rejected = ProviderBatchTargets.prepare(network.providerBlockEntity(), logic.getConfigManager(), side,
                    pattern, new KeyCounter[] { held }, null, inputAdapter);
            helper.assertTrue(rejected == ProviderBatchTargets.Dispatch.REJECTED && settled.get() == 0,
                    "缺少保留输入时不得提交");
            held.add(retained, 1);
            inventory.setStackInSlot(0, IRON.toStack(1));
            rejected = ProviderBatchTargets.prepare(network.providerBlockEntity(), logic.getConfigManager(), side,
                    pattern, new KeyCounter[] { held }, null, inputAdapter);
            helper.assertTrue(rejected == ProviderBatchTargets.Dispatch.REJECTED && settled.get() == 0
                    && countItems(inventory, IRON) == 1, "容量不足时不得接管或写入部分批次");
            inventory.setStackInSlot(0, ItemStack.EMPTY);
            var dispatch = ProviderBatchTargets.prepare(network.providerBlockEntity(), logic.getConfigManager(), side,
                    pattern, new KeyCounter[] { held }, null, inputAdapter);
            helper.assertTrue(dispatch != null && dispatch != ProviderBatchTargets.Dispatch.REJECTED,
                    "实际持有输入和容量匹配时应接受完整批次");
            var result = ProviderBatchTargets.DispatchResult.execute(dispatch, Map.of(IRON, 4L));
            helper.assertTrue(result.remainder().isEmpty() && countItems(inventory, IRON) == 4
                    && settled.get() == 1, "运输输入必须完整写入且保留输入只结算一次");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "actual_input_plan", timeoutTicks = 600)
    public static void actualInputPlanWritesOnlyProvidedAmounts(GameTestHelper helper) {
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK,
                List.of(new GenericStack(IRON, 2)), OUTPUT, 1);
        var inventory = new ItemStackHandler(2);
        MACHINES.put(network.target(), new Handlers(inventory, null, null));
        helper.getLevel().invalidateCapabilities(network.target().getBlockPos());

        helper.startSequence().thenExecute(() -> {
            Map<AEKey, Long> actual = new LinkedHashMap<>();
            actual.put(IRON, 1L);
            var dispatch = ProviderBatchTargets.prepareActualInputs(
                    network.providerBlockEntity(),
                    network.providerLogic().getConfigManager(),
                    INPUT_FACE.getOpposite(),
                    actual,
                    null);
            helper.assertTrue(dispatch != null && dispatch != ProviderBatchTargets.Dispatch.REJECTED,
                    "实际输入计划应接受普通物品库存");

            Map<AEKey, Long> remainder = new LinkedHashMap<>();
            dispatch.commit((key, amount) -> remainder.merge(key, amount, Math::addExact));
            helper.assertTrue(countItems(inventory, IRON) == 1,
                    "实际输入计划应只写入调用方提供的 1 个铁锭");
            helper.assertTrue(remainder.isEmpty(), "容量充足时不应产生未写入材料");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "actual_input_plan", timeoutTicks = 600)
    public static void actualInputPlanReportsPartiallyAcceptedAmounts(GameTestHelper helper) {
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK,
                List.of(new GenericStack(IRON, 2)), OUTPUT, 1);
        var inventory = new ItemStackHandler(1) {
            @Override
            public int getSlotLimit(int slot) {
                return 1;
            }
        };
        MACHINES.put(network.target(), new Handlers(inventory, null, null));
        helper.getLevel().invalidateCapabilities(network.target().getBlockPos());

        helper.startSequence().thenExecute(() -> {
            Map<AEKey, Long> actual = new LinkedHashMap<>();
            actual.put(IRON, 2L);
            var dispatch = ProviderBatchTargets.prepareActualInputs(
                    network.providerBlockEntity(),
                    network.providerLogic().getConfigManager(),
                    INPUT_FACE.getOpposite(), actual, null);
            helper.assertTrue(dispatch != null && dispatch != ProviderBatchTargets.Dispatch.REJECTED,
                    "容量不足的普通物品输入应生成可提交计划");

            var result = ProviderBatchTargets.DispatchResult.execute(dispatch, actual);
            helper.assertTrue(countItems(inventory, IRON) == 1,
                    "单槽容量为 1 时只能写入 1 个铁锭");
            helper.assertTrue(result.remainder().getOrDefault(IRON, 0L) == 1,
                    "未写入的铁锭应记录为余量");
            helper.assertTrue(result.acceptedCopies(Map.of(IRON, 2L)) == 0,
                    "未完整接收一批输入时实际接受批次数应为 0");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "actual_input_plan", timeoutTicks = 600)
    public static void actualInputPlanAllowsSpecialOnlyInputs(GameTestHelper helper) {
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK,
                List.of(new GenericStack(IRON, 1)), OUTPUT, 1);
        helper.startSequence().thenExecute(() -> {
            var plan = ActualInputPlan.of(Map.of(), Map.of(IRON, 1L), Map.of());
            var dispatch = ProviderBatchTargets.prepareActualInputs(
                    network.providerBlockEntity(), network.providerLogic().getConfigManager(),
                    INPUT_FACE.getOpposite(), plan, null);
            helper.assertTrue(dispatch == ProviderBatchTargets.Dispatch.EMPTY,
                    "仅包含保留输入的计划不应要求普通库存写入");
            var result = ProviderBatchTargets.DispatchResult.execute(dispatch, Map.of());
            helper.assertTrue(result.remainder().isEmpty(), "空运输计划不应产生余量");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = "actual_input_plan", timeoutTicks = 600)
    public static void actualInputPlanRejectsInvalidAmounts(GameTestHelper helper) {
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK,
                List.of(new GenericStack(IRON, 1)), OUTPUT, 1);
        var inventory = new ItemStackHandler(1);
        MACHINES.put(network.target(), new Handlers(inventory, null, null));
        helper.getLevel().invalidateCapabilities(network.target().getBlockPos());

        helper.startSequence().thenExecute(() -> {
            Map<AEKey, Long> actual = new LinkedHashMap<>();
            actual.put(IRON, 0L);
            actual.put(null, 1L);
            var dispatch = ProviderBatchTargets.prepareActualInputs(
                    network.providerBlockEntity(), network.providerLogic().getConfigManager(),
                    INPUT_FACE.getOpposite(), actual, null);
            helper.assertTrue(dispatch == ProviderBatchTargets.Dispatch.REJECTED,
                    "零数量或空键输入必须拒绝派发");
            helper.assertTrue(countItems(inventory, IRON) == 0,
                    "拒绝无效输入时库存不得发生变化");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void singleItemSlotLimitsMixedInput(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(WATER, 125));
        var machine = new Machine(1, 1, 4000, null);
        machine.items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 58));
        var network = machine.connect(helper, inputs, 8);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(3L, 2L, 2L, 1L));
                    helper.assertTrue(network.submitAndDispatchOnce() == 1, "CPU 应执行一次派发");
                    machine.expect(helper, IRON, 64);
                    machine.expect(helper, WATER, 375);
                    expectRemaining(helper, network, inputs, 5);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void singleTankSplitsMultiItemOrderAndTail(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(REDSTONE, 1), new GenericStack(WATER, 250));
        var machine = new Machine(2, 1, 1000, null);
        var network = machine.connect(helper, inputs, 7);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(4L, 1L, 3L, 1L));
                    helper.assertTrue(network.submitAndDispatchOnce() == 1, "首批应占用一次派发机会");
                    machine.expectSets(helper, inputs, 4);
                    expectRemaining(helper, network, inputs, 3);
                    helper.assertTrue(network.dispatchOnce() == 0, "流体罐已满时应保留完整尾批");
                    machine.expectSets(helper, inputs, 4);
                    expectRemaining(helper, network, inputs, 3);
                    machine.clear();
                    helper.assertTrue(network.dispatchOnce() == 1, "释放流体罐后应立即派发尾批");
                    machine.expectSets(helper, inputs, 3);
                    expectRemaining(helper, network, inputs, 0);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void multipleFluidsUseCompatibleTanks(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 3), new GenericStack(REDSTONE, 2),
                new GenericStack(WATER, 200), new GenericStack(LAVA, 125));
        var machine = new Machine(2, 2, 1000, (tank, key) -> tank == 0 || key.equals(WATER));
        var network = machine.connect(helper, inputs, 5);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(5L, 1L));
                    helper.assertTrue(network.submitAndDispatchOnce() == 1, "四种材料应通过一次派发全部送达");
                    machine.expectSets(helper, inputs, 5);
                    helper.assertTrue(LAVA.equals(machine.tanks.getKey(0)) && WATER.equals(machine.tanks.getKey(1)),
                            "水应进入专用罐，熔岩应进入通用罐");
                    expectRemaining(helper, network, inputs, 0);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void extendedAeIngredientBufferTakesFiveMixedSetsInOneDispatch(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 3), new GenericStack(REDSTONE, 2),
                new GenericStack(WATER, 200), new GenericStack(LAVA, 125));
        var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("extendedae:ingredient_buffer")).orElseThrow();
        var network = new BatchDispatchTestNetwork(helper, block, inputs, OUTPUT, 5);
        var pos = network.target().getBlockPos();
        var buffer = helper.getLevel().getCapability(AECapabilities.GENERIC_INTERNAL_INV, pos, Direction.WEST);
        helper.assertTrue(buffer != null && buffer.size() == 36, "供应器连接面应公开原料缓存器的 36 个共享槽");
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            assertPlan(helper, network, Map.of(5L, 1L));
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "五份混合原料应在一次 CPU 派发中抵达缓存器");
            Map<AEKey, Long> received = new HashMap<>();
            for (int slot = 0; slot < buffer.size(); slot++) {
                var stack = buffer.getStack(slot);
                if (stack != null) received.merge(stack.what(), stack.amount(), Long::sum);
            }
            helper.assertTrue(received.equals(Map.of(IRON, 15L, REDSTONE, 10L, WATER, 1000L, LAVA, 625L)),
                    "原料缓存器应收到 15 个铁锭、10 个红石粉、1000 mB 水和 625 mB 熔岩，实际为 " + received);
            expectRemaining(helper, network, inputs, 0);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void sameFluidSpansPartiallyFilledTanks(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 1), new GenericStack(WATER, 250));
        var machine = new Machine(2, 2, 750, null);
        machine.tanks.setStack(0, new GenericStack(WATER, 500));
        var network = machine.connect(helper, inputs, 8);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(4L, 2L));
                    helper.assertTrue(network.submitAndDispatchOnce() == 1, "两个罐的剩余容量应合并计算");
                    machine.expect(helper, IRON, 4);
                    machine.expect(helper, WATER, 1500);
                    expectRemaining(helper, network, inputs, 4);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void twoFluidsCannotClaimTheSameEmptyTank(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(REDSTONE, 1),
                new GenericStack(WATER, 125), new GenericStack(LAVA, 125));
        var machine = new Machine(2, 1, 4000, null);
        var network = machine.connect(helper, inputs, 4);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    helper.assertTrue(network.submitAndDispatchOnce() == 0, "一个空罐无法同时接收两种流体");
                    machine.expectSets(helper, inputs, 0);
                    expectRemaining(helper, network, inputs, 4);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void changedTankAfterPlanningHoldsAllInputs(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(WATER, 250));
        var machine = new Machine(2, 1, 1000, null);
        var network = machine.connect(helper, inputs, 4);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(4L, 1L));
                    machine.tanks.setStack(0, new GenericStack(LAVA, 1));
                    helper.assertTrue(network.submitAndDispatchOnce() == 0, "流体罐已含异种流体时应保留全部原料");
                    machine.expectSets(helper, inputs, 0);
                    machine.expect(helper, LAVA, 1);
                    expectRemaining(helper, network, inputs, 4);
                    machine.clear();
                    helper.assertTrue(network.dispatchOnce() == 1, "移除异种流体后应派发完整订单");
                    machine.expectSets(helper, inputs, 4);
                    expectRemaining(helper, network, inputs, 0);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void itemAndFluidShareTheSameGenericSlots(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(WATER, 250));
        var slots = new GenericStackInv(null, 2);
        slots.setCapacity(AEKeyType.items(), 64);
        slots.setCapacity(AEKeyType.fluids(), 1000);
        var occupied = new GenericStack(REDSTONE, 1);
        slots.setStack(0, occupied);
        var machine = new Handlers(new GenericStackItemStorage(slots), new GenericStackFluidStorage(slots), slots);
        var network = machine.connect(helper, inputs, 4);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    helper.assertTrue(network.submitAndDispatchOnce() == 0, "两个接口只剩同一个可用槽时应保留整份原料");
                    helper.assertTrue(occupied.equals(slots.getStack(0)) && slots.getStack(1) == null,
                            "拒绝派发时共享库存应完整保留原状");
                    expectRemaining(helper, network, inputs, 4);
                    slots.setStack(0, null);
                    helper.assertTrue(network.dispatchOnce() == 1, "两个共享槽均可用时应一次派发四份");
                    var contents = Arrays.asList(slots.getStack(0), slots.getStack(1));
                    helper.assertTrue(contents.contains(new GenericStack(IRON, 8))
                                    && contents.contains(new GenericStack(WATER, 1000)),
                            "共享库存应同时收到 8 个铁锭和 1000 mB 水，实际为 " + contents);
                    expectRemaining(helper, network, inputs, 0);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void independentFilteredTanksBatchUsingGlobalFill(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(WATER, 200), new GenericStack(LAVA, 125));
        var water = new FluidTank(400, WATER::matches);
        water.setFluid(WATER.toStack(100));
        var secondWater = new FluidTank(500, WATER::matches);
        var lava = new FluidTank(375, LAVA::matches);
        lava.setFluid(LAVA.toStack(125));
        var secondLava = new FluidTank(1500, LAVA::matches);
        var tanks = new InputTanks(List.of(lava, water, secondWater, secondLava), Integer.MAX_VALUE);
        var items = new ItemStackHandler(1);
        var network = new Handlers(items, tanks, null).connect(helper, inputs, 6);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(4L, 1L, 2L, 1L));
                    network.submit();
                    tanks.resetCounters();
                    helper.assertTrue(network.dispatchOnce() == 1, "独立过滤罐的整批应占用一次派发");
                    LOGGER.info("智能翻倍多流体采样 两种流体四个罐，读取罐内容 {} 次，读取罐容量 {} 次，模拟注入 {} 次，实际注入 {} 次",
                            tanks.contentReads, tanks.capacityReads, tanks.simulatedFills, tanks.executedFills);
                    helper.assertTrue(tanks.contentReads == 8 && tanks.capacityReads == 8
                                    && tanks.simulatedFills == 4 && tanks.executedFills == 2,
                            "独立过滤罐派发的读罐或注入调用次数不符合预期");
                    helper.assertTrue(items.getStackInSlot(0).getCount() == 8
                                    && water.getFluidAmount() == 400 && secondWater.getFluidAmount() == 500
                                    && lava.getFluidAmount() == 375 && secondLava.getFluidAmount() == 250,
                            "目标应在已有库存的基础上收到 8 个铁锭、800 mB 水和 500 mB 熔岩");
                    expectRemaining(helper, network, inputs, 2);

                    helper.assertTrue(network.dispatchOnce() == 0, "水罐已满时应保留尾批");
                    expectRemaining(helper, network, inputs, 2);
                    secondWater.setFluid(FluidStack.EMPTY);
                    helper.assertTrue(network.dispatchOnce() == 1, "释放水罐空间后应立即发配尾批");
                    helper.assertTrue(items.getStackInSlot(0).getCount() == 12
                                    && secondWater.getFluidAmount() == 400 && secondLava.getFluidAmount() == 500,
                            "尾批应补入 4 个铁锭、400 mB 水和 250 mB 熔岩");
                    expectRemaining(helper, network, inputs, 0);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void unrestrictedGlobalFillBatchesIntoTwoEmptyTanks(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(WATER, 125), new GenericStack(LAVA, 125));
        var tanks = new InputTanks(List.of(new FluidTank(1000), new FluidTank(1000)), Integer.MAX_VALUE);
        var items = new ItemStackHandler(1);
        var network = new Handlers(items, tanks, null).connect(helper, inputs, 5);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(5L, 1L));
                    helper.assertTrue(network.submitAndDispatchOnce() == 1, "两只通用空罐应在一次派发中接收五份配方");
                    var iron = items.getStackInSlot(0);
                    helper.assertTrue(IRON.matches(iron) && iron.getCount() == 10, "目标应收到 10 个铁锭");
                    for (var fluid : List.of(WATER, LAVA)) {
                        boolean received = tanks.tanks.stream().anyMatch(tank ->
                                fluid.matches(tank.getFluid()) && tank.getFluidAmount() == 625);
                        helper.assertTrue(received, "应有一只罐准确收到 625 mB 的 " + fluid);
                    }
                    expectRemaining(helper, network, inputs, 0);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void exclusiveFluidUsesOneFillBesideTwoCompetingFluids(GameTestHelper helper) {
        var markedStack = WATER.toStack(1);
        markedStack.set(DataComponents.CUSTOM_NAME, Component.literal("专用罐测试用水"));
        var markedWater = AEFluidKey.of(markedStack);
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(WATER, 125),
                new GenericStack(LAVA, 125), new GenericStack(markedWater, 250));
        var first = new FluidTank(1000, stack -> !markedWater.matches(stack));
        var second = new FluidTank(1000, stack -> !markedWater.matches(stack));
        var executedAmounts = new ArrayList<Integer>();
        var dedicated = new FluidTank(1000, markedWater::matches) {
            @Override
            public int fill(FluidStack stack, FluidAction action) {
                if (!isFluidValid(stack)) return 0;
                if (action.execute()) executedAmounts.add(stack.getAmount());
                return stack.getAmount() < 250 ? 0 : super.fill(stack, action);
            }
        };
        var tanks = new InputTanks(List.of(first, second, dedicated), Integer.MAX_VALUE);
        var items = new ItemStackHandler(1);
        var network = new Handlers(items, tanks, null).connect(helper, inputs, 4);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(4L, 1L));
                    helper.assertTrue(network.submitAndDispatchOnce() == 1, "三种流体应在一次 CPU 派发中送达");
                    helper.assertTrue(executedAmounts.equals(List.of(1000)), "专用罐应一次注入 1000 mB，实际为 " + executedAmounts);
                    helper.assertTrue(markedWater.matches(dedicated.getFluid()) && dedicated.getFluidAmount() == 1000,
                            "专用罐应收到 1000 mB 带标记的水");
                    for (var fluid : List.of(WATER, LAVA)) {
                        boolean received = List.of(first, second).stream().anyMatch(tank ->
                                fluid.matches(tank.getFluid()) && tank.getFluidAmount() == 500);
                        helper.assertTrue(received, "两个通用罐应各接收 500 mB 的一种配方流体 " + fluid);
                    }
                    var iron = items.getStackInSlot(0);
                    helper.assertTrue(IRON.matches(iron) && iron.getCount() == 8, "目标应收到 8 个铁锭");
                    expectRemaining(helper, network, inputs, 0);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void rateLimitedOverlappingTanksKeepEveryIngredientInCpu(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(WATER, 125), new GenericStack(LAVA, 125));
        var tanks = new InputTanks(List.of(new FluidTank(1000), new FluidTank(1000)), 125);
        var items = new ItemStackHandler(1);
        var network = new Handlers(items, tanks, null).connect(helper, inputs, 2);
        helper.startSequence()
                .thenWaitUntil(network::awaitPlan)
                .thenExecute(() -> {
                    assertPlan(helper, network, Map.of(1L, 2L));
                    helper.assertTrue(network.submitAndDispatchOnce() == 0, "两个限流空罐争用时 CPU 应拒绝此次派发");
                    helper.assertTrue(items.getStackInSlot(0).isEmpty(), "拒绝派发后物品槽应为空");
                    helper.assertTrue(tanks.tanks.stream().allMatch(tank -> tank.getFluid().isEmpty()),
                            "拒绝派发后两个流体罐均应为空");
                    expectRemaining(helper, network, inputs, 2);
                }).thenSucceed();
    }

    private static void assertPlan(GameTestHelper helper, BatchDispatchTestNetwork network, Map<Long, Long> expected) {
        var batches = new HashMap<Long, Long>();
        network.plan().patternTimes().forEach((pattern, times) -> {
            var product = pattern.getPrimaryOutput();
            if (product.what().equals(OUTPUT.what())) {
                batches.merge(product.amount(), times, Long::sum);
            }
        });
        helper.assertTrue(batches.equals(expected), "合成计划各批量的次数应为 " + expected + "，实际为 " + batches);
    }

    private static void expectRemaining(GameTestHelper helper, BatchDispatchTestNetwork network,
            List<GenericStack> inputs, int remaining) {
        var inventory = network.cpu().craftingLogic.getInventory().list;
        for (var input : inputs) {
            long expected = input.amount() * remaining;
            long actual = inventory.get(input.what());
            helper.assertTrue(actual == expected, "CPU 中 " + input.what() + " 应剩余 " + expected + "，实际为 " + actual);
        }
    }

    private static final class Machine {
        private final ItemStackHandler items;
        private final GenericStackInv tanks;

        private Machine(int slots, int tankCount, int tankCapacity, AEKeySlotFilter tankFilter) {
            items = new ItemStackHandler(slots);
            tanks = new GenericStackInv(null, tankCount) {
                @Override
                public boolean isAllowedIn(int tank, AEKey key) {
                    return super.isAllowedIn(tank, key) && (tankFilter == null || tankFilter.isAllowed(tank, key));
                }
            };
            tanks.setCapacity(AEKeyType.fluids(), tankCapacity);
        }

        private BatchDispatchTestNetwork connect(GameTestHelper helper, List<GenericStack> inputs, int crafts) {
            return new Handlers(items, new GenericStackFluidStorage(tanks), null).connect(helper, inputs, crafts);
        }

        private void expectSets(GameTestHelper helper, List<GenericStack> inputs, int sets) {
            inputs.forEach(input -> expect(helper, input.what(), input.amount() * sets));
        }

        private void expect(GameTestHelper helper, AEKey key, long expected) {
            long actual = 0;
            if (key instanceof AEItemKey item) {
                for (int slot = 0; slot < items.getSlots(); slot++) {
                    var stack = items.getStackInSlot(slot);
                    if (item.matches(stack)) actual += stack.getCount();
                }
            } else {
                for (int tank = 0; tank < tanks.size(); tank++) {
                    if (key.equals(tanks.getKey(tank))) actual += tanks.getAmount(tank);
                }
            }
            helper.assertTrue(actual == expected, "机器中 " + key + " 应有 " + expected + "，实际为 " + actual);
        }

        private void clear() {
            for (int slot = 0; slot < items.getSlots(); slot++) {
                items.setStackInSlot(slot, ItemStack.EMPTY);
            }
            tanks.clear();
        }
    }

    private record Handlers(IItemHandler items, IFluidHandler fluids, GenericStackInv shared) {
        private BatchDispatchTestNetwork connect(GameTestHelper helper, List<GenericStack> inputs, int crafts) {
            var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK, inputs, OUTPUT, crafts);
            var target = network.target();
            MACHINES.put(target, this);
            helper.getLevel().invalidateCapabilities(target.getBlockPos());
            return network;
        }
    }

    private static final class InputTanks implements IFluidHandler {
        private final List<FluidTank> tanks;
        private final int maxPerTankPerFill;
        private int contentReads;
        private int capacityReads;
        private int simulatedFills;
        private int executedFills;

        private InputTanks(List<FluidTank> tanks, int maxPerTankPerFill) {
            this.tanks = tanks;
            this.maxPerTankPerFill = maxPerTankPerFill;
        }

        private void resetCounters() {
            contentReads = 0;
            capacityReads = 0;
            simulatedFills = 0;
            executedFills = 0;
        }

        @Override
        public int getTanks() {
            return tanks.size();
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            contentReads++;
            return tanks.get(tank).getFluid();
        }

        @Override
        public int getTankCapacity(int tank) {
            capacityReads++;
            return tanks.get(tank).getCapacity();
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return tanks.get(tank).isFluidValid(stack);
        }

        @Override
        public int fill(FluidStack stack, FluidAction action) {
            if (action.simulate()) {
                simulatedFills++;
            } else {
                executedFills++;
            }
            int inserted = 0;
            for (var tank : tanks) {
                int offered = Math.min(maxPerTankPerFill, stack.getAmount() - inserted);
                if (offered == 0) break;
                inserted += tank.fill(stack.copyWithAmount(offered), action);
            }
            return inserted;
        }

        @Override
        public FluidStack drain(FluidStack stack, FluidAction action) {
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            return FluidStack.EMPTY;
        }
    }
}
