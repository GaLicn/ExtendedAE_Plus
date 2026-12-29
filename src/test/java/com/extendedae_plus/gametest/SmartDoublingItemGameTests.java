package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.orientation.BlockOrientation;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.core.definitions.AEItems;
import com.extendedae_plus.api.config.SmartDoublingMode;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import net.pedroksl.advanced_ae.common.definitions.AAEBlocks;
import net.pedroksl.advanced_ae.common.definitions.AAEItems;
import net.pedroksl.advanced_ae.common.entities.ReactionChamberEntity;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SmartDoublingItemGameTests {
    private static final String TEMPLATE = "machine_batch_test";
    private static final AEItemKey IRON = AEItemKey.of(Items.IRON_INGOT);
    private static final AEItemKey REDSTONE = AEItemKey.of(Items.REDSTONE);
    private static final GenericStack OUTPUT = new GenericStack(AEItemKey.of(Items.COMPASS), 1);

    private SmartDoublingItemGameTests() {}

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void oneItemUsesOnlyWholeSetsInOneSlot(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 3));
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK, inputs, OUTPUT, 30);
        var itemSlot = new ItemStackHandler(1);
        MachineBatchTestMod.attachInputs(network.target(), itemSlot, null, null);
        itemSlot.setStackInSlot(0, IRON.toStack(5));
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "单槽物品批次应占用一次派发");
            helper.assertTrue(itemSlot.getStackInSlot(0).getCount() == 62, "剩余的 59 个位置应容纳 19 份三铁锭配方");
            assertCpuRemainder(helper, network, inputs, 11);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void oneItemSpansSeveralSlotsInOneDispatch(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2));
        var network = new BatchDispatchTestNetwork(helper, Blocks.BARREL, inputs, OUTPUT, 100);
        var barrel = (Container) network.target();
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "跨槽投放同一种物品应占用一次派发");
            helper.assertTrue(barrel.countItem(Items.IRON_INGOT) == 200, "木桶应一次收到跨越四个槽位的 200 个铁锭");
            assertCpuRemainder(helper, network, inputs, 0);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void twoDifferentItemsCannotShareOneEmptySlot(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(REDSTONE, 1));
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK, inputs, OUTPUT, 8);
        var itemSlot = new ItemStackHandler(1);
        MachineBatchTestMod.attachInputs(network.target(), itemSlot, null, null);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 0, "一个空槽无法同时容纳铁锭和红石");
            helper.assertTrue(itemSlot.getStackInSlot(0).isEmpty(), "已拒绝的批次应保留完整配方的全部材料");
            assertCpuRemainder(helper, network, inputs, 8);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void severalItemsShareFreeSpaceAcrossSeveralSlots(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(IRON, 2), new GenericStack(REDSTONE, 1));
        var network = new BatchDispatchTestNetwork(helper, Blocks.BARREL, inputs, OUTPUT, 80);
        var barrel = (Container) network.target();
        barrel.setItem(0, IRON.toStack(32));
        barrel.setItem(1, REDSTONE.toStack(47));
        for (int slot = 4; slot < barrel.getContainerSize(); slot++) {
            barrel.setItem(slot, Items.COBBLESTONE.getDefaultInstance());
        }
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "多物品共享槽位应占用一次派发");
            helper.assertTrue(barrel.countItem(Items.IRON_INGOT) == 128 && barrel.countItem(Items.REDSTONE) == 95,
                    "两组已有堆叠和两个空槽应按 2:1 同时接收 96 个铁锭和 48 个红石");
            assertCpuRemainder(helper, network, inputs, 32);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void shatteredSingularitiesUseOneCpuOperationForTheFirstBatch(GameTestHelper helper) {
        var inputs = shatteredSingularityInputs();
        var output = new GenericStack(AEItemKey.of(AAEItems.SHATTERED_SINGULARITY), 2);
        var network = new BatchDispatchTestNetwork(helper, AAEBlocks.REACTION_CHAMBER.block(), inputs, output, 120);
        var chamber = (ReactionChamberEntity) network.target();
        var provider = network.providerLogic();
        provider.getConfigManager().putSetting(Settings.LOCK_CRAFTING_MODE, LockCraftingMode.LOCK_UNTIL_RESULT);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.cpu().getCoProcessors() == 0, "测试网络应使用一台没有并行处理单元的普通 AE2 CPU");
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "第一批破碎奇点原料应只消耗一次 CPU 派发");
            assertChamberInputs(helper, chamber, 96, 9_600);
            helper.assertTrue(new GenericStack(output.what(), 192).equals(provider.getUnlockStack()),
                    "供应器的合成锁应显示首批等待返回 192 个破碎奇点");
            helper.assertTrue(chamber.getTask() != null && chamber.getTask().output.equals(output),
                    "反应仓应识别出每份产出两个破碎奇点的配方");
            assertCpuRemainder(helper, network, inputs, 24);
            Map<Long, Long> plannedBatches = new HashMap<>();
            network.plan().patternTimes().forEach((pattern, count) ->
                    plannedBatches.merge(pattern.getPrimaryOutput().amount(), count, Long::sum));
            helper.assertTrue(plannedBatches.equals(Map.of(192L, 1L, 48L, 1L)),
                    "240 个破碎奇点应按 192 个和 48 个成品规划两批，实际为 " + plannedBatches);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void shatteredSingularitiesDispatchOneRecipeWithDoublingOff(GameTestHelper helper) {
        var inputs = shatteredSingularityInputs();
        var output = new GenericStack(AEItemKey.of(AAEItems.SHATTERED_SINGULARITY), 2);
        var network = new BatchDispatchTestNetwork(helper, AAEBlocks.REACTION_CHAMBER.block(), inputs, output, 120);
        var provider = network.providerLogic();
        SmartDoublingMode.set(provider.getConfigManager(), SmartDoublingMode.OFF);
        provider.getConfigManager().putSetting(Settings.LOCK_CRAFTING_MODE, LockCraftingMode.LOCK_UNTIL_RESULT);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "关闭翻倍时普通 CPU 应派发一份配方");
            assertChamberInputs(helper, (ReactionChamberEntity) network.target(), 1, 100);
            helper.assertTrue(output.equals(provider.getUnlockStack()), "关闭翻倍时供应器应等待 2 个破碎奇点");
            assertCpuRemainder(helper, network, inputs, 119);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void reactionChamberReturnsBothBatchesToStorage(GameTestHelper helper) {
        var inputs = shatteredSingularityInputs();
        var output = new GenericStack(AEItemKey.of(AAEItems.SHATTERED_SINGULARITY), 2);
        var network = new BatchDispatchTestNetwork(helper, AAEBlocks.REACTION_CHAMBER.block(), inputs, output, 3);
        var chamber = (ReactionChamberEntity) network.target();
        var lava = AEFluidKey.of(Fluids.LAVA);
        helper.assertTrue(chamber.getTank().insert(1, lava, 15_800, Actionable.MODULATE) == 15_800,
                "反应仓应预存 15,800 mB 熔岩，为首批保留 200 mB 空间");
        chamber.updateOutputSides(EnumSet.of(BlockOrientation.get(chamber).getRelativeSide(Direction.WEST)));
        chamber.getConfigManager().putSetting(Settings.AUTO_EXPORT, YesNo.YES);
        chamber.getUpgrades().addItems(AEItems.SPEED_CARD.stack(4));
        helper.startSequence().thenWaitUntil(network::awaitPlan)
                .thenExecute(network::submit)
                .thenWaitUntil(() -> {
                    assertChamberInputs(helper, chamber, 2, 16_000);
                    assertCpuRemainder(helper, network, inputs, 1);
                })
                .thenWaitUntil(() -> {
                    var cpu = network.cpu();
                    helper.assertTrue(!cpu.isBusy(), "等待反应仓加工两批破碎奇点并由供应器完成订单");
                    var storage = cpu.getGrid().getStorageService().getInventory().getAvailableStacks();
                    helper.assertTrue(storage.get(output.what()) == 6, "三份配方应产出并回库 6 个破碎奇点，实收 "
                            + storage.get(output.what()));
                    for (var input : inputs) {
                        helper.assertTrue(storage.get(input.what()) == 0, "订单原料未完全消耗 " + input.what());
                    }
                    assertChamberInputs(helper, chamber, 0, 15_800);
                    helper.assertTrue(chamber.getOutput().isEmpty(), "反应仓的成品应全部由供应器回收");
                }).thenSucceed();
    }

    private static List<GenericStack> shatteredSingularityInputs() {
        return List.of(new GenericStack(AEItemKey.of(AEItems.SINGULARITY), 1),
                new GenericStack(AEItemKey.of(AEItems.ENDER_DUST), 2), new GenericStack(AEItemKey.of(AEItems.SKY_DUST), 2),
                new GenericStack(AEFluidKey.of(Fluids.LAVA), 100));
    }

    private static void assertChamberInputs(GameTestHelper helper, ReactionChamberEntity chamber, int crafts, long lava) {
        Map<AEItemKey, Integer> items = new HashMap<>();
        for (var stack : chamber.getInput()) {
            if (!stack.isEmpty()) items.merge(AEItemKey.of(stack), stack.getCount(), Integer::sum);
        }
        var expected = crafts == 0 ? Map.of() : Map.of(AEItemKey.of(AEItems.SINGULARITY), crafts,
                AEItemKey.of(AEItems.ENDER_DUST), 2 * crafts, AEItemKey.of(AEItems.SKY_DUST), 2 * crafts);
        helper.assertTrue(items.equals(expected), "反应仓应存有 " + crafts + " 份完整配方的物品，实收 " + items);
        var fluid = chamber.getTank().getStack(1);
        helper.assertTrue(new GenericStack(AEFluidKey.of(Fluids.LAVA), lava).equals(fluid),
                "反应仓应存有 " + lava + " mB 熔岩，实收 " + fluid);
    }

    private static void assertCpuRemainder(GameTestHelper helper, BatchDispatchTestNetwork network,
            List<GenericStack> perCraft, int remainingCrafts) {
        var inventory = network.cpu().craftingLogic.getInventory().list;
        for (var input : perCraft) {
            long remaining = inventory.get(input.what());
            long expected = input.amount() * remainingCrafts;
            helper.assertTrue(remaining == expected,
                    "CPU 应保留 " + expected + " 单位 " + input.what() + "，实际为 " + remaining);
        }
    }
}
