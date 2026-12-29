package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.parts.IPartHost;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.util.AEColor;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEParts;
import appeng.me.helpers.BaseActionSource;
import cn.dancingsnow.neoecoae.api.me.ECOCraftingCPU;
import cn.dancingsnow.neoecoae.api.me.diagnostics.ECOCraftingPlanDiagnostics;
import cn.dancingsnow.neoecoae.api.me.planning.ECOPlannerOptions;
import cn.dancingsnow.neoecoae.api.me.planning.ECOPlannerRequester;
import cn.dancingsnow.neoecoae.api.me.planning.ECOPlanningResultRegistry;
import cn.dancingsnow.neoecoae.crafting.planner.result.PlanningStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;

import java.util.List;
import java.util.Set;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.countItems;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.machine;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NeoEcoBatchGameTests {
    private static final AEItemKey IRON = AEItemKey.of(Items.IRON_INGOT);
    private static final AEItemKey OUTPUT = AEItemKey.of(Items.COMPASS);
    private static final int IRON_PER_CRAFT = 2;

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void vanillaCalculationStillBatchesWithNeoEcoLoaded(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, IRON_PER_CRAFT));
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK, inputs, new GenericStack(OUTPUT, 1), 40);
        var inputSlot = new ItemStackHandler(1);
        MachineBatchTestMod.attachInputs(network.target(), inputSlot, null, null);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            var plan = network.plan();
            helper.assertTrue(plan instanceof ECOCraftingPlanDiagnostics diagnostics
                            && diagnostics.neoecoae$getPlanningResult() == null,
                    "普通 AE2 规划请求应保留普通计划，且不应附加 ECO 规划数据");
            helper.assertTrue(plan.patternTimes().keySet().stream().anyMatch(pattern -> pattern.getPrimaryOutput().amount() == 32),
                    "普通 AE2 计划应计入首批 32 份机器容量");
            helper.assertTrue(network.submitAndDispatchOnce() == 1 && countItems(inputSlot, IRON) == 64,
                    "共装 NeoECO 时，AE2 CPU 应一次派发 32 份完整原料");
            network.assertCpuOutputs(OUTPUT, 8, 32);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void ecoPlanKeepsDiagnosticsAndCompletesOnEcoCpu(GameTestHelper helper) {
        int crafts = 6;
        var inputs = List.of(new GenericStack(IRON, IRON_PER_CRAFT));
        var network = new BatchDispatchTestNetwork(helper, Blocks.BARREL, inputs, new GenericStack(OUTPUT, 1), crafts);
        var receiver = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);
        buildEcoCpu(helper);
        var options = new ECOPlannerOptions(false, true, Set.of());
        var source = new BaseActionSource();

        helper.startSequence().thenWaitUntil(() -> {
            helper.assertTrue(network.providerLogic().getGrid() != null, "等待处理样板供应器加入网络");
            ecoCpu(helper, network);
            network.awaitPlan(request -> new ECOPlannerRequester(request, options));
        }).thenExecute(() -> {
            var plan = network.plan();
            var result = ECOPlanningResultRegistry.findExact(plan);
            helper.assertTrue(plan instanceof ECOCraftingPlanDiagnostics diagnostics && result != null
                            && result == diagnostics.neoecoae$getPlanningResult() && result.status() == PlanningStatus.SUCCESS,
                    "ECO 计划应保留精确登记的原始规划诊断");
            helper.assertTrue(plan.patternTimes().size() == 1 && plan.patternTimes().containsValue((long) crafts),
                    "ECO 计划应保留规划器生成的基础样板执行次数");
            var crafting = network.providerLogic().getGrid().getCraftingService();
            var submitted = crafting.submitJob(plan, null, ecoCpu(helper, network), true, source);
            helper.assertTrue(submitted.successful(), "ECO CPU 拒绝处理订单 " + submitted.errorCode());
        }).thenWaitUntil(() -> {
            helper.assertTrue(ecoCpu(helper, network).isBusy(), "等待 ECO CPU 实际执行处理订单");
            helper.assertTrue(countItems(receiver, IRON) == crafts * IRON_PER_CRAFT, "等待接收完整加工原料");
        }).thenExecute(() -> {
            for (int slot = 0; slot < receiver.getSlots(); slot++) {
                receiver.extractItem(slot, receiver.getSlotLimit(slot), false);
            }
            long returned = network.providerLogic().getReturnInv().insert(OUTPUT, crafts, Actionable.MODULATE, source);
            helper.assertTrue(returned == crafts, "供应器应回收全部 ECO CPU 加工产物");
        }).thenWaitUntil(() -> {
            var inventory = network.providerLogic().getGrid().getStorageService().getInventory().getAvailableStacks();
            helper.assertTrue(!ecoCpu(helper, network).isBusy() && inventory.get(OUTPUT) == crafts && inventory.get(IRON) == 0,
                    "ECO CPU 应结束订单，入库 6 个成品并消耗 12 个铁锭");
        }).thenSucceed();
    }

    private static ECOCraftingCPU ecoCpu(GameTestHelper helper, BatchDispatchTestNetwork network) {
        var cpu = network.providerLogic().getGrid().getCraftingService().getCpus().stream()
                .filter(ECOCraftingCPU.class::isInstance).map(ECOCraftingCPU.class::cast)
                .filter(candidate -> candidate.getAvailableStorage() > 0).findFirst().orElse(null);
        helper.assertTrue(cpu != null, "等待 NeoECO 计算系统组成并上线");
        return cpu;
    }

    private static void buildEcoCpu(GameTestHelper helper) {
        var controller = new BlockPos(4, 1, 5);
        var casing = machine("neoecoae", "computation_casing");
        for (var pos : BlockPos.betweenClosed(controller.offset(-3, -1, 0), controller.offset(1, 1, 1))) {
            helper.setBlock(pos, casing);
        }
        placeFacing(helper, controller.offset(-2, 0, 0), "computation_transmitter", Direction.NORTH);
        placeFacing(helper, controller.offset(-2, 0, 1), "computation_threading_core_l4", Direction.SOUTH);
        placeFacing(helper, controller.offset(-3, 0, 0), "computation_cooling_controller_l4", Direction.WEST);
        var cellId = ResourceLocation.fromNamespaceAndPath("neoecoae", "eco_computation_cell_l4");
        var cell = BuiltInRegistries.ITEM.getOptional(cellId).orElseThrow();
        for (int height : new int[] { -1, 1 }) {
            placeFacing(helper, controller.offset(-2, height, 1), "computation_parallel_core_l4", Direction.SOUTH);
            var drive = controller.offset(-2, height, 0);
            placeFacing(helper, drive, "computation_drive", Direction.NORTH);
            var inventory = helper.getBlockEntity(drive).getCapability(ForgeCapabilities.ITEM_HANDLER)
                    .orElseThrow(() -> new IllegalStateException("ECO 计算驱动器没有物品接口"));
            helper.assertTrue(inventory.insertItem(0, new ItemStack(cell), false).isEmpty(), "计算驱动器应接收存储元件");
        }
        helper.setBlock(controller.offset(1, 0, 1), machine("neoecoae", "computation_interface"));
        placeFacing(helper, controller, "computation_system_l4", Direction.NORTH);
        // 计算接口成型后向外部线缆开放，计算传输器只连接相邻的网络方块实体。
        for (var cable : BlockPos.betweenClosed(controller.offset(-2, 0, -1), controller.offset(2, 0, -1))) {
            placeCable(helper, cable);
        }
        placeCable(helper, controller.offset(2, 0, 0));
        placeCable(helper, controller.offset(2, 0, 1));
    }

    private static void placeCable(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, AEBlocks.CABLE_BUS.block());
        var host = (IPartHost) helper.getBlockEntity(pos);
        host.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, null);
    }

    private static void placeFacing(GameTestHelper helper, BlockPos pos, String id, Direction facing) {
        helper.setBlock(pos, machine("neoecoae", id).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
    }
}
