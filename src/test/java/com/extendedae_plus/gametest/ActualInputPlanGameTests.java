package com.extendedae_plus.gametest;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.util.smartDoubling.ActualInputPlan;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.INPUT_FACE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.countItems;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ActualInputPlanGameTests {
    private static final AEItemKey IRON = AEItemKey.of(Items.IRON_INGOT);
    private static final AEItemKey OUTPUT = AEItemKey.of(Items.COMPASS);

    private ActualInputPlanGameTests() {
    }

    @GameTest(template = TEMPLATE, batch = "actual_input_plan", timeoutTicks = 600)
    public static void adaptedBatchUsesTheSameCapacityAndCommitPlan(GameTestHelper helper) {
        var retained = AEItemKey.of(Items.REDSTONE);
        var network = new BatchDispatchTestNetwork(helper, Blocks.STRUCTURE_BLOCK,
                List.of(new GenericStack(IRON, 1), new GenericStack(retained, 1)),
                new GenericStack(OUTPUT, 1), 4);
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
        MachineBatchTestMod.attachInputs(network.target(), inventory, null, null);
        var settled = new AtomicInteger();
        var inputAdapter = new ProviderBatchTargets.InputAdapter() {
            @Override
            public ActualInputPlan plan(Direction side, KeyCounter[] held) {
                return ActualInputPlan.of(Map.of(IRON, held == null ? 1L : 4L),
                        Map.of(retained, 1L), Map.of(OUTPUT, 1L));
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
                    (ISmartDoublingHolder) logic, () -> Set.of(side), ignored -> null, false, false, Set.of(),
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
                List.of(new GenericStack(IRON, 2)), new GenericStack(OUTPUT, 1), 1);
        var inventory = new ItemStackHandler(2);
        MachineBatchTestMod.attachInputs(network.target(), inventory, null, null);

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
                List.of(new GenericStack(IRON, 2)), new GenericStack(OUTPUT, 1), 1);
        var inventory = new ItemStackHandler(1) {
            @Override
            public int getSlotLimit(int slot) {
                return 1;
            }
        };
        MachineBatchTestMod.attachInputs(network.target(), inventory, null, null);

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
                List.of(new GenericStack(IRON, 1)), new GenericStack(OUTPUT, 1), 1);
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
                List.of(new GenericStack(IRON, 1)), new GenericStack(OUTPUT, 1), 1);
        var inventory = new ItemStackHandler(1);
        MachineBatchTestMod.attachInputs(network.target(), inventory, null, null);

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
}
