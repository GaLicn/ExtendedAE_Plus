package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.StorageCells;
import appeng.me.helpers.BaseActionSource;
import com.extendedae_plus.util.smartDoubling.PatternScaler;
import me.ramidzkh.mekae2.AMItems;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.Action;
import mekanism.api.RelativeSide;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.api.chemical.gas.GasStack;
import mekanism.api.chemical.infuse.InfusionStack;
import mekanism.api.chemical.pigment.PigmentStack;
import mekanism.api.chemical.slurry.SlurryStack;
import mekanism.api.text.EnumColor;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.registries.MekanismGases;
import mekanism.common.registries.MekanismInfuseTypes;
import mekanism.common.registries.MekanismItems;
import mekanism.common.registries.MekanismPigments;
import mekanism.common.registries.MekanismSlurries;
import mekanism.common.resource.PrimaryResource;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.factory.TileEntityMetallurgicInfuserFactory;
import mekanism.common.tile.prefab.TileEntityConfigurableMachine;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.INPUT_FACE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.countItems;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.machine;
import static mekanism.common.capabilities.Capabilities.GAS_HANDLER;
import static mekanism.common.capabilities.Capabilities.INFUSION_HANDLER;
import static mekanism.common.capabilities.Capabilities.PIGMENT_HANDLER;
import static mekanism.common.capabilities.Capabilities.SLURRY_HANDLER;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MekanismMachineBatchGameTests {
    @GameTest(template = TEMPLATE)
    public static void chemicalBatchLimitUsesBuckets(GameTestHelper helper) {
        var redstone = MekanismKey.of(new InfusionStack(MekanismInfuseTypes.REDSTONE, 1));
        var encoded = PatternDetailsHelper.encodeProcessingPattern(
                new GenericStack[]{new GenericStack(redstone, 10)},
                new GenericStack[]{new GenericStack(AEItemKey.of(Items.REDSTONE), 1)});
        var pattern = PatternDetailsHelper.decodePattern(encoded, helper.getLevel());
        helper.assertTrue(pattern != null && PatternScaler.getComputedMul(pattern, 1) == 100,
                "10 mB 红石灌注液应在一桶材料上限内支持 100 份配方");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void ultimateInfusingFactoryBatchesItemAndInfusion(GameTestHelper helper) {
        var output = AEItemKey.of(MekanismItems.INFUSED_ALLOY.get());
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var redstone = MekanismKey.of(new InfusionStack(MekanismInfuseTypes.REDSTONE, 1));
        var infusion = new GenericStack(redstone, 10);
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "ultimate_infusing_factory"),
                List.of(new GenericStack(iron, 1), infusion), new GenericStack(output, 1), 24);
        addChemicalStock(helper, network, List.of(infusion), 24);
        var factory = (TileEntityMetallurgicInfuserFactory) network.target();
        configureSide(factory, INPUT_FACE, TransmissionType.ITEM, DataType.INPUT);
        configureSide(factory, INPUT_FACE, TransmissionType.INFUSION, DataType.INPUT);
        var infusions = network.inputCapability(INFUSION_HANDLER);
        var items = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);
        long capacity = infusions.getTankCapacity(0);
        helper.assertTrue(infusions.insertChemical(0, new InfusionStack(MekanismInfuseTypes.REDSTONE, capacity - 180),
                Action.EXECUTE).isEmpty(), "灌注工厂应接收预填的红石灌注液");

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "首批应占用一次 CPU 派发机会");
            int received = countItems(items, iron);
            helper.assertTrue(received == 18, "灌注液余量应将首批限制为 18 份，实收铁锭为 " + received);
            helper.assertTrue(infusions.getChemicalInTank(0).getAmount() == capacity, "首批应填满灌注液输入罐");
            network.assertCpuOutputs(output, 6, 18);
            helper.assertTrue(network.dispatchOnce() == 0, "灌注液输入罐已满时应暂停派发");
            factory.getInfusionTank().setStack(new InfusionStack(MekanismInfuseTypes.REDSTONE, capacity - 60));
            helper.assertTrue(network.dispatchOnce() == 1, "腾出灌注液空间后应派发六份尾批");
            helper.assertTrue(countItems(items, iron) == 24 && infusions.getChemicalInTank(0).getAmount() == capacity,
                    "尾批的铁锭和红石灌注液应按配方比例送达");
            network.assertCpuOutputs(output, 0, 24);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void infusingFactoryBatchesItemsWithSeparatelySuppliedRedstone(GameTestHelper helper) {
        var output = AEItemKey.of(MekanismItems.INFUSED_ALLOY.get());
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "ultimate_infusing_factory"),
                List.of(new GenericStack(iron, 1)), new GenericStack(output, 1), 24);
        var factory = (TileEntityMetallurgicInfuserFactory) network.target();
        configureSide(factory, INPUT_FACE, TransmissionType.ITEM, DataType.INPUT);
        var extraFace = INPUT_FACE.getOpposite();
        configureSide(factory, extraFace, TransmissionType.ITEM, DataType.EXTRA);
        var extra = factory.getCapability(ForgeCapabilities.ITEM_HANDLER, extraFace).orElseThrow(IllegalStateException::new);
        helper.assertTrue(extra.insertItem(0, new ItemStack(Items.REDSTONE, 24), false).isEmpty(),
                "独立辅料面应接收 24 个红石");
        var items = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenWaitUntil(() ->
                helper.assertTrue(factory.getInfusionTank().getStored() >= 240, "等待工厂将红石转化为灌注液"))
                .thenExecute(() -> {
                    helper.assertTrue(network.submitAndDispatchOnce() == 1, "铁锭应通过一次 CPU 派发");
                    helper.assertTrue(countItems(items, iron) == 24, "独立供应红石时，工厂应一次接收 24 个铁锭");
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
        var items = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "粉碎工厂应通过一次 CPU 派发接收跨槽原料");
            helper.assertTrue(countItems(items, cobblestone) == 80, "粉碎工厂各输入槽应共收到 80 个圆石");
            network.assertCpuOutputs(output, 0, 80);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void chemicalInfuserBatchesTwoGasInputs(GameTestHelper helper) {
        var sulfurTrioxide = MekanismKey.of(new GasStack(MekanismGases.SULFUR_TRIOXIDE, 1));
        var waterVapor = MekanismKey.of(new GasStack(MekanismGases.WATER_VAPOR, 1));
        var sulfuricAcid = MekanismKey.of(new GasStack(MekanismGases.SULFURIC_ACID, 1));
        var inputs = List.of(new GenericStack(sulfurTrioxide, 1), new GenericStack(waterVapor, 1));
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "chemical_infuser"),
                inputs, new GenericStack(sulfuricAcid, 1), 24);
        addChemicalStock(helper, network, inputs, 24);
        configureSide((TileEntityConfigurableMachine) network.target(), INPUT_FACE,
                TransmissionType.GAS, DataType.INPUT_OUTPUT);
        var gases = network.inputCapability(GAS_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "两种气体应通过一次 CPU 派发送达");
            helper.assertTrue(countChemical(gases, sulfurTrioxide) == 24 && countChemical(gases, waterVapor) == 24,
                    "化学灌注机应在独立输入罐中各收到 24 mB 原料");
            helper.assertTrue(countChemical(gases, sulfuricAcid) == 0, "未供电时产物罐应为空");
            network.assertCpuOutputs(sulfuricAcid, 0, 24);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void pigmentMixerBatchesTwoPigments(GameTestHelper helper) {
        var pigmentsByColor = MekanismPigments.PIGMENT_COLOR_LOOKUP;
        var red = MekanismKey.of(new PigmentStack(pigmentsByColor.get(EnumColor.RED), 1));
        var yellow = MekanismKey.of(new PigmentStack(pigmentsByColor.get(EnumColor.YELLOW), 1));
        var orange = MekanismKey.of(new PigmentStack(pigmentsByColor.get(EnumColor.ORANGE), 1));
        var inputs = List.of(new GenericStack(red, 1), new GenericStack(yellow, 1));
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "pigment_mixer"),
                inputs, new GenericStack(orange, 2), 24);
        addChemicalStock(helper, network, inputs, 24);
        configureSide((TileEntityConfigurableMachine) network.target(), INPUT_FACE,
                TransmissionType.PIGMENT, DataType.INPUT_OUTPUT);
        var pigments = network.inputCapability(PIGMENT_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "两种颜料应通过一次 CPU 派发送达");
            helper.assertTrue(countChemical(pigments, red) == 24 && countChemical(pigments, yellow) == 24,
                    "颜料混合机应在独立输入罐中各收到 24 mB 颜料");
            network.assertCpuOutputs(orange, 0, 48);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void chemicalWasherBatchesWaterAndSlurry(GameTestHelper helper) {
        var ironSlurries = MekanismSlurries.PROCESSED_RESOURCES.get(PrimaryResource.IRON);
        var dirtyIron = MekanismKey.of(new SlurryStack(ironSlurries.getDirtySlurry(), 1));
        var cleanIron = MekanismKey.of(new SlurryStack(ironSlurries.getCleanSlurry(), 1));
        var slurryInput = new GenericStack(dirtyIron, 1);
        var waterInput = new GenericStack(AEFluidKey.of(Fluids.WATER), 5);
        var network = new BatchDispatchTestNetwork(helper, machine("mekanism", "chemical_washer"),
                List.of(waterInput, slurryInput), new GenericStack(cleanIron, 1), 24);
        addChemicalStock(helper, network, List.of(slurryInput), 24);
        var washer = (TileEntityConfigurableMachine) network.target();
        configureSide(washer, INPUT_FACE, TransmissionType.SLURRY, DataType.INPUT);
        configureSide(washer, INPUT_FACE, TransmissionType.FLUID, DataType.INPUT);
        var slurries = network.inputCapability(SLURRY_HANDLER);
        var fluids = network.inputCapability(ForgeCapabilities.FLUID_HANDLER);

        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            helper.assertTrue(network.submitAndDispatchOnce() == 1, "矿浆和水应通过一次 CPU 派发送达");
            helper.assertTrue(countChemical(slurries, dirtyIron) == 24, "化学清洗机应接收 24 mB 污浊铁矿浆");
            helper.assertTrue(fluids.getFluidInTank(0).getAmount() == 120, "化学清洗机应接收 120 mB 水");
            network.assertCpuOutputs(cleanIron, 0, 24);
        }).thenSucceed();
    }

    private static void addChemicalStock(GameTestHelper helper, BatchDispatchTestNetwork network,
            List<GenericStack> inputs, int copies) {
        var cell = new ItemStack(AMItems.CHEMICAL_CELL_64K.get());
        var storage = StorageCells.getCellInventory(cell, null);
        helper.assertTrue(storage != null, "化学品存储元件应提供 AE2 库存");
        for (var input : inputs) {
            long total = input.amount() * copies;
            helper.assertTrue(storage.insert(input.what(), total, Actionable.MODULATE, new BaseActionSource()) == total,
                    "化学品存储元件应接收足额测试原料");
        }
        network.addStorageCell(cell);
    }

    private static void configureSide(TileEntityConfigurableMachine machine, Direction face,
            TransmissionType type, DataType dataType) {
        var side = RelativeSide.fromDirections(machine.getDirection(), face);
        var config = machine.getConfig();
        config.getConfig(type).setDataType(dataType, side);
        config.sideChanged(type, side);
    }

    private static long countChemical(IChemicalHandler<?, ?> handler, MekanismKey key) {
        long count = 0;
        for (int tank = 0; tank < handler.getTanks(); tank++) {
            var stack = handler.getChemicalInTank(tank);
            if (key.equals(MekanismKey.of(stack))) {
                count += stack.getAmount();
            }
        }
        return count;
    }
}
