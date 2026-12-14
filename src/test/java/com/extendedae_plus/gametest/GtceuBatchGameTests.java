package com.extendedae_plus.gametest;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.countItems;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.machine;
import static com.extendedae_plus.gametest.ExternalMachineBatchGameTests.countFluid;
import static com.extendedae_plus.gametest.ExternalMachineBatchGameTests.fluid;
import static com.extendedae_plus.gametest.ExternalMachineBatchGameTests.item;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GtceuBatchGameTests {
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void gtceuMixerBatchesItemsAndFluid(GameTestHelper helper) {
        var clayDust = item("gtceu", "clay_dust");
        var stoneDust = item("gtceu", "stone_dust");
        var water = AEFluidKey.of(Fluids.WATER);
        var output = fluid("gtceu", "concrete");
        var inputs = List.of(new GenericStack(clayDust, 1), new GenericStack(stoneDust, 3), new GenericStack(water, 500));
        var network = new BatchDispatchTestNetwork(helper, machine("gtceu", "lv_mixer"),
                inputs, new GenericStack(output, 576), 40);
        var items = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);
        var fluids = network.inputCapability(ForgeCapabilities.FLUID_HANDLER);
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
}
