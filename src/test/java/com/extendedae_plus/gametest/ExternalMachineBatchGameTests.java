package com.extendedae_plus.gametest;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import cofh.lib.api.control.IReconfigurable;
import cofh.lib.api.control.IReconfigurable.SideConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.INPUT_FACE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.countItems;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.machine;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExternalMachineBatchGameTests {
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void enderIoAlloySmelterBatchesAllThreeItemInputs(GameTestHelper helper) {
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var copperAlloy = item("enderio", "copper_alloy_ingot");
        var redstone = AEItemKey.of(Items.REDSTONE);
        var output = item("enderio", "conductive_alloy_ingot");
        var network = new BatchDispatchTestNetwork(helper, machine("enderio", "alloy_smelter"),
                List.of(new GenericStack(iron, 1), new GenericStack(copperAlloy, 1), new GenericStack(redstone, 1)),
                new GenericStack(output, 1), 80);
        var items = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "合金炉首批应占用一次 CPU 派发机会");
            int receivedIron = countItems(items, iron);
            int receivedCopper = countItems(items, copperAlloy);
            int receivedRedstone = countItems(items, redstone);
            helper.assertTrue(receivedIron == 64 && receivedCopper == 64 && receivedRedstone == 64,
                    "合金炉三种原料应各收到 64 个，实收 " + receivedIron + "、" + receivedCopper + "、" + receivedRedstone);
            network.assertCpuOutputs(output, 16, 64);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void industrialForegoingLatexUnitBatchesBothFluids(GameTestHelper helper) {
        var latex = fluid("industrialforegoing", "latex");
        var water = AEFluidKey.of(Fluids.WATER);
        var output = item("industrialforegoing", "dryrubber");
        var network = new BatchDispatchTestNetwork(helper, machine("industrialforegoing", "latex_processing_unit"),
                List.of(new GenericStack(latex, 750), new GenericStack(water, 500)), new GenericStack(output, 1), 25);
        var fluids = network.inputCapability(ForgeCapabilities.FLUID_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "乳胶处理单元首批应占用一次 CPU 派发机会");
            helper.assertTrue(countFluid(fluids, latex) == 15_750 && countFluid(fluids, water) == 10_500,
                    "首批 21 份应收到 15750 mB 乳胶和 10500 mB 水");
            network.assertCpuOutputs(output, 4, 21);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void thermalPressBatchesOnlyTheRecipeInputSlot(GameTestHelper helper) {
        var copper = AEItemKey.of(Items.COPPER_INGOT);
        var plate = item("thermal", "copper_plate");
        var network = new BatchDispatchTestNetwork(helper, machine("thermal", "machine_press"),
                List.of(new GenericStack(copper, 1)), new GenericStack(plate, 1), 80);
        enableThermalInput(helper, network);
        var items = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "多驱冲压机首批应占用一次 CPU 派发机会");
            helper.assertTrue(countItems(items, copper) == 64, "冲压机的模具槽不能计入铜锭原料容量");
            network.assertCpuOutputs(plate, 16, 64);
            helper.assertTrue(network.dispatchOnce() == 0, "冲压机输入槽装满时应保留尾批");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void thermalBottlerBatchesPowderAndWater(GameTestHelper helper) {
        var powder = AEItemKey.of(Items.RED_CONCRETE_POWDER);
        var water = AEFluidKey.of(Fluids.WATER);
        var concrete = AEItemKey.of(Items.RED_CONCRETE);
        var network = new BatchDispatchTestNetwork(helper, machine("thermal", "machine_bottler"),
                List.of(new GenericStack(powder, 1), new GenericStack(water, 1_000)),
                new GenericStack(concrete, 1), 12);
        enableThermalInput(helper, network);
        var items = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);
        var fluids = network.inputCapability(ForgeCapabilities.FLUID_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "流体转置机首批应占用一次 CPU 派发机会");
            helper.assertTrue(countItems(items, powder) == 8 && countFluid(fluids, water) == 8_000,
                    "流体转置机首批应按水罐容量接收 8 个混凝土粉末和 8000 mB 水");
            network.assertCpuOutputs(concrete, 4, 8);
            helper.assertTrue(network.dispatchOnce() == 0, "水罐装满时应保留尾批");
        }).thenSucceed();
    }

    private static void enableThermalInput(GameTestHelper helper, BatchDispatchTestNetwork network) {
        var machine = (IReconfigurable) network.target();
        machine.setSideConfig(INPUT_FACE, SideConfig.SIDE_INPUT);
        helper.assertTrue(machine.getSideConfig(INPUT_FACE) == SideConfig.SIDE_INPUT, "机器应开放连接供应器的一侧");
    }

    static AEItemKey item(String mod, String id) {
        var key = new ResourceLocation(mod, id);
        return AEItemKey.of(BuiltInRegistries.ITEM.getOptional(key)
                .orElseThrow(() -> new IllegalStateException("测试物品未注册 " + key)));
    }

    static AEFluidKey fluid(String mod, String id) {
        var key = new ResourceLocation(mod, id);
        return AEFluidKey.of(BuiltInRegistries.FLUID.getOptional(key)
                .orElseThrow(() -> new IllegalStateException("测试流体未注册 " + key)));
    }

    static long countFluid(IFluidHandler handler, AEFluidKey key) {
        long total = 0;
        for (int tank = 0; tank < handler.getTanks(); tank++) {
            var stack = handler.getFluidInTank(tank);
            if (key.matches(stack)) total += stack.getAmount();
        }
        return total;
    }
}
