package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.capabilities.Capabilities;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import appeng.helpers.externalstorage.GenericStackInv;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import com.mojang.logging.LogUtils;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MixedInputBatchGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TEMPLATE = "machine_batch_test";
    private static final AEItemKey IRON = AEItemKey.of(Items.IRON_INGOT);
    private static final AEItemKey REDSTONE = AEItemKey.of(Items.REDSTONE);
    private static final AEFluidKey WATER = AEFluidKey.of(Fluids.WATER);
    private static final AEFluidKey LAVA = AEFluidKey.of(Fluids.LAVA);
    private static final GenericStack OUTPUT = new GenericStack(AEItemKey.of(Items.COMPASS), 1);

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
        var block = BatchDispatchTestNetwork.machine("expatternprovider", "ingredient_buffer");
        var network = new BatchDispatchTestNetwork(helper, block, inputs, OUTPUT, 5);
        var buffer = network.target().getCapability(Capabilities.GENERIC_INTERNAL_INV, Direction.WEST).orElse(null);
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
        var marker = new CompoundTag();
        marker.putString("test_input", "exclusive");
        markedStack.setTag(marker);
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
        private final BiPredicate<Integer, AEKey> tankFilter;

        private Machine(int slots, int tankCount, int tankCapacity, BiPredicate<Integer, AEKey> tankFilter) {
            items = new ItemStackHandler(slots);
            this.tankFilter = tankFilter;
            tanks = new GenericStackInv(null, tankCount) {
                @Override
                public long insert(int tank, AEKey key, long amount, Actionable mode) {
                    return accepts(tank, key) ? super.insert(tank, key, amount, mode) : 0;
                }
            };
            tanks.setCapacity(AEKeyType.fluids(), tankCapacity);
        }

        private BatchDispatchTestNetwork connect(GameTestHelper helper, List<GenericStack> inputs, int crafts) {
            var fluidHandler = new GenericStackFluidStorage(tanks) {
                @Override
                public boolean isFluidValid(int tank, FluidStack stack) {
                    return super.isFluidValid(tank, stack) && accepts(tank, AEFluidKey.of(stack));
                }
            };
            return new Handlers(items, fluidHandler, null).connect(helper, inputs, crafts);
        }

        private boolean accepts(int tank, AEKey key) {
            return tankFilter == null || tankFilter.test(tank, key);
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
            MachineBatchTestMod.attachInputs(target, items, fluids, shared);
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
                inserted += tank.fill(new FluidStack(stack, offered), action);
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
