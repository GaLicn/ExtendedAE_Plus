package com.extendedae_plus.gametest;

import appbot.ae2.ManaKey;
import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.StorageCells;
import appeng.me.helpers.BaseActionSource;
import com.glodblock.github.appflux.common.me.key.FluxKey;
import com.glodblock.github.appflux.common.me.key.type.EnergyType;
import com.hollingsworth.arsnouveau.api.source.ISourceCap;
import com.hollingsworth.arsnouveau.common.block.tile.SourceJarTile;
import com.wintercogs.appliedpneumatics.common.me.keys.AirKey;
import gripe._90.arseng.me.key.SourceKey;
import me.desht.pneumaticcraft.api.PNCCapabilities;
import mekanism.api.RelativeSide;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.TileEntityEnergyCube;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.util.UnitDisplayUtils.EnergyUnit;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import vazkii.botania.common.block.block_entity.mana.ManaPoolBlockEntity;

import java.util.List;
import java.util.function.LongSupplier;

import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.INPUT_FACE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.machine;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class AppliedResourceBatchGameTests {
    private static final AEItemKey OUTPUT = AEItemKey.of(Items.GOLD_NUGGET);
    private static final int CRAFTS = 10;

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void manaBatchesIntoDilutedPool(GameTestHelper helper) {
        var network = network(helper, "botania", "diluted_mana_pool", ManaKey.KEY, 200, "appbot", "mana_cell_64k");
        var pool = (ManaPoolBlockEntity) network.target();
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            pool.receiveMana(9_250);
            assertBatch(helper, network, pool::getCurrentMana, 200);
            pool.receiveMana(-1_000);
            assertTail(helper, network, pool::getCurrentMana, 200, 5);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void sourceBatchesIntoSourceJar(GameTestHelper helper) {
        var network = network(helper, "ars_nouveau", "source_jar", SourceKey.KEY, 200, "arseng", "source_storage_cell_64k");
        var jar = (SourceJarTile) network.target();
        ISourceCap source = jar.getSourceStorage();
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            source.setSource(9_250);
            assertBatch(helper, network, source::getSource, 200);
            source.setSource(source.getSource() - 1_000);
            assertTail(helper, network, source::getSource, 200, 5);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void fluxBatchesIntoEnergyCube(GameTestHelper helper) {
        var network = network(helper, "mekanism", "basic_energy_cube", FluxKey.of(EnergyType.FE), 200,
                "appflux", "fe_64k_cell");
        var cube = (TileEntityEnergyCube) network.target();
        var side = RelativeSide.fromDirections(cube.getDirection(), INPUT_FACE);
        var config = cube.getConfig();
        if (config.getConfig(TransmissionType.ENERGY).setDataType(DataType.INPUT, side)) {
            config.sideChanged(TransmissionType.ENERGY, side);
        }
        var energy = network.inputCapability(Capabilities.EnergyStorage.BLOCK);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            var container = cube.getEnergyContainer();
            container.setEnergy(container.getMaxEnergy() - EnergyUnit.FORGE_ENERGY.convertFrom(750));
            int simulated = energy.receiveEnergy(2_000, true);
            helper.assertTrue(simulated == 750, "能量立方应开放 750 FE 的输入空间，实际为 " + simulated);
            assertBatch(helper, network, energy::getEnergyStored, 200);
            container.setEnergy(container.getEnergy() - EnergyUnit.FORGE_ENERGY.convertFrom(1_000));
            assertTail(helper, network, energy::getEnergyStored, 200, 5);
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void airBatchesIntoCompressor(GameTestHelper helper) {
        var network = network(helper, "pneumaticcraft", "air_compressor", AirKey.INSTANCE, 600,
                "appliedpneumatics", "air_cell_64k");
        var compressor = network.target();
        helper.getLevel().setBlockAndUpdate(compressor.getBlockPos(),
                compressor.getBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, INPUT_FACE));
        var air = network.inputCapability(PNCCapabilities.AIR_HANDLER_MACHINE);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            air.addAir(23_000 - air.getAir());
            assertBatch(helper, network, air::getAir, 600);
            air.addAir(-3_000);
            assertTail(helper, network, air::getAir, 600, 5);
        }).thenSucceed();
    }

    private static BatchDispatchTestNetwork network(GameTestHelper helper, String machineMod, String machineId,
            AEKey key, long amount, String cellMod, String cellId) {
        var network = new BatchDispatchTestNetwork(helper, machine(machineMod, machineId),
                List.of(new GenericStack(key, amount)), new GenericStack(OUTPUT, 1), CRAFTS);
        var id = ResourceLocation.fromNamespaceAndPath(cellMod, cellId);
        var cell = new ItemStack(BuiltInRegistries.ITEM.getOptional(id).orElseThrow());
        var storage = StorageCells.getCellInventory(cell, null);
        long total = amount * CRAFTS;
        helper.assertTrue(storage != null && storage.insert(key, total, Actionable.MODULATE, new BaseActionSource()) == total,
                "存储元件未接收足额测试原料 " + id);
        network.addStorageCell(cell);
        return network;
    }

    private static void assertBatch(GameTestHelper helper, BatchDispatchTestNetwork network,
            LongSupplier stored, long units) {
        long before = stored.getAsLong();
        helper.assertTrue(network.submitAndDispatchOnce() == 1, "首批应占用一次 CPU 派发机会");
        helper.assertTrue(stored.getAsLong() - before == 3 * units, "目标应收到三份原料，实收 " + (stored.getAsLong() - before));
        network.assertCpuOutputs(OUTPUT, 7, 3);
        helper.assertTrue(network.dispatchOnce() == 0, "剩余空间不足一份时应暂停派发");
        helper.assertTrue(stored.getAsLong() - before == 3 * units, "模拟容量检查不得改变目标存量");
    }

    private static void assertTail(GameTestHelper helper, BatchDispatchTestNetwork network,
            LongSupplier stored, long units, int copies) {
        long before = stored.getAsLong();
        helper.assertTrue(network.dispatchOnce() == 1, "腾出空间后应恢复派发");
        helper.assertTrue(stored.getAsLong() - before == units * copies, "目标应按新增空间接收原料");
        network.assertCpuOutputs(OUTPUT, 7 - copies, 3 + copies);
    }
}
