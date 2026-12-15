package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.me.cells.BasicCellInventory;
import appeng.me.helpers.BaseActionSource;
import com.extendedae_plus.util.smartDoubling.PatternScaler;
import me.ramidzkh.mekae2.AMItems;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.Action;
import mekanism.api.RelativeSide;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.registries.MekanismChemicals;
import mekanism.common.registries.MekanismItems;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.factory.TileEntityItemStackChemicalToItemStackFactory;
import mekanism.common.tile.prefab.TileEntityConfigurableMachine;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.INPUT_FACE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.countItems;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.machine;
import static mekanism.common.capabilities.Capabilities.CHEMICAL;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class MekanismMachineBatchGameTests {
    @GameTest(template = TEMPLATE)
    public static void chemicalBatchLimitUsesBuckets(GameTestHelper helper) {
        var chemical = MekanismKey.of(new ChemicalStack(MekanismChemicals.REDSTONE.get(), 1));
        var encoded = PatternDetailsHelper.encodeProcessingPattern(
                List.of(new GenericStack(chemical, 10)),
                List.of(new GenericStack(AEItemKey.of(Items.REDSTONE), 1)));
        var pattern = PatternDetailsHelper.decodePattern(encoded, helper.getLevel());
        helper.assertTrue(pattern != null && PatternScaler.getComputedMul(pattern, 1) == 100,
                "10 mB 化学品在单桶限制下应允许 100 倍");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void ultimateInfusingFactoryBatchesItemAndChemical(GameTestHelper helper) {
        var output = AEItemKey.of(MekanismItems.INFUSED_ALLOY.get());
        var copper = AEItemKey.of(Items.COPPER_INGOT);
        var redstone = MekanismKey.of(new ChemicalStack(MekanismChemicals.REDSTONE.get(), 1));
        var chemicalInput = new GenericStack(redstone, 10);
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "ultimate_infusing_factory"),
                List.of(new GenericStack(copper, 1), chemicalInput), new GenericStack(output, 1), 24);
        addChemicalStock(helper, network, List.of(chemicalInput), 24);
        var factory = (TileEntityItemStackChemicalToItemStackFactory) network.target();
        configureSide(factory, INPUT_FACE, TransmissionType.ITEM, DataType.INPUT);
        configureSide(factory, INPUT_FACE, TransmissionType.CHEMICAL, DataType.INPUT);
        var chemicals = network.inputCapability(CHEMICAL.block());
        var items = network.inputCapability(Capabilities.ItemHandler.BLOCK);
        long capacity = chemicals.getChemicalTankCapacity(0);
        helper.assertTrue(chemicals.insertChemical(0, redstone.withAmount(capacity - 180), Action.EXECUTE).isEmpty(),
                "灌注工厂未接收预填的红石化学品");

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "首批应占用一次 CPU 派发机会");
            int received = countItems(items, copper);
            helper.assertTrue(received == 18, "首批应由化学品余量限制为 18 个铜锭，实际为 " + received);
            helper.assertTrue(chemicals.getChemicalInTank(0).getAmount() == capacity, "首批应填满化学品输入罐");
            network.assertCpuOutputs(output, 6, 18);
            helper.assertTrue(network.dispatchOnce() == 0, "满罐时应暂停派发");
            factory.getChemicalTank().setStack(redstone.withAmount(capacity - 60));
            helper.assertTrue(network.dispatchOnce() == 1, "腾出化学品空间后应派发六份尾批");
            helper.assertTrue(countItems(items, copper) == 24 && chemicals.getChemicalInTank(0).getAmount() == capacity,
                    "尾批的铜锭和红石化学品应按配方比例送达");
            network.assertCpuOutputs(output, 0, 24);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void infusingFactoryBatchesItemsWithSeparatelySuppliedRedstone(GameTestHelper helper) {
        var output = AEItemKey.of(MekanismItems.INFUSED_ALLOY.get());
        var copper = AEItemKey.of(Items.COPPER_INGOT);
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "ultimate_infusing_factory"),
                List.of(new GenericStack(copper, 1)), new GenericStack(output, 1), 24);
        var factory = (TileEntityItemStackChemicalToItemStackFactory) network.target();
        configureSide(factory, INPUT_FACE, TransmissionType.ITEM, DataType.INPUT);
        var extraFace = INPUT_FACE.getOpposite();
        configureSide(factory, extraFace, TransmissionType.ITEM, DataType.EXTRA);
        var extra = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, factory.getBlockPos(), extraFace);
        helper.assertTrue(extra != null && extra.insertItem(0, new ItemStack(Items.REDSTONE, 24), false).isEmpty(),
                "独立辅料面应接收 24 个红石");
        var items = network.inputCapability(Capabilities.ItemHandler.BLOCK);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenWaitUntil(() ->
                helper.assertTrue(factory.getChemicalTank().getStored() >= 240, "等待工厂将红石转化为化学品"))
                .thenExecute(() -> {
                    helper.assertTrue(network.submitAndDispatchOnce() == 1, "铜锭应通过一次 CPU 派发");
                    helper.assertTrue(countItems(items, copper) == 24, "独立供应红石时工厂应一次接收 24 个铜锭");
                    network.assertCpuOutputs(output, 0, 24);
                }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void ultimateCrushingFactoryBatchesAcrossInputSlots(GameTestHelper helper) {
        var cobblestone = AEItemKey.of(Items.COBBLESTONE);
        var output = AEItemKey.of(Items.GRAVEL);
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "ultimate_crushing_factory"),
                List.of(new GenericStack(cobblestone, 1)), new GenericStack(output, 1), 80);
        configureSide((TileEntityConfigurableMachine) network.target(), INPUT_FACE, TransmissionType.ITEM, DataType.INPUT);
        var items = network.inputCapability(Capabilities.ItemHandler.BLOCK);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "粉碎工厂应通过一次派发接收跨槽原料");
            helper.assertTrue(countItems(items, cobblestone) == 80, "粉碎工厂各输入槽应共收到 80 个圆石");
            network.assertCpuOutputs(output, 0, 80);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void chemicalInfuserBatchesTwoChemicalInputs(GameTestHelper helper) {
        var sulfurTrioxide = MekanismKey.of(new ChemicalStack(MekanismChemicals.SULFUR_TRIOXIDE.get(), 1));
        var waterVapor = MekanismKey.of(new ChemicalStack(MekanismChemicals.WATER_VAPOR.get(), 1));
        var sulfuricAcid = MekanismKey.of(new ChemicalStack(MekanismChemicals.SULFURIC_ACID.get(), 1));
        var inputs = List.of(new GenericStack(sulfurTrioxide, 1), new GenericStack(waterVapor, 1));
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "chemical_infuser"),
                inputs, new GenericStack(sulfuricAcid, 1), 24);
        addChemicalStock(helper, network, inputs, 24);
        configureSide((TileEntityConfigurableMachine) network.target(), INPUT_FACE,
                TransmissionType.CHEMICAL, DataType.INPUT_OUTPUT);
        var chemicals = network.inputCapability(CHEMICAL.block());

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "两种化学品应通过一次 CPU 派发送达");
            helper.assertTrue(countChemical(chemicals, sulfurTrioxide) == 24 && countChemical(chemicals, waterVapor) == 24,
                    "化学灌注机应在独立输入罐中各收到 24 mB 原料");
            helper.assertTrue(countChemical(chemicals, sulfuricAcid) == 0, "未供电时产物罐应为空");
            network.assertCpuOutputs(sulfuricAcid, 0, 24);
        }).thenSucceed();
    }

    private static void addChemicalStock(GameTestHelper helper, BatchDispatchTestNetwork network,
            List<GenericStack> inputs, int copies) {
        var cell = new ItemStack(AMItems.CHEMICAL_CELL_64K.get());
        var storage = BasicCellInventory.createInventory(cell, null);
        for (var input : inputs) {
            long total = input.amount() * copies;
            helper.assertTrue(storage.insert(input.what(), total, Actionable.MODULATE, new BaseActionSource()) == total,
                    "化学品存储元件未接收足额测试原料");
        }
        network.addStorageCell(cell);
    }

    private static void configureSide(TileEntityConfigurableMachine machine, Direction face,
            TransmissionType type, DataType dataType) {
        var side = RelativeSide.fromDirections(machine.getDirection(), face);
        var config = machine.getConfig();
        if (config.getConfig(type).setDataType(dataType, side)) {
            config.sideChanged(type, side);
        }
    }

    private static long countChemical(IChemicalHandler handler, MekanismKey key) {
        long count = 0;
        for (int tank = 0; tank < handler.getChemicalTanks(); tank++) {
            var stack = handler.getChemicalInTank(tank);
            if (key.equals(MekanismKey.of(stack))) count += stack.getAmount();
        }
        return count;
    }
}
