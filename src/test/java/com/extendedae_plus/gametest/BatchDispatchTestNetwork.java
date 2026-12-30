package com.extendedae_plus.gametest;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.helpers.BaseActionSource;
import appeng.me.helpers.MachineSource;
import appeng.me.service.CraftingService;
import appeng.server.testworld.Plot;
import appeng.util.Platform;
import com.extendedae_plus.api.config.SmartDoublingMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.items.IItemHandler;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.UnaryOperator;

final class BatchDispatchTestNetwork {
    static final Direction INPUT_FACE = Direction.WEST;
    static final String TEMPLATE = "machine_batch_test";

    private final GameTestHelper helper;
    private final List<GenericStack> inputs;
    private final GenericStack output;
    private final int orderedCrafts;
    private final PatternProviderBlockEntity provider;
    private final DriveBlockEntity storageDrive;
    private final BlockEntity target;
    private Future<ICraftingPlan> calculation;
    private ICraftingPlan plan;

    BatchDispatchTestNetwork(GameTestHelper helper, Block targetBlock, List<GenericStack> inputs,
            GenericStack output, int orderedCrafts) {
        this(helper, targetBlock, inputs, output, orderedCrafts, 1, 1);
    }

    BatchDispatchTestNetwork(GameTestHelper helper, Block targetBlock, List<GenericStack> inputs,
            GenericStack output, int orderedCrafts, int itemCells, int cpuStorageBlocks) {
        this.helper = helper;
        this.inputs = inputs;
        this.output = output;
        this.orderedCrafts = orderedCrafts;
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(1, 1, 1));
        var providerPos = new BlockPos(3, 0, 2);
        var targetPos = providerPos.relative(INPUT_FACE.getOpposite());
        var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
        var cpuStorage = cpuStorageBlocks == 1 ? AEBlocks.CRAFTING_STORAGE_64K : AEBlocks.CRAFTING_STORAGE_256K;
        for (int y = 0; y < cpuStorageBlocks; y++) {
            plot.block(new BlockPos(0, y, 2), cpuStorage);
        }
        plot.cable("[1,2] 0 2");
        plot.creativeEnergyCell("1 0 1");
        var drivePos = new BlockPos(1, -1, 2);
        var drive = plot.drive(drivePos);
        for (int i = 0; i < itemCells; i++) {
            var items = drive.addItemCell64k();
            for (var input : inputs) {
                if (input.what() instanceof AEItemKey) {
                    long total = Math.multiplyExact(input.amount(), orderedCrafts);
                    items.add(input.what(), total / itemCells + (i < total % itemCells ? 1 : 0));
                }
            }
        }
        var fluids = drive.addFluidCell64k();
        for (var input : inputs) {
            if (input.what() instanceof AEFluidKey) {
                fluids.add(input.what(), Math.multiplyExact(input.amount(), orderedCrafts));
            }
        }
        plot.blockEntity(providerPos, AEBlocks.PATTERN_PROVIDER, blockEntity -> {
            var logic = blockEntity.getLogic();
            SmartDoublingMode.set(logic.getConfigManager(), SmartDoublingMode.MACHINE_AWARE);
            var encoded = PatternDetailsHelper.encodeProcessingPattern(inputs.toArray(GenericStack[]::new),
                    new GenericStack[] { output });
            helper.assertTrue(logic.getPatternInv().addItems(encoded).isEmpty(), "供应器未能收录处理样板");
        });
        plot.block(targetPos, targetBlock);
        plot.build(level, Platform.getFakePlayer(level, null), origin);
        provider = (PatternProviderBlockEntity) level.getBlockEntity(origin.offset(providerPos));
        storageDrive = (DriveBlockEntity) level.getBlockEntity(origin.offset(drivePos));
        target = level.getBlockEntity(origin.offset(targetPos));
    }

    BlockEntity target() {
        return target;
    }

    PatternProviderBlockEntity providerBlockEntity() {
        return provider;
    }

    static Block machine(String mod, String id) {
        var key = new ResourceLocation(mod, id);
        return BuiltInRegistries.BLOCK.getOptional(key)
                .orElseThrow(() -> new IllegalStateException("测试机器未注册 " + key));
    }

    void addStorageCell(ItemStack cell) {
        helper.assertTrue(storageDrive.getInternalInventory().addItems(cell).isEmpty(), "驱动器未接收测试存储元件");
    }

    <T> T inputCapability(Capability<T> capability) {
        var handler = target.getCapability(capability, INPUT_FACE).orElse(null);
        helper.assertTrue(handler != null, "机器面向供应器的一侧缺少输入能力 " + capability);
        return handler;
    }

    static int countItems(IItemHandler items, AEItemKey key) {
        int count = 0;
        for (int slot = 0; slot < items.getSlots(); slot++) {
            var stack = items.getStackInSlot(slot);
            if (key.matches(stack)) count += stack.getCount();
        }
        return count;
    }

    void assertCpuOutputs(AEKey key, long pending, long waiting) {
        var logic = cpu().craftingLogic;
        long actualPending = logic.getPendingOutputs(key);
        long actualWaiting = logic.getWaitingFor(key);
        helper.assertTrue(actualPending == pending && actualWaiting == waiting,
                "CPU 待派发产物应为 " + pending + "，待回收产物应为 " + waiting
                        + "，实际分别为 " + actualPending + " 和 " + actualWaiting);
    }

    PatternProviderLogic providerLogic() {
        return provider.getLogic();
    }

    CraftingCPUCluster cpu() {
        var cpus = provider.getLogic().getGrid().getCraftingService().getCpus().stream()
                .filter(CraftingCPUCluster.class::isInstance).map(CraftingCPUCluster.class::cast).toList();
        helper.assertTrue(cpus.size() == 1, "测试网络应只有一台普通 AE2 合成 CPU");
        var cpu = cpus.get(0);
        helper.assertTrue(cpu.getCoProcessors() == 0, "测试 CPU 应只有一次派发机会");
        return cpu;
    }

    void awaitPlan() {
        awaitPlan(UnaryOperator.identity());
    }

    void awaitPlan(UnaryOperator<ICraftingSimulationRequester> request) {
        helper.assertTrue(provider.getMainNode().isActive(), "供应器尚未连接到已供电的网络");
        var grid = provider.getLogic().getGrid();
        var crafting = grid.getCraftingService();
        cpu();
        helper.assertTrue(!crafting.getCraftingFor(output.what()).isEmpty(), "处理样板尚未发布");
        if (calculation == null) {
            var available = grid.getStorageService().getCachedInventory();
            for (var input : inputs) {
                helper.assertTrue(available.get(input.what()) >= input.amount() * orderedCrafts,
                        "仓库尚未发布足额原料 " + input.what());
            }
            var source = new MachineSource(grid::getPivot);
            calculation = crafting.beginCraftingCalculation(helper.getLevel(), request.apply(() -> source), output.what(),
                    Math.multiplyExact(output.amount(), orderedCrafts), CalculationStrategy.REPORT_MISSING_ITEMS);
        }
        helper.assertTrue(calculation.isDone(), "正在计算合成计划");
        try {
            plan = calculation.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } catch (ExecutionException failed) {
            throw new IllegalStateException("合成计划计算失败", failed.getCause());
        }
        helper.assertTrue(!plan.simulation(), "合成计划缺少原料 " + plan.missingItems().keySet());
    }

    ICraftingPlan plan() {
        return plan;
    }

    void submit() {
        var service = provider.getLogic().getGrid().getCraftingService();
        var submission = service.submitJob(plan, null, cpu(), true, new BaseActionSource());
        helper.assertTrue(submission.successful(), "CPU 拒绝合成计划 " + submission.errorCode());
    }

    int submitAndDispatchOnce() {
        submit();
        return dispatchOnce();
    }

    int dispatchOnce() {
        var grid = provider.getLogic().getGrid();
        return cpu().craftingLogic.executeCrafting(1, (CraftingService) grid.getCraftingService(),
                grid.getEnergyService(), helper.getLevel());
    }
}
