package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.orientation.BlockOrientation;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEItems;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.helpers.BaseActionSource;
import com.moakiee.ae2lt.blockentity.OverloadProcessingFactoryBlockEntity;
import com.moakiee.ae2lt.me.key.LightningKey;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LightningTechBatchGameTests {
    @GameTest(template = "machine_batch_test", timeoutTicks = 1200)
    public static void overloadFactoryDispatches1024FirmamentWireOrderAcrossReplacement(GameTestHelper helper) {
        var dust = item("ae2lt:overload_crystal_dust");
        var string = item("minecraft:string");
        var essence = item("ae2lt:firmament_essence");
        var membrane = item("minecraft:phantom_membrane");
        var wire = item("ae2lt:firmament_superconducting_wire");
        var factory = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("ae2lt:overload_processing_factory")).orElseThrow();
        var level = helper.getLevel();
        var recipeId = new ResourceLocation("ae2lt:overload_processing/firmament_superconducting_wire");
        var recipe = level.getRecipeManager().byKey(recipeId).orElseThrow();
        var result = recipe.getResultItem(level.registryAccess());
        helper.assertTrue(wire.matches(result) && result.getCount() == 1, "过载处理配方每份应产出一个苍穹超导丝");
        var inputs = List.of(new GenericStack(dust, 1024), new GenericStack(string, 128),
                new GenericStack(essence, 2), new GenericStack(membrane, 4));
        var network = new BatchDispatchTestNetwork(helper, factory, inputs, new GenericStack(wire, 1), 1024, 3, 5);
        var pos = network.target().getBlockPos();
        var items = level.getBlockEntity(pos).getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.WEST).orElse(null);
        var fluids = level.getBlockEntity(pos).getCapability(ForgeCapabilities.FLUID_HANDLER, Direction.WEST).orElse(null);
        helper.assertTrue(items != null && items.getSlots() == 11, "供应器连接面应公开九个输入槽、矩阵槽与输出槽");
        helper.assertTrue(fluids != null && fluids.getTanks() == 2, "过载处理工厂应公开输入和输出流体罐");
        for (int slot = 0; slot < items.getSlots(); slot++) {
            helper.assertTrue(items.getStackInSlot(slot).isEmpty(), "下单前工厂物品槽应为空");
            if (slot < 9) helper.assertTrue(items.getSlotLimit(slot) == 16_384, "每个物品输入槽容量应为 16384");
        }
        var expected = Map.of(dust, 98_304, string, 12_288, essence, 192, membrane, 384);
        Map<AEItemKey, Integer> drops = new HashMap<>();
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            Map<Long, Long> batches = new HashMap<>();
            network.plan().patternTimes().forEach((pattern, times) -> {
                var product = pattern.getPrimaryOutput();
                helper.assertTrue(wire.equals(product.what()), "计划中应只包含苍穹超导丝处理样板");
                batches.merge(product.amount(), times, Long::sum);
            });
            helper.assertTrue(batches.equals(Map.of(96L, 10L, 64L, 1L)),
                    "1024 个苍穹超导丝应规划为十批 96 份和一批 64 份，实际为 " + batches);
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "首批应只消耗一次 CPU 派发机会");
            assertReceived(helper, items, expected);
            for (int tank = 0; tank < fluids.getTanks(); tank++) {
                helper.assertTrue(fluids.getTankCapacity(tank) == 1_024_000 && fluids.getFluidInTank(tank).isEmpty(),
                        "苍穹超导丝配方应保持 1024000 mB 的输入、输出罐均为空");
            }
            var cpu = network.cpu().craftingLogic;
            assertCpuBalance(helper, cpu, wire, inputs, 928, 96);

            helper.assertTrue(level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()), "应移除原有工厂");
            helper.assertTrue(network.dispatchOnce() == 0, "工厂拆除后不得从 CPU 继续派发");
            assertCpuBalance(helper, cpu, wire, inputs, 928, 96);
        }).thenExecuteAfter(2, () -> {
            // 苍穹源质的自定义掉落实体会延迟加入世界，需在后续刻统计。
            for (var drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1))) {
                var stack = drop.getItem();
                drops.merge(AEItemKey.of(stack), stack.getCount(), Integer::sum);
                drop.discard();
            }
            helper.assertTrue(drops.equals(expected), "拆除工厂应掉落已经收到的 96 份原料，实际为 " + drops);

            helper.assertTrue(level.setBlockAndUpdate(pos, factory.defaultBlockState()), "应在原位重放空工厂");
            helper.assertTrue(network.dispatchOnce() == 1, "原位重放工厂后应只用一次机会派发第二批");
            var replacement = level.getBlockEntity(pos).getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.WEST).orElse(null);
            helper.assertTrue(replacement != null && replacement != items, "第二批应写入新工厂的库存");
            assertReceived(helper, replacement, expected);
            assertCpuBalance(helper, network.cpu().craftingLogic, wire, inputs, 832, 192);
        }).thenWaitUntil(() -> {
            var grid = network.providerLogic().getGrid();
            helper.assertTrue(level.getBlockEntity(pos) instanceof OverloadProcessingFactoryBlockEntity replacement
                    && replacement.getMainNode().getGrid() == grid, "重放的工厂尚未连接到原 ME 网络");
        }).thenExecute(() -> {
            var replacement = (OverloadProcessingFactoryBlockEntity) level.getBlockEntity(pos);
            var grid = network.providerLogic().getGrid();
            var drive = grid.getMachines(DriveBlockEntity.class).iterator().next();
            var cell = item("ae2lt:lightning_storage_component_iii").toStack();
            helper.assertTrue(drive.getInternalInventory().addItems(cell).isEmpty(), "驱动器应收录闪电存储元件");
            long stored = grid.getStorageService().getInventory().insert(
                    LightningKey.HIGH_VOLTAGE, 1024, Actionable.MODULATE, new BaseActionSource());
            helper.assertTrue(stored == 1024, "应存入加工整张订单需要的 1024 道高压闪电");
            startProcessing(helper, replacement);
        }).thenWaitUntil(() -> {
            var cpu = network.cpu().craftingLogic;
            helper.assertTrue(cpu.getPendingOutputs(wire) == 0 && cpu.getWaitingFor(wire) == 96,
                    "重新放置的工厂应完成 CPU 中余下的 928 份订单，只等待掉落原料对应的 96 个成品");
        }).thenExecute(() -> {
            var replacement = level.getBlockEntity(pos).getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.WEST).orElse(null);
            helper.assertTrue(replacement != null, "新工厂的输入槽应可用");
            for (var drop : drops.entrySet()) {
                var stack = drop.getKey().toStack(drop.getValue());
                for (int slot = 0; slot < 9 && !stack.isEmpty(); slot++) {
                    stack = replacement.insertItem(slot, stack, false);
                }
                helper.assertTrue(stack.isEmpty(), "拆除时掉落的原料应全部放回空工厂");
            }
        }).thenWaitUntil(() -> {
            var grid = network.providerLogic().getGrid();
            var stored = grid.getStorageService().getCachedInventory();
            helper.assertTrue(!network.cpu().isBusy() && stored.get(wire) == 1024,
                    "补回掉落原料后应有 1024 个苍穹超导丝入库，且 CPU 恢复空闲，实际为 " + stored.get(wire));
            helper.assertTrue(stored.get(LightningKey.HIGH_VOLTAGE) == 0, "整单应恰好消耗 1024 道高压闪电");
        }).thenSucceed();
    }

    private static void startProcessing(GameTestHelper helper, OverloadProcessingFactoryBlockEntity factory) {
        var matrices = item("ae2lt:lightning_collapse_matrix").toStack(12);
        var matrixRemainder = factory.getMatrixInventory().insertItem(factory.getMatrixSlot(), matrices, false);
        helper.assertTrue(matrixRemainder.isEmpty(), "应安装用于加快加工测试的 12 枚闪电坍缩矩阵");
        helper.assertTrue(factory.getUpgrades().addItems(AEItems.SPEED_CARD.stack(4)).isEmpty(), "应安装四张速度卡");
        var side = BlockOrientation.get(factory).getRelativeSide(Direction.WEST);
        factory.updateOutputSides(EnumSet.of(side));
        factory.setAutoExportEnabled(true);
        var energy = factory.getCapability(ForgeCapabilities.ENERGY, Direction.EAST).orElse(null);
        helper.assertTrue(energy != null && energy.receiveEnergy(energy.getMaxEnergyStored(), false) >= 200_000_000,
                "应提供足够的外部 FE 供整单加工");
    }

    private static void assertReceived(GameTestHelper helper, IItemHandler inventory, Map<AEItemKey, Integer> expected) {
        Map<AEItemKey, Integer> received = new HashMap<>();
        for (int slot = 0; slot < 9; slot++) {
            var stack = inventory.getStackInSlot(slot);
            helper.assertTrue(!stack.isEmpty(), "96 份配方应占用全部九个输入槽，空槽为 " + slot);
            received.merge(AEItemKey.of(stack), stack.getCount(), Integer::sum);
        }
        helper.assertTrue(received.equals(expected), "过载处理工厂应收到 96 份完整原料，实际为 " + received);
        helper.assertTrue(inventory.getStackInSlot(9).isEmpty() && inventory.getStackInSlot(10).isEmpty(),
                "派发时矩阵槽和输出槽均应为空");
    }

    private static void assertCpuBalance(GameTestHelper helper, CraftingCpuLogic cpu, AEItemKey output,
            List<GenericStack> inputs, int pending, int waiting) {
        helper.assertTrue(cpu.getPendingOutputs(output) == pending && cpu.getWaitingFor(output) == waiting,
                "CPU 应有 " + pending + " 份待发和 " + waiting + " 个成品待回收");
        var cpuStock = cpu.getInventory().list;
        for (var input : inputs) {
            helper.assertTrue(cpuStock.get(input.what()) == pending * input.amount(),
                    "CPU 应保留余下 " + pending + " 份的 " + input.what() + "，实际为 " + cpuStock.get(input.what()));
        }
    }

    private static AEItemKey item(String id) {
        return AEItemKey.of(BuiltInRegistries.ITEM.getOptional(new ResourceLocation(id)).orElseThrow());
    }
}
