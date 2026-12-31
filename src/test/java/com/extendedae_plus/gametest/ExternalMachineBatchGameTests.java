package com.extendedae_plus.gametest;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.countItems;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.machine;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class ExternalMachineBatchGameTests {
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void gtceuMixerBatchesItemsAndFluid(GameTestHelper helper) {
        var clayDust = item("gtceu", "clay_dust");
        var stoneDust = item("gtceu", "stone_dust");
        var water = AEFluidKey.of(Fluids.WATER);
        var output = fluid("gtceu", "concrete");
        var inputs = List.of(new GenericStack(clayDust, 1), new GenericStack(stoneDust, 3), new GenericStack(water, 500));
        var network = new BatchDispatchTestNetwork(helper, machine("gtceu", "lv_mixer"),
                inputs, new GenericStack(output, 576), 40);
        var items = network.inputCapability(Capabilities.ItemHandler.BLOCK);
        var fluids = network.inputCapability(Capabilities.FluidHandler.BLOCK);
        // GTCEu 1.4.6 的搅拌机将同种流体限制在一个输入罐内。
        helper.assertTrue(fluids.fill(water.toStack(16_000), FluidAction.SIMULATE) == 8_000,
                "搅拌机对同种流体应只开放一个 8000 mB 输入罐");

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "搅拌机首批应占用一次 CPU 派发机会");
            int clayReceived = countItems(items, clayDust);
            int stoneReceived = countItems(items, stoneDust);
            long waterReceived = countFluid(fluids, water);
            helper.assertTrue(clayReceived == 16 && stoneReceived == 48 && waterReceived == 8_000,
                    "搅拌机首批应收到 16 黏土粉、48 石粉和 8000 mB 水，实际为 "
                            + clayReceived + "、" + stoneReceived + "、" + waterReceived);
            network.assertCpuOutputs(output, 24L * 576, 16L * 576);
            helper.assertTrue(network.dispatchOnce() == 0, "同种流体的输入罐装满后应保留尾批");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void enderIoAlloySmelterBatchesBothItemInputs(GameTestHelper helper) {
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var copper = AEItemKey.of(Items.COPPER_INGOT);
        var output = item("enderio", "conductive_alloy_ingot");
        var network = new BatchDispatchTestNetwork(helper, machine("enderio", "alloy_smelter"),
                List.of(new GenericStack(iron, 1), new GenericStack(copper, 1)), new GenericStack(output, 2), 80);
        var items = network.inputCapability(Capabilities.ItemHandler.BLOCK);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "合金炉首批应占用一次 CPU 派发机会");
            helper.assertTrue(countItems(items, iron) == 64 && countItems(items, copper) == 64,
                    "合金炉首批应收到 64 个铁锭和 64 个铜锭");
            network.assertCpuOutputs(output, 32, 128);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void industrialForegoingLatexUnitBatchesBothFluids(GameTestHelper helper) {
        var latex = fluid("industrialforegoing", "latex");
        var water = AEFluidKey.of(Fluids.WATER);
        var output = item("industrialforegoing", "dryrubber");
        var network = new BatchDispatchTestNetwork(helper, machine("industrialforegoing", "latex_processing_unit"),
                List.of(new GenericStack(latex, 750), new GenericStack(water, 500)), new GenericStack(output, 1), 25);
        var fluids = network.inputCapability(Capabilities.FluidHandler.BLOCK);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "乳胶处理单元首批应占用一次 CPU 派发机会");
            helper.assertTrue(countFluid(fluids, latex) == 15_750 && countFluid(fluids, water) == 10_500,
                    "首批 21 份应收到 15750 mB 乳胶和 10500 mB 水");
            network.assertCpuOutputs(output, 4, 21);
        }).thenSucceed();
    }

    private static AEItemKey item(String mod, String id) {
        var key = ResourceLocation.fromNamespaceAndPath(mod, id);
        return AEItemKey.of(BuiltInRegistries.ITEM.getOptional(key)
                .orElseThrow(() -> new IllegalStateException("测试物品未注册 " + key)));
    }

    private static AEFluidKey fluid(String mod, String id) {
        var key = ResourceLocation.fromNamespaceAndPath(mod, id);
        return AEFluidKey.of(BuiltInRegistries.FLUID.getOptional(key)
                .orElseThrow(() -> new IllegalStateException("测试流体未注册 " + key)));
    }

    private static long countFluid(IFluidHandler handler, AEFluidKey key) {
        long total = 0;
        for (int tank = 0; tank < handler.getTanks(); tank++) {
            var stack = handler.getFluidInTank(tank);
            if (key.matches(stack)) total += stack.getAmount();
        }
        return total;
    }
}
