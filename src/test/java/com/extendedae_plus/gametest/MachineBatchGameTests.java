package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.crafting.CraftingPlan;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.helpers.BaseActionSource;
import appeng.me.helpers.MachineSource;
import appeng.me.service.CraftingService;
import appeng.server.testworld.Plot;
import appeng.util.Platform;
import com.extendedae_plus.api.bridge.CompatUpgradeProvider;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.IMachineBatchProvider;
import com.extendedae_plus.compat.PatternProviderLogicVirtualCompatBridge;
import com.extendedae_plus.config.ModConfig;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.smartDoubling.ItemBatchLayout;
import com.extendedae_plus.util.smartDoubling.PatternScaler;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import net.pedroksl.advanced_ae.common.entities.AdvCraftingBlockEntity;
import net.pedroksl.advanced_ae.common.entities.AdvPatternProviderEntity;
import net.pedroksl.advanced_ae.common.patterns.AdvPatternDetailsEncoder;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MachineBatchGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TEMPLATE = "machine_batch_test";
    private static final AEItemKey A = AEItemKey.of(Items.IRON_INGOT);
    private static final AEItemKey B = AEItemKey.of(Items.REDSTONE);
    private static final AEItemKey OUTPUT = AEItemKey.of(Items.COMPASS);
    private static final AEItemKey RAW_A = AEItemKey.of(Items.FLINT);
    private static final AEItemKey RAW_B = AEItemKey.of(Items.CLAY_BALL);
    private static final BlockPos PROVIDER = new BlockPos(3, 0, 2);
    private static final BlockPos MACHINE = new BlockPos(4, 0, 2);
    private static final BlockPos UPSTREAM_PROVIDER = new BlockPos(2, 1, 2);
    private static final BlockPos UPSTREAM_CHEST = new BlockPos(2, 2, 2);

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void firstBatchRunsBeforeUpstreamReturns(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 32, 32);
        var order = new Order(network, 64);
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(32, 2))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenWaitUntil(network::expectUpstreamInputs)
                .thenExecute(() -> {
                    network.process(32);
                    network.finishUpstream();
                })
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.expectFinished(64))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void sameMachineChangesFrom64To256(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 192, 0);
        var first = new Order(network, 64);
        var second = new Order(network, 128);
        helper.startSequence()
                .thenWaitUntil(first::start)
                .thenExecute(() -> first.checkPlan(32, 2))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.expectFinished(64))
                .thenExecute(() -> network.machine.capacity = 256)
                .thenWaitUntil(second::start)
                .thenExecute(() -> second.checkPlan(128, 1))
                .thenWaitUntil(() -> network.machine.expect(256, 128))
                .thenExecute(() -> network.process(128))
                .thenWaitUntil(() -> network.expectFinished(192))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void largeMachineStartsWithPartialSupplies(GameTestHelper helper) {
        var network = new TestNetwork(helper, 256, 32, 96);
        var order = new Order(network, 128);
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(128, 1))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenWaitUntil(network::expectUpstreamInputs)
                .thenExecute(() -> {
                    network.process(32);
                    network.finishUpstream();
                })
                .thenWaitUntil(() -> network.machine.expect(192, 96))
                .thenExecute(() -> network.process(96))
                .thenWaitUntil(() -> network.expectFinished(128))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void safeModeSendsThirtyTwoFullSetsWithAllMaterialsPresent(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 64, 0);
        SmartDoublingMode.set(network.provider.getLogic().getConfigManager(), SmartDoublingMode.MACHINE_AWARE);
        var order = new Order(network, 64);
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(32, 2))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.expectFinished(64))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void legacyModeRetainsSingleLargeBatchAndPendingMaterials(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 64, 0);
        SmartDoublingMode.set(network.provider.getLogic().getConfigManager(), SmartDoublingMode.LEGACY);
        var order = new Order(network, 64);
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(64, 1))
                .thenWaitUntil(() -> network.machine.expect(128, 0))
                .thenExecute(() -> {
                    var saved = new CompoundTag();
                    network.provider.getLogic().writeToNBT(saved);
                    var queue = saved.getList(PatternProviderLogic.NBT_SEND_LIST, Tag.TAG_COMPOUND);
                    check(queue.size() == 1, "旧版待发队列应只有未放入机器的 B，实际为 " + queue);
                    var pending = GenericStack.readTag(queue.getCompound(0));
                    check(pending != null && pending.what().equals(B) && pending.amount() == 64,
                            "旧版应保留 64 个待发 B，实际为 " + pending);
                    check(network.grid().getCraftingService().getCpus().iterator().next().isBusy(),
                            "机器未提供成品前订单应保留");
                })
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1800)
    public static void disabledModeSendsOneRecipePerOperation(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 64, 0);
        SmartDoublingMode.set(network.provider.getLogic().getConfigManager(), SmartDoublingMode.OFF);
        var order = new Order(network, 64);
        var sequence = helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(1, 64));
        int[] finished = {0};
        sequence.thenWaitUntil(() -> {
            int arrived = network.machine.count(Items.REDSTONE);
            if (arrived > 0) {
                network.process(arrived);
                finished[0] += arrived;
            }
            check(finished[0] == 64, "关闭模式下已收到 " + finished[0] + " 份");
        });
        sequence.thenWaitUntil(() -> network.expectFinished(64))
                .thenExecute(() -> {
                    check(network.machine.largestInputA == 2 && network.machine.largestInputB == 1,
                            "关闭模式单次真实插入应为 2A 和 1B，实际最大为 "
                                    + network.machine.largestInputA + "A 和 " + network.machine.largestInputB + "B");
                })
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void changingModeDuringActiveOrderKeepsRemainingMaterials(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 64, 0);
        SmartDoublingMode.set(network.provider.getLogic().getConfigManager(), SmartDoublingMode.MACHINE_AWARE);
        var order = new Order(network, 64);
        int[] remaining = {32};
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(32, 2))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> {
                    network.process(32);
                    SmartDoublingMode.set(network.provider.getLogic().getConfigManager(), SmartDoublingMode.OFF);
                })
                .thenWaitUntil(() -> {
                    int arrived = network.machine.count(Items.REDSTONE);
                    if (arrived > 0) {
                        network.process(arrived);
                        remaining[0] -= arrived;
                    }
                    check(remaining[0] == 0, "订单中途切换模式后仍有 " + remaining[0] + " 份未发");
                })
                .thenWaitUntil(() -> network.expectFinished(64))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void legacyBatchWaitsAcrossReloadAndSwitchesToReadyMaterials(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 32, 32);
        var config = network.provider.getLogic().getConfigManager();
        SmartDoublingMode.set(config, SmartDoublingMode.LEGACY);
        var order = new Order(network, 64);
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(64, 1))
                .thenWaitUntil(network::expectUpstreamInputs)
                .thenIdle(15)
                .thenExecute(() -> {
                    network.machine.expect(0, 0);
                    var cpu = (CraftingCPUCluster) network.grid().getCraftingService().getCpus().iterator().next();
                    var saved = new CompoundTag();
                    cpu.writeToNBT(saved);
                    cpu.readFromNBT(saved);
                })
                .thenIdle(15)
                .thenExecute(() -> {
                    network.machine.expect(0, 0);
                    SmartDoublingMode.set(config, SmartDoublingMode.MACHINE_AWARE);
                })
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> {
                    network.process(32);
                    network.finishUpstream();
                })
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.expectFinished(64))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void mixedProvidersCanUseAvailableMaterialsBeforeLegacyBatch(GameTestHelper helper) {
        var network = new TestNetwork(helper, 256, 32, 96);
        SmartDoublingMode.set(network.provider.getLogic().getConfigManager(), SmartDoublingMode.LEGACY);
        network.provider.getLogic().setPriority(100);
        var currentPos = new BlockPos(2, 0, 3);
        var current = network.addMachine(currentPos, new BlockPos(2, 0, 4), 64);
        var currentProvider = (PatternProviderBlockEntity) network.level.getBlockEntity(network.origin.offset(currentPos));
        SmartDoublingMode.set(currentProvider.getLogic().getConfigManager(), SmartDoublingMode.MACHINE_AWARE);
        var order = new Order(network, 128);
        helper.startSequence()
                .thenWaitUntil(() -> check(currentProvider.getMainNode().isActive(), "新版供应器尚未连网"))
                .thenWaitUntil(order::start)
                .thenWaitUntil(network::expectUpstreamInputs)
                .thenWaitUntil(() -> {
                    network.machine.expect(0, 0);
                    current.expect(64, 32);
                })
                .thenExecute(() -> {
                    current.setStackInSlot(0, ItemStack.EMPTY);
                    current.setStackInSlot(1, ItemStack.EMPTY);
                    returnItems(currentProvider, OUTPUT, 32);
                    network.finishUpstream();
                })
                .thenWaitUntil(() -> {
                    int legacySets = network.machine.count(Items.REDSTONE);
                    int currentSets = current.count(Items.REDSTONE);
                    if (legacySets > 0) {
                        network.process(legacySets);
                    }
                    if (currentSets > 0) {
                        current.expect(currentSets * 2, currentSets);
                        current.setStackInSlot(0, ItemStack.EMPTY);
                        current.setStackInSlot(1, ItemStack.EMPTY);
                        returnItems(currentProvider, OUTPUT, currentSets);
                    }
                    network.expectFinished(128);
                })
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void legacyRoundRobinDistributesSixSetsAcrossFourProviders(GameTestHelper helper) {
        check(ModConfig.INSTANCE.providerRoundRobinEnable, "测试环境应启用供应器轮询");
        var network = new TestNetwork(helper, 256, 6, 0);
        var positions = List.of(PROVIDER, UPSTREAM_PROVIDER, new BlockPos(2, 0, 3), new BlockPos(2, 0, 1));
        network.addMachine(positions.get(1), UPSTREAM_CHEST, 256);
        network.addMachine(positions.get(2), new BlockPos(2, 0, 4), 256);
        network.addMachine(positions.get(3), new BlockPos(2, 0, 0), 256);
        var providers = positions.stream()
                .map(pos -> (PatternProviderBlockEntity) network.level.getBlockEntity(network.origin.offset(pos))).toList();
        for (var provider : providers) {
            SmartDoublingMode.set(provider.getLogic().getConfigManager(), SmartDoublingMode.LEGACY);
        }
        var order = new Order(network, 6);
        helper.startSequence()
                .thenWaitUntil(() -> check(providers.stream().allMatch(provider -> provider.getMainNode().isActive()),
                        "四台旧版供应器尚未全部连网"))
                .thenWaitUntil(order::start)
                .thenExecute(() -> {
                    var batchCounts = new HashMap<Long, Long>();
                    order.plan.patternTimes().forEach((pattern, count) -> {
                        var product = pattern.getPrimaryOutput();
                        if (product.what().equals(OUTPUT)) batchCounts.merge(product.amount(), count, Long::sum);
                    });
                    check(batchCounts.equals(Map.of(2L, 2L, 1L, 2L)),
                            "旧版 6 份应分为 2、2、1、1，实际计划为 " + batchCounts);
                })
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void machineShrinksAfterPlanning(GameTestHelper helper) {
        var network = new TestNetwork(helper, 256, 70, 0);
        var order = new Order(network, 70);
        var sequence = helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> {
                    order.checkPlan(70, 1);
                    network.machine.capacity = 64;
                });
        for (int batch : List.of(32, 32, 6)) {
            sequence.thenWaitUntil(() -> network.machine.expect(batch * 2, batch))
                    .thenExecute(() -> network.process(batch));
        }
        sequence.thenWaitUntil(() -> network.expectFinished(70)).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void blockedSecondSlotHoldsBothIngredients(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 32, 0);
        var order = new Order(network, 32);
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> network.machine.setStackInSlot(1, new ItemStack(Items.STONE)))
                .thenIdle(20)
                .thenExecute(() -> {
                    network.machine.expect(0, 0);
                    check(network.machine.count(Items.STONE) == 1, "机器中原有的石头发生变化");
                    network.machine.setStackInSlot(1, ItemStack.EMPTY);
                })
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.expectFinished(32))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void replacingAReceivingMachineResizesOnlyUndeliveredRecipes(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(A, 2), new GenericStack(B, 1));
        var network = new BatchDispatchTestNetwork(helper, Blocks.JIGSAW, inputs, new GenericStack(OUTPUT, 1), 70);
        var level = helper.getLevel();
        var pos = network.target().getBlockPos();
        var initial = new TwoSlotMachine(64);
        MachineBatchTestMod.attachInputs(network.target(), initial, null, null);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            check(network.submitAndDispatchOnce() == 1, "初次应派发 32 份");
            initial.expect(64, 32);
            var cpu = network.cpu().craftingLogic;
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            check(network.dispatchOnce() == 0, "机器拆除后应暂停派发");
            check(cpu.getPendingOutputs(OUTPUT) == 38 && cpu.getWaitingFor(OUTPUT) == 32,
                    "目标缺失时应保留 38 份待发和 32 个待回收产物");
            check(cpu.getInventory().list.get(A) == 76 && cpu.getInventory().list.get(B) == 38,
                    "目标缺失时 CPU 中的两类原料应保持原数");

            level.setBlockAndUpdate(pos, Blocks.JIGSAW.defaultBlockState());
            var replacement = new TwoSlotMachine(32);
            MachineBatchTestMod.attachInputs(level.getBlockEntity(pos), replacement, null, null);
            for (int count : List.of(16, 16, 6)) {
                check(network.dispatchOnce() == 1, "重放后每批应只占一次派发");
                replacement.expect(count * 2, count);
                replacement.setStackInSlot(0, ItemStack.EMPTY);
                replacement.setStackInSlot(1, ItemStack.EMPTY);
            }
            initial.expect(64, 32);
            check(cpu.getPendingOutputs(OUTPUT) == 0 && cpu.getWaitingFor(OUTPUT) == 70,
                    "全部派发后应累计等待 70 个产物");
            check(cpu.getInventory().list.get(A) == 0 && cpu.getInventory().list.get(B) == 0,
                    "派发完成后 CPU 应恰好用完两类原料");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void queuedRecipesStayTogetherAfterTargetBreakAndReload(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(A, 2), new GenericStack(B, 1));
        var network = new BatchDispatchTestNetwork(helper, Blocks.JIGSAW, inputs, new GenericStack(OUTPUT, 1), 64);
        var level = helper.getLevel();
        var pos = network.target().getBlockPos();
        int[] writesToOldMachine = {0};
        var initial = new TwoSlotMachine(128) {
            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (simulate) return super.insertItem(slot, stack, true);
                writesToOldMachine[0]++;
                level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                return stack;
            }
        };
        MachineBatchTestMod.attachInputs(network.target(), initial, null, null);
        var replacement = new TwoSlotMachine(64);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            check(network.submitAndDispatchOnce() == 1, "供应器应接管一次派发中的完整余料");
            check(writesToOldMachine[0] == 1, "第一笔写入移除机器后不得再次写入旧库存");
            var provider = network.providerLogic();
            check(provider.isBusy() && network.dispatchOnce() == 0, "目标缺失期间应保留待发材料");
            var cpu = network.cpu().craftingLogic;
            check(cpu.getPendingOutputs(OUTPUT) == 0 && cpu.getWaitingFor(OUTPUT) == 64,
                    "已接管的批次应只结算一次");

            var state = new CompoundTag();
            provider.writeToNBT(state);
            provider.clearContent();
            provider.readFromNBT(state);
            level.setBlockAndUpdate(pos, Blocks.JIGSAW.defaultBlockState());
            MachineBatchTestMod.attachInputs(level.getBlockEntity(pos), replacement, null, null);
        }).thenWaitUntil(() -> replacement.expect(64, 32)).thenExecute(() -> {
            check(network.providerLogic().isBusy(), "首批补发后还应保留 32 份");
            replacement.setStackInSlot(0, ItemStack.EMPTY);
            replacement.setStackInSlot(1, ItemStack.EMPTY);
        }).thenWaitUntil(() -> replacement.expect(64, 32)).thenExecute(() -> {
            check(!network.providerLogic().isBusy(), "第二批补发后队列应为空");
            var cpu = network.cpu().craftingLogic;
            check(cpu.getWaitingFor(OUTPUT) == 64 && cpu.getInventory().list.get(A) == 0 && cpu.getInventory().list.get(B) == 0,
                    "补发过程不得再次从 CPU 扣料或重复登记产物");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void activeOrderSurvivesCpuSaveAndLoad(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 70, 0);
        var order = new Order(network, 70);
        var sequence = helper.startSequence()
                .thenWaitUntil(order::start)
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> {
                    var cpu = (CraftingCPUCluster) network.grid().getCraftingService().getCpus().iterator().next();
                    var saved = new CompoundTag();
                    cpu.writeToNBT(saved);
                    check(saved.contains("job"), "首批尚在机器中时必须保存活动订单");
                    cpu.readFromNBT(saved.copy());
                    check(cpu.isBusy(), "从 NBT 载入后应保留原订单");
                    network.process(32);
                });
        for (int batch : List.of(32, 6)) {
            sequence.thenWaitUntil(() -> network.machine.expect(batch * 2, batch))
                    .thenExecute(() -> network.process(batch));
        }
        sequence.thenWaitUntil(() -> network.expectFinished(70)).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void legacyScaledTasksRestoreAllSeventySets(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 70, 0);
        var order = new Order(network, 70);
        var sequence = helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> {
                    var cpu = (CraftingCPUCluster) network.grid().getCraftingService().getCpus().iterator().next();
                    var saved = new CompoundTag();
                    cpu.writeToNBT(saved);
                    var job = saved.getCompound("job");
                    var current = job.getList("tasks", Tag.TAG_COMPOUND);
                    check(current.size() == 1 && current.getCompound(0).getLong("#craftingProgress") == 70,
                            "首次发料前应保存 70 份基础配方");
                    var repeated = current.getCompound(0).copy();
                    repeated.putLong("#craftingProgress", 2);
                    repeated.putLong("extendedae_plus:multiplier", 32);
                    var last = current.getCompound(0).copy();
                    last.putLong("#craftingProgress", 1);
                    last.putLong("extendedae_plus:multiplier", 6);
                    var legacy = new ListTag();
                    legacy.add(repeated);
                    legacy.add(last);
                    job.put("tasks", legacy);
                    cpu.readFromNBT(saved);
                    var restored = new CompoundTag();
                    cpu.writeToNBT(restored);
                    var tasks = restored.getCompound("job").getList("tasks", Tag.TAG_COMPOUND);
                    check(tasks.size() == 1 && tasks.getCompound(0).getLong("#craftingProgress") == 70
                                    && !tasks.getCompound(0).contains("extendedae_plus:multiplier"),
                            "旧版批次展开后应只有一个 70 份的基础任务，实际条目为 " + tasks);
                    check(cpu.craftingLogic.getPendingOutputs(OUTPUT) == 70,
                            "旧格式 32×2 加 6×1 载入后待做份数应为 70，实际为 " + cpu.craftingLogic.getPendingOutputs(OUTPUT));
                    network.machine.capacity = 48;
                });
        for (int batch : List.of(24, 24, 22)) {
            sequence.thenWaitUntil(() -> network.machine.expect(batch * 2, batch))
                    .thenExecute(() -> network.process(batch));
        }
        sequence.thenWaitUntil(() -> network.expectFinished(70)).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void advancedProviderBatchesUndirectedAdvancedPattern(GameTestHelper helper) {
        check(ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE), "此项集成测试需要 AdvancedAE");
        var network = new TestNetwork(helper, 256, 128, 0);
        network.provider.getLogic().getPatternInv().clear();
        var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
        var blockId = new ResourceLocation(ModCheckUtils.MODID_AAE, "adv_pattern_provider");
        plot.block(UPSTREAM_PROVIDER, BuiltInRegistries.BLOCK.getOptional(blockId).orElseThrow());
        plot.block(UPSTREAM_CHEST, Blocks.JIGSAW);
        plot.build(network.level, Platform.getFakePlayer(network.level, null), network.origin);
        var machine = network.attachMachine(UPSTREAM_CHEST, 256);
        var provider = (AdvPatternProviderEntity) network.level.getBlockEntity(network.origin.offset(UPSTREAM_PROVIDER));
        var logic = provider.getLogic();
        SmartDoublingMode.set(logic.getConfigManager(), SmartDoublingMode.MACHINE_AWARE);
        var encoded = AdvPatternDetailsEncoder.encodeProcessingPattern(
                new GenericStack[] { new GenericStack(A, 2), new GenericStack(B, 1) },
                new GenericStack[] { new GenericStack(OUTPUT, 1) }, new HashMap<>());
        check(PatternDetailsHelper.decodePattern(encoded, network.level) instanceof AdvProcessingPattern advanced
                && advanced.getDirectionMap().values().stream().allMatch(Objects::isNull),
                "验收样板应为未指定输入方向的高级处理样板");
        check(logic.getPatternInv().addItems(encoded).isEmpty(), "高级供应器未收录样板");
        var order = new Order(network, 128);
        helper.startSequence()
                .thenWaitUntil(() -> check(provider.getMainNode().isActive(), "高级供应器尚未连网"))
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(128, 1))
                .thenWaitUntil(() -> machine.expect(256, 128))
                .thenExecute(() -> {
                    network.machine.expect(0, 0);
                    machine.setStackInSlot(0, ItemStack.EMPTY);
                    machine.setStackInSlot(1, ItemStack.EMPTY);
                    var recovered = logic.getReturnInv().insert(OUTPUT, 128, Actionable.MODULATE, new BaseActionSource());
                    check(recovered == 128, "高级供应器应完整回收 128 个成品");
                })
                .thenWaitUntil(() -> network.expectFinished(128))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void quantumCpuResumesBatchesWithReusableInputAfterLoad(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 7, 0);
        var core = BatchDispatchTestNetwork.machine("advanced_ae", "quantum_core");
        var corePos = new BlockPos(1, 2, 2);
        var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
        plot.block(new BlockPos(1, 1, 2), AEBlocks.CONTROLLER);
        plot.block(corePos, core);
        plot.build(network.level, Platform.getFakePlayer(network.level, null), network.origin);
        var coreEntity = (AdvCraftingBlockEntity) network.level.getBlockEntity(network.origin.offset(corePos));
        var provider = network.provider.getLogic();
        provider.getPatternInv().clear();
        var encoded = PatternDetailsHelper.encodeProcessingPattern(
                new GenericStack[] { new GenericStack(A, 1), new GenericStack(B, 1) },
                new GenericStack[] { new GenericStack(OUTPUT, 1), new GenericStack(A, 1) });
        check(provider.getPatternInv().addItems(encoded).isEmpty(), "供应器未收录重叠处理样板");

        var sequence = helper.startSequence()
                .thenWaitUntil(() -> {
                    check(network.provider.getMainNode().isActive(), "等待重叠样板供应器上线");
                    var crafting = network.grid().getCraftingService();
                    check(!crafting.getCraftingFor(OUTPUT).isEmpty(), "等待重叠样板发布");
                    check(coreEntity.getCluster() != null && coreEntity.getCluster().isActive(), "等待量子 CPU 上线");
                    var stock = network.grid().getStorageService().getCachedInventory();
                    check(stock.get(A) == 14 && stock.get(B) == 7, "等待仓库发布测试材料");
                })
                .thenExecute(() -> {
                    var grid = network.grid();
                    var crafting = (CraftingService) grid.getCraftingService();
                    var pattern = crafting.getCraftingFor(OUTPUT).stream()
                            .filter(PatternScaler::hasInputOutputOverlap).findFirst().orElseThrow();
                    var initial = new KeyCounter();
                    initial.add(A, 3);
                    initial.add(B, 7);
                    var plan = new CraftingPlan(new GenericStack(OUTPUT, 7), 128, false, false,
                            initial, new KeyCounter(), new KeyCounter(), Map.of(pattern, 7L));
                    var cluster = coreEntity.getCluster();
                    var submission = cluster.submitJob(grid, plan, new BaseActionSource(), null);
                    check(submission.successful(), "量子 CPU 未接受重叠处理样板订单 " + submission.errorCode());
                    var cpu = cluster.getActiveCPUs().stream().findFirst().orElseThrow();
                    var logic = cpu.craftingLogic;
                    int dispatched = logic.executeCrafting(1, crafting, grid.getEnergyService(), network.level);
                    check(dispatched == 1, "首批应占用一次量子 CPU 派发，实际次数为 " + dispatched
                            + "，CPU 复用料 " + logic.getInventory().list.get(A) + "，原料 " + logic.getInventory().list.get(B)
                            + "，待派发产物 " + logic.getPendingOutputs(OUTPUT));
                    network.machine.expect(3, 3);

                    var saved = new CompoundTag();
                    cpu.writeToNBT(saved);
                    cpu.readFromNBT(saved.copy());
                    check(cpu.isBusy() && logic.getPendingOutputs(OUTPUT) == 4 && logic.getWaitingFor(OUTPUT) == 3,
                            "量子 CPU 读档后应保留四份待派发配方和三个待回收产物");
                });
        for (int batch : List.of(3, 3, 1)) {
            sequence.thenWaitUntil(() -> network.machine.expect(batch, batch)).thenExecute(() -> {
                network.machine.setStackInSlot(0, ItemStack.EMPTY);
                network.machine.setStackInSlot(1, ItemStack.EMPTY);
                returnItems(network.provider, A, batch);
                returnItems(network.provider, OUTPUT, batch);
            });
        }
        sequence.thenWaitUntil(() -> {
            network.expectFinished(7);
            var stock = network.grid().getStorageService().getInventory().getAvailableStacks();
            check(stock.get(A) == 14 && stock.get(B) == 0, "量子 CPU 完成后应返还所有复用材料并恰好消耗七份原料");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void ordinaryCpuBatchesReusableInputAcrossCycle(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 7, 0);
        network.machine.capacity = 3;
        network.provider.getLogic().getPatternInv().clear();
        var encoded = PatternDetailsHelper.encodeProcessingPattern(
                new GenericStack[] { new GenericStack(A, 1), new GenericStack(B, 1) },
                new GenericStack[] { new GenericStack(OUTPUT, 1), new GenericStack(A, 1) });
        check(network.provider.getLogic().getPatternInv().addItems(encoded).isEmpty(), "供应器未收录普通 CPU 循环样板");

        var sequence = helper.startSequence()
                .thenWaitUntil(() -> {
                    check(network.provider.getMainNode().isActive(), "等待普通 CPU 循环样板供应器上线");
                    var crafting = network.grid().getCraftingService();
                    check(!crafting.getCraftingFor(OUTPUT).isEmpty(), "等待普通 CPU 循环样板发布");
                    check(crafting.getCraftingFor(OUTPUT).stream().anyMatch(PatternScaler::hasInputOutputOverlap),
                            "普通 CPU 循环样板未识别为输入输出重叠样板");
                    check(network.grid().getStorageService().getCachedInventory().get(A) == 14
                                    && network.grid().getStorageService().getCachedInventory().get(B) == 7,
                            "等待仓库发布普通 CPU 循环测试材料");
                })
                .thenExecute(() -> {
                    var grid = network.grid();
                    var crafting = (CraftingService) grid.getCraftingService();
                    var pattern = crafting.getCraftingFor(OUTPUT).stream()
                            .filter(PatternScaler::hasInputOutputOverlap).findFirst().orElseThrow();
                    var initial = new KeyCounter();
                    initial.add(A, 3);
                    initial.add(B, 7);
                    var plan = new CraftingPlan(new GenericStack(OUTPUT, 7), 128, false, false,
                            initial, new KeyCounter(), new KeyCounter(), Map.of(pattern, 7L));
                    var cpu = (CraftingCPUCluster) crafting.getCpus().stream().findFirst().orElseThrow();
                    var submission = cpu.submitJob(grid, plan, new BaseActionSource(), null);
                    check(submission.successful(), "普通 AE2 CPU 未接受循环处理样板订单 " + submission.errorCode());
                    var logic = cpu.craftingLogic;
                    check(logic.executeCrafting(1, crafting, grid.getEnergyService(), network.level) == 1,
                            "普通 CPU 首批应占用一次派发机会");
                    network.machine.expect(3, 3);
                    check(logic.getPendingOutputs(OUTPUT) == 4 && logic.getWaitingFor(OUTPUT) == 3,
                            "普通 CPU 首批后应保留四份待派发和三份待回收产物");
                });
        for (int batch : List.of(3, 3, 1)) {
            sequence.thenWaitUntil(() -> network.machine.expect(batch, batch)).thenExecute(() -> {
                network.machine.setStackInSlot(0, ItemStack.EMPTY);
                network.machine.setStackInSlot(1, ItemStack.EMPTY);
                returnItems(network.provider, A, batch);
                returnItems(network.provider, OUTPUT, batch);
            });
        }
        sequence.thenWaitUntil(() -> {
            network.expectFinished(7);
            var stock = network.grid().getStorageService().getInventory().getAvailableStacks();
            check(stock.get(A) == 14 && stock.get(B) == 0,
                    "普通 CPU 循环订单完成后应返还全部复用材料并恰好消耗七份原料");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void partiallyPoweredNetworkDispatchesAffordableSets(GameTestHelper helper) {
        var network = new TestNetwork(helper, 256, 128, 0);
        var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
        plot.blockEntity("1 0 1", AEBlocks.ENERGY_CELL, cell -> cell.injectAEPower(8000, Actionable.MODULATE));
        plot.build(network.level, Platform.getFakePlayer(network.level, null), network.origin);
        var order = new Order(network, 128);
        int[] firstBatch = {0};
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> {
                    order.checkPlan(128, 1);
                    var energy = network.grid().getEnergyService();
                    double before = energy.extractAEPower(1_000_000, Actionable.SIMULATE, PowerMultiplier.ONE);
                    check(before > 500, "限电前应备有足够整批派发的能量");
                    energy.extractAEPower(before - 96, Actionable.MODULATE, PowerMultiplier.ONE);
                    double remaining = energy.extractAEPower(1_000_000, Actionable.SIMULATE, PowerMultiplier.ONE);
                    check(Math.abs(remaining - 96) < 0.01, "限电后预计 96 AE，实际剩余 " + remaining);
                })
                .thenWaitUntil(() -> {
                    int sets = network.machine.count(Items.REDSTONE);
                    check(sets > 0 && sets < 128, "限电时应先派发可支付的完整配方，实收 " + sets + " 份");
                    network.machine.expect(sets * 2, sets);
                    firstBatch[0] = sets;
                })
                .thenExecute(() -> {
                    network.process(firstBatch[0]);
                    network.grid().getEnergyService().injectPower(4000, Actionable.MODULATE);
                })
                .thenWaitUntil(() -> network.machine.expect((128 - firstBatch[0]) * 2, 128 - firstBatch[0]))
                .thenExecute(() -> {
                    LOGGER.info("智能翻倍供电测试：128 份订单限电时先发 {} 份，补电后发出余下 {} 份",
                            firstBatch[0], 128 - firstBatch[0]);
                    network.process(128 - firstBatch[0]);
                })
                .thenWaitUntil(() -> network.expectFinished(128))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void identicalPatternsUseAvailableProvider(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 192, 0);
        var large = network.addMachine(UPSTREAM_PROVIDER, UPSTREAM_CHEST, 256);
        var secondProvider = (PatternProviderBlockEntity) network.level.getBlockEntity(network.origin.offset(UPSTREAM_PROVIDER));
        large.setStackInSlot(0, new ItemStack(Items.STONE));
        var first = new Order(network, 64);
        var second = new Order(network, 128);
        helper.startSequence()
                .thenWaitUntil(() -> check(secondProvider.getMainNode().isActive(), "第二台供应器尚未连网"))
                .thenWaitUntil(first::start)
                .thenExecute(() -> first.checkPlan(32, 2))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.machine.expect(64, 32))
                .thenExecute(() -> network.process(32))
                .thenWaitUntil(() -> network.expectFinished(64))
                .thenExecute(() -> {
                    large.expect(0, 0);
                    network.machine.setStackInSlot(0, new ItemStack(Items.STONE));
                    large.setStackInSlot(0, ItemStack.EMPTY);
                })
                .thenWaitUntil(second::start)
                .thenExecute(() -> second.checkPlan(128, 1))
                .thenWaitUntil(() -> large.expect(256, 128))
                .thenExecute(() -> {
                    network.machine.expect(0, 0);
                    large.setStackInSlot(0, ItemStack.EMPTY);
                    large.setStackInSlot(1, ItemStack.EMPTY);
                    returnItems(secondProvider, OUTPUT, 128);
                })
                .thenWaitUntil(() -> network.expectFinished(192))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void virtualCardFinishesOnlyTheDispatchingCpu(GameTestHelper helper) {
        var network = new TestNetwork(helper, 64, 65, 0);
        var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
        plot.block("1 0 3", AEBlocks.CRAFTING_STORAGE_64K);
        plot.build(network.level, Platform.getFakePlayer(network.level, null), network.origin);
        var upgrades = ((CompatUpgradeProvider) network.provider.getLogic()).eap$getEffectiveUpgrades();
        check(upgrades.addItems(new ItemStack(ModItems.VIRTUAL_CRAFTING_CARD.get())).isEmpty(), "供应器未能安装虚拟合成卡");
        check(((PatternProviderLogicVirtualCompatBridge) network.provider.getLogic()).eap$compatIsVirtualCraftingEnabled(),
                "供应器未识别已安装的虚拟合成卡");
        var parked = new Order(network, 1);
        var active = new Order(network, 64);
        helper.startSequence()
                .thenWaitUntil(() -> check(network.provider.getMainNode().isActive()
                        && network.grid().getCraftingService().getCpus().size() == 2, "两台独立 CPU 尚未连网"))
                .thenExecute(() -> {
                    var cpus = network.grid().getCraftingService().getCpus().iterator();
                    parked.target = (CraftingCPUCluster) cpus.next();
                    active.target = (CraftingCPUCluster) cpus.next();
                })
                .thenWaitUntil(parked::prepare)
                .thenWaitUntil(active::prepare)
                .thenExecute(() -> {
                    parked.submit();
                    active.submit();
                    active.checkPlan(32, 2);
                    var grid = network.grid();
                    var service = (CraftingService) grid.getCraftingService();
                    check(active.target.craftingLogic.executeCrafting(1, service, grid.getEnergyService(), network.level) == 1,
                            "第一批应使用一次派发机会");
                    network.machine.expect(64, 32);
                    check(active.target.isBusy(), "发出首批时仍有 32 份，CPU 应继续执行");
                    check(parked.target.craftingLogic.getPendingOutputs(OUTPUT) == 1,
                            "另一台 CPU 上同样板的未派发订单应保留");
                    network.machine.setStackInSlot(0, ItemStack.EMPTY);
                    network.machine.setStackInSlot(1, ItemStack.EMPTY);
                    check(active.target.craftingLogic.executeCrafting(1, service, grid.getEnergyService(), network.level) == 1,
                            "末批应使用一次派发机会");
                    network.machine.expect(64, 32);
                })
                .thenWaitUntil(() -> check(!active.target.isBusy(), "末批发出后虚拟卡应在无回货时完成订单"))
                .thenExecute(() -> {
                    check(parked.target.isBusy() && parked.target.craftingLogic.getPendingOutputs(OUTPUT) == 1,
                            "另一台 CPU 应保留同样板的未派发订单");
                    check(network.grid().getStorageService().getInventory().getAvailableStacks().get(OUTPUT) == 0,
                            "无回货时 ME 仓库的成品数量应为零");
                    network.machine.setStackInSlot(0, ItemStack.EMPTY);
                    network.machine.setStackInSlot(1, ItemStack.EMPTY);
                })
                .thenWaitUntil(() -> network.machine.expect(2, 1))
                .thenWaitUntil(() -> network.expectFinished(0))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void roundRobinSplits120EvenlyAcrossThreeProviders(GameTestHelper helper) {
        check(ModConfig.INSTANCE.providerRoundRobinEnable, "测试环境应启用供应器轮询");
        var network = new TestNetwork(helper, 256, 120, 0);
        var second = network.addMachine(UPSTREAM_PROVIDER, UPSTREAM_CHEST, 256);
        var secondProvider = (PatternProviderBlockEntity) network.level.getBlockEntity(network.origin.offset(UPSTREAM_PROVIDER));
        var thirdPos = new BlockPos(2, 0, 3);
        var third = network.addMachine(thirdPos, new BlockPos(2, 0, 4), 256);
        var thirdProvider = (PatternProviderBlockEntity) network.level.getBlockEntity(network.origin.offset(thirdPos));
        var order = new Order(network, 120);
        helper.startSequence()
                .thenWaitUntil(() -> check(secondProvider.getMainNode().isActive() && thirdProvider.getMainNode().isActive(),
                        "三台供应器尚未全部连网"))
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(40, 3))
                .thenWaitUntil(() -> {
                    int firstCount = network.machine.count(Items.REDSTONE);
                    int secondCount = second.count(Items.REDSTONE);
                    int thirdCount = third.count(Items.REDSTONE);
                    check(firstCount == 40 && secondCount == 40 && thirdCount == 40,
                            "三台都能独立承担整单的机器应各收 40 份，实际为 " + firstCount + "、" + secondCount + "、" + thirdCount);
                    network.machine.expect(80, 40);
                    second.expect(80, 40);
                    third.expect(80, 40);
                })
                .thenExecute(() -> {
                    LOGGER.info("智能翻倍轮询：三台机器均可容纳整单，120 份订单实际分别收到 40、40、40 份");
                    network.process(40);
                    second.setStackInSlot(0, ItemStack.EMPTY);
                    second.setStackInSlot(1, ItemStack.EMPTY);
                    third.setStackInSlot(0, ItemStack.EMPTY);
                    third.setStackInSlot(1, ItemStack.EMPTY);
                    returnItems(secondProvider, OUTPUT, 40);
                    returnItems(thirdProvider, OUTPUT, 40);
                })
                .thenWaitUntil(() -> network.expectFinished(120))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void roundRobinReusesFullMachineProbesDuringCpuAttempt(GameTestHelper helper) {
        check(ModConfig.INSTANCE.providerRoundRobinEnable, "测试环境应启用供应器轮询");
        var network = new TestNetwork(helper, 64, 32, 0);
        var second = network.addMachine(UPSTREAM_PROVIDER, UPSTREAM_CHEST, 64);
        var secondProvider = (PatternProviderBlockEntity) network.level.getBlockEntity(network.origin.offset(UPSTREAM_PROVIDER));
        var thirdPos = new BlockPos(2, 0, 3);
        var third = network.addMachine(thirdPos, thirdPos.south(), 64);
        var thirdProvider = (PatternProviderBlockEntity) network.level.getBlockEntity(network.origin.offset(thirdPos));
        var machines = List.of(network.machine, second, third);
        var order = new Order(network, 32);
        helper.startSequence()
                .thenWaitUntil(() -> check(secondProvider.getMainNode().isActive() && thirdProvider.getMainNode().isActive(),
                        "三台供应器尚未全部连网"))
                .thenWaitUntil(order::start)
                .thenExecute(() -> {
                    for (var machine : machines) {
                        machine.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 64));
                        machine.setStackInSlot(1, new ItemStack(Items.REDSTONE, 64));
                        machine.slotReads = 0;
                    }
                    var grid = network.grid();
                    var service = (CraftingService) grid.getCraftingService();
                    var cpu = (CraftingCPUCluster) service.getCpus().iterator().next();
                    var logic = cpu.craftingLogic;
                    check(logic.executeCrafting(1, service, grid.getEnergyService(), network.level) == 0,
                            "三台机器都满仓时应保留所有原料");
                    int reads = machines.stream().mapToInt(machine -> machine.slotReads).sum();
                    LOGGER.info("智能翻倍轮询采样 三台双槽机器均满仓，一次 CPU 派发尝试读槽 {} 次", reads);
                    check(reads <= 12 && logic.getPendingOutputs(OUTPUT) == 32,
                            "满仓重试的读槽次数超出预期或改变了待发份数");
                    for (var machine : machines) {
                        machine.expect(64, 64);
                    }

                    network.machine.setStackInSlot(0, ItemStack.EMPTY);
                    network.machine.setStackInSlot(1, ItemStack.EMPTY);
                    check(logic.executeCrafting(1, service, grid.getEnergyService(), network.level) == 1,
                            "清空第一台机器后下一次 CPU 尝试应立即派发");
                    check(logic.getPendingOutputs(OUTPUT) == 0, "释放槽位后应发出全部 32 份");
                    network.process(32);
                })
                .thenWaitUntil(() -> network.expectFinished(32))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void roundRobinFullProviderChecksScaleWithProviderCount(GameTestHelper helper) {
        check(ModConfig.INSTANCE.providerRoundRobinEnable, "测试环境应启用供应器轮询");
        var network = new TestNetwork(helper, 64, 32, 0);
        var order = new Order(network, 32);
        helper.startSequence().thenWaitUntil(order::start).thenExecute(() -> {
            network.machine.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 64));
            network.machine.setStackInSlot(1, new ItemStack(Items.REDSTONE, 64));
            var grid = network.grid();
            var service = (CraftingService) grid.getCraftingService();
            var logic = ((CraftingCPUCluster) service.getCpus().iterator().next()).craftingLogic;
            var pattern = network.provider.getLogic().getAvailablePatterns().get(0);
            for (int count : List.of(1, 8, 32, 64)) {
                var peers = new ArrayList<CountingBatchProvider>(count - 1);
                var peerNodes = new ArrayList<IManagedGridNode>(count - 1);
                for (int i = 1; i < count; i++) {
                    var provider = new CountingBatchProvider(pattern, 0);
                    peerNodes.add(network.connectProvider(provider));
                    peers.add(provider);
                }
                try {
                    network.machine.slotReads = 0;
                    check(logic.executeCrafting(1, service, grid.getEnergyService(), network.level) == 0,
                            "满仓时 CPU 应保留待发批次");
                    int busyChecks = peers.stream().mapToInt(provider -> provider.busyChecks).sum();
                    LOGGER.info("智能翻倍满仓轮询采样 供应器 {} 台，同伴忙碌查询 {} 次，真实机器读槽 {} 次",
                            count, busyChecks, network.machine.slotReads);
                    check(busyChecks <= 2 * peers.size() && network.machine.slotReads <= (count == 1 ? 2 : 4),
                            "同一次取料只应完整扫描一次满仓名单");
                    check(logic.getPendingOutputs(OUTPUT) == 32 && logic.getWaitingFor(OUTPUT) == 0
                                    && logic.getInventory().list.get(A) == 64 && logic.getInventory().list.get(B) == 32,
                            "满仓遍历后待发份数、待回库数量和 CPU 原料应保持原数");
                } finally {
                    peerNodes.forEach(IManagedGridNode::destroy);
                }
            }
            network.machine.setStackInSlot(0, ItemStack.EMPTY);
            network.machine.setStackInSlot(1, ItemStack.EMPTY);
            check(logic.executeCrafting(1, service, grid.getEnergyService(), network.level) == 1,
                    "清空目标后下一次 CPU 尝试应立即发配");
            network.process(32);
        }).thenWaitUntil(() -> network.expectFinished(32)).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void roundRobinRefreshesCandidatesAfterARejectedPush(GameTestHelper helper) {
        check(ModConfig.INSTANCE.providerRoundRobinEnable, "测试环境应启用供应器轮询");
        var network = new TestNetwork(helper, 64, 32, 0);
        var order = new Order(network, 32);
        helper.startSequence().thenWaitUntil(order::start).thenExecute(() -> {
            network.machine.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 64));
            network.machine.setStackInSlot(1, new ItemStack(Items.REDSTONE, 64));
            var grid = network.grid();
            var service = (CraftingService) grid.getCraftingService();
            var logic = ((CraftingCPUCluster) service.getCpus().iterator().next()).craftingLogic;
            var pattern = network.provider.getLogic().getAvailablePatterns().get(0);
            var newlyReady = new CountingBatchProvider(pattern, 0);
            var rejecting = new CountingBatchProvider(pattern, 32) {
                @Override
                public boolean pushPattern(IPatternDetails details, KeyCounter[] held) {
                    newlyReady.capacity = 32;
                    return false;
                }
            };
            var minimumBatch = new CountingBatchProvider(pattern, 32) {
                @Override
                public long eap$currentBatchCapacity(IPatternDetails base, long requested) {
                    return requested < 2 ? 0 : super.eap$currentBatchCapacity(base, requested);
                }

                @Override
                public boolean pushPattern(IPatternDetails details, KeyCounter[] held) {
                    check(details.getPrimaryOutput().amount() == 11,
                            "实际推送拒绝后，应按三台候选供应器重新计算均分份数");
                    return true;
                }
            };
            var full = new CountingBatchProvider(pattern, 0);
            var peers = List.of(rejecting, full, minimumBatch, newlyReady);
            var peerNodes = peers.stream().map(network::connectProvider).toList();
            try {
                check(logic.executeCrafting(1, service, grid.getEnergyService(), network.level) == 1,
                        "单份报价为零的目标仍应尝试较大批量");
                check(logic.getPendingOutputs(OUTPUT) == 21 && logic.getWaitingFor(OUTPUT) == 11
                                && logic.getInventory().list.get(A) == 42 && logic.getInventory().list.get(B) == 21,
                        "拒绝的批次应归还额外原料，成功的批次应只结算一次");
            } finally {
                peerNodes.forEach(IManagedGridNode::destroy);
            }
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void unrelatedAssemblerLeavesLargeProcessingBatchAvailable(GameTestHelper helper) {
        var network = new TestNetwork(helper, 256, 128, 0);
        var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
        plot.block(PROVIDER.above(), AEBlocks.MOLECULAR_ASSEMBLER);
        plot.build(network.level, Platform.getFakePlayer(network.level, null), network.origin);
        var order = new Order(network, 128);
        helper.startSequence()
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(128, 1))
                .thenWaitUntil(() -> network.machine.expect(256, 128))
                .thenExecute(() -> network.process(128))
                .thenWaitUntil(() -> network.expectFinished(128))
                .thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void filteredAndNominalSlotsUseActualAcceptance(GameTestHelper helper) {
        Map<AEItemKey, Long> perCraft = Map.of(A, 2L, B, 1L);
        Map<AEItemKey, Long> totals = Map.of(A, 64L, B, 32L);
        var filtered = new TwoSlotMachine(64) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return slot == 0 || A.matches(stack);
            }
        };
        check(ItemBatchLayout.maxCopies(filtered, perCraft, 128) == 32, "带专用槽的机器应容纳 32 份");
        var layout = ItemBatchLayout.plan(filtered, totals);
        check(layout != null, "应为 A 分配专用槽、为 B 保留共享槽");
        layout.commit(filtered, (key, amount) -> check(false, "已验证的完整机位出现余量"));
        check(B.matches(filtered.getStackInSlot(0)) && A.matches(filtered.getStackInSlot(1)), "专用槽分配不正确");
        filtered.expect(64, 32);
        var nominal = new ItemStackHandler(2) {
            @Override
            public int getSlotLimit(int slot) {
                return 256;
            }
        };
        check(ItemBatchLayout.maxCopies(nominal, perCraft, 512) == 32,
                "槽位标称 256、单次实际可插入 64 时应分配 32 份");
        var changing = new TwoSlotMachine(64) {
            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (simulate) {
                    return super.insertItem(slot, stack, true);
                }
                int accepted = stack.getCount() / 2;
                super.insertItem(slot, stack.copyWithCount(accepted), false);
                return stack.copyWithCount(stack.getCount() - accepted);
            }
        };
        var changingPlan = ItemBatchLayout.plan(changing, totals);
        check(changingPlan != null, "变化前的输入应可容纳一整批");
        var remaining = new HashMap<AEKey, Long>();
        changingPlan.commit(changing, (key, amount) -> remaining.merge(key, amount, Long::sum));
        changing.expect(32, 16);
        check(remaining.equals(Map.of(A, 32L, B, 16L)), "实际提交后应精确保留未插入的两种材料");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void machineProbesStayBoundedAsOrderGrows(GameTestHelper helper) {
        var machine = new TwoSlotMachine(64);
        Map<AEItemKey, Long> materials = Map.of(A, 2L, B, 1L);
        check(ItemBatchLayout.maxCopies(machine, materials, 1_000) == 32, "千份订单的机器容量计算错误");
        int smallerOrder = machine.simulatedInserts;
        machine.simulatedInserts = 0;
        check(ItemBatchLayout.maxCopies(machine, materials, 1_000_000) == 32, "百万份订单的机器容量计算错误");
        int largerOrder = machine.simulatedInserts;
        check(smallerOrder == largerOrder && largerOrder <= 8,
                "千份和百万份订单的插入模拟次数分别为 " + smallerOrder + " 和 " + largerOrder);
        machine.expect(0, 0);
        LOGGER.info("智能翻倍容量探测：每槽 64、共 2 槽，1,000 份订单模拟 {} 次，1,000,000 份订单模拟 {} 次",
                smallerOrder, largerOrder);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void singleMaterialProbesOnlyRequiredSlots(GameTestHelper helper) {
        class CountingInventory extends ItemStackHandler {
            private int reads;
            private int simulations;

            CountingInventory() {
                super(54);
            }

            @Override
            public ItemStack getStackInSlot(int slot) {
                reads++;
                return super.getStackInSlot(slot);
            }

            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (simulate) simulations++;
                return super.insertItem(slot, stack, simulate);
            }
        }

        var inventory = new CountingInventory();
        Map<AEItemKey, Long> perCraft = Map.of(A, 1L);
        check(ItemBatchLayout.maxCopies(inventory, perCraft, 1) == 1, "空库存应能接收一份配方");
        LOGGER.info("智能翻倍单材料采样 54 格空库存试探一份，读槽 {} 次，模拟插入 {} 次",
                inventory.reads, inventory.simulations);
        check(inventory.reads == 1 && inventory.simulations == 1, "首槽足够接收一份时应结束探测");

        inventory.setStackInSlot(0, new ItemStack(Items.REDSTONE, 64));
        var plan = ItemBatchLayout.plan(inventory, Map.of(A, 65L));
        check(plan != null, "65 个铁锭应能放入两个空槽");
        plan.commit(inventory, (key, amount) -> check(false, "两槽计划应放入全部铁锭"));
        check(B.matches(inventory.getStackInSlot(0))
                        && inventory.getStackInSlot(1).getCount() == 64 && inventory.getStackInSlot(2).getCount() == 1,
                "单材料计划应跳过已占用槽，按槽位顺序写入");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void largeBatchSlotProbesDuringCpuDispatch(GameTestHelper helper) {
        var inputs = List.of(new GenericStack(A, 1024), new GenericStack(B, 128),
                new GenericStack(RAW_A, 2), new GenericStack(RAW_B, 4));
        var network = new BatchDispatchTestNetwork(helper, Blocks.JIGSAW, inputs,
                new GenericStack(OUTPUT, 1), 1024, 3, 5);
        var machine = new WideMachine();
        MachineBatchTestMod.attachInputs(network.target(), machine, null, null);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            network.submit();
            machine.clearCounters();
            check(network.dispatchOnce() == 1, "首批应只消耗一次 CPU 派发机会");
            LOGGER.info("智能翻倍派发采样 首批 96 份，读槽 {} 次，模拟插入 {} 次，实际插入 {} 次",
                    machine.slotReads, machine.simulations, machine.writes);
            check(machine.slotReads <= 11 && machine.simulations <= 45,
                    "首批应复用当前目标的槽位布局并逐槽核对最终写入量");
            check(machine.writes == 9 && network.cpu().craftingLogic.getPendingOutputs(OUTPUT) == 928,
                    "首批应按九个输入槽发出 96 份原料");
            machine.clearCounters();
            check(network.dispatchOnce() == 0, "满仓时应保留尾批");
            LOGGER.info("智能翻倍派发采样 满仓重试，读槽 {} 次，模拟插入 {} 次，实际插入 {} 次",
                    machine.slotReads, machine.simulations, machine.writes);
            check(machine.slotReads <= 11 && machine.simulations <= 3, "满仓应只读取每个槽一次");
            check(machine.writes == 0 && network.cpu().craftingLogic.getPendingOutputs(OUTPUT) == 928,
                    "满仓重试应保留全部待发份数");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1400)
    public static void inscriberRespectsItsFourItemSetting(GameTestHelper helper) {
        var crystal = AEItemKey.of(AEItems.CERTUS_QUARTZ_CRYSTAL);
        var dust = AEItemKey.of(AEItems.CERTUS_QUARTZ_DUST);
        var network = new TestNetwork(helper, 64, 1, 0);
        var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
        plot.blockEntity(MACHINE, AEBlocks.INSCRIBER, machine -> {
            machine.getConfigManager().putSetting(Settings.INSCRIBER_BUFFER_SIZE, YesNo.NO);
            machine.getConfigManager().putSetting(Settings.AUTO_EXPORT, YesNo.YES);
            machine.getUpgrades().addItems(AEItems.SPEED_CARD.stack(4));
        });
        plot.build(network.level, Platform.getFakePlayer(network.level, null), network.origin);
        network.provider.getLogic().getPatternInv().clear();
        pattern(network.provider, List.of(new GenericStack(crystal, 1)), dust, 1);
        var order = new Order(network, dust, 8);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    check(network.provider.getMainNode().isActive(), "压印器供应器尚未连网");
                    check(network.grid().getStorageService().getCachedInventory().get(A) > 0, "ME 驱动器尚未连网");
                })
                .thenExecute(() -> {
                    var storage = network.grid().getStorageService().getInventory();
                    long inserted = storage.insert(crystal, 8, Actionable.MODULATE, new BaseActionSource());
                    check(inserted == 8, "ME 库存未收到 8 个赛特斯石英水晶");
                })
                .thenWaitUntil(() -> check(network.grid().getStorageService().getCachedInventory().get(crystal) == 8,
                        "ME 网络尚未发布 8 个赛特斯石英水晶"))
                .thenWaitUntil(order::start)
                .thenExecute(() -> order.checkPlan(4, 2))
                .thenWaitUntil(() -> network.expectFinished(dust, 8))
                .thenSucceed();
    }

    private static class Order {
        private final TestNetwork network;
        private final AEItemKey output;
        private final int amount;
        private CraftingCPUCluster target;
        private Future<ICraftingPlan> future;
        private ICraftingPlan plan;

        Order(TestNetwork network, int amount) {
            this(network, OUTPUT, amount);
        }

        Order(TestNetwork network, AEItemKey output, int amount) {
            this.network = network;
            this.output = output;
            this.amount = amount;
        }

        void start() {
            prepare();
            submit();
        }

        void prepare() {
            var node = network.provider.getMainNode();
            check(node.isActive(), "供应器尚未连接到已供电的 ME 网络");
            var grid = network.grid();
            var crafting = grid.getCraftingService();
            check(!crafting.getCpus().isEmpty(), "合成 CPU 尚未形成");
            check(!crafting.getCraftingFor(output).isEmpty(), "主样板尚未发布");
            if (network.upstream != null) {
                check(!crafting.getCraftingFor(A).isEmpty() && !crafting.getCraftingFor(B).isEmpty(),
                        "上游样板尚未发布");
            }
            if (future == null) {
                var available = grid.getStorageService().getCachedInventory();
                check(available.get(A) > 0 && available.get(B) > 0, "ME 仓库尚未发布两种初始材料");
                var source = new MachineSource(grid::getPivot);
                future = crafting.beginCraftingCalculation(network.level, () -> source, output, amount,
                        CalculationStrategy.REPORT_MISSING_ITEMS);
            }
            check(future.isDone(), "正在计算订单");
            try {
                plan = future.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            } catch (ExecutionException e) {
                throw new IllegalStateException("订单计算失败", e.getCause());
            }
            check(!plan.simulation(), "订单缺少材料 " + plan.missingItems().keySet());
        }

        void submit() {
            var crafting = network.grid().getCraftingService();
            var submission = crafting.submitJob(plan, null, target, true, new BaseActionSource());
            check(submission.successful(), "CPU 拒绝订单 " + submission.errorCode());
        }

        void checkPlan(int perBatch, int batches) {
            long expectedBatches = 0;
            for (var entry : plan.patternTimes().entrySet()) {
                var plannedOutput = entry.getKey().getPrimaryOutput();
                if (plannedOutput.what().equals(output)) {
                    check(plannedOutput.amount() == perBatch,
                            "合成计划中主样板每批应为 " + perBatch + " 份，实际为 " + plannedOutput.amount());
                    expectedBatches += entry.getValue();
                }
            }
            check(expectedBatches == batches, "合成计划中主样板应有 " + batches + " 批，实际为 " + expectedBatches);
        }
    }

    private static class TestNetwork {
        private final ServerLevel level;
        private final BlockPos origin;
        private final TwoSlotMachine machine;
        private final PatternProviderBlockEntity provider;
        private final PatternProviderBlockEntity upstream;
        private final int upstreamSets;

        TestNetwork(GameTestHelper helper, int capacity, int initiallyAvailableSets, int upstreamSets) {
            this.upstreamSets = upstreamSets;
            level = helper.getLevel();
            origin = helper.absolutePos(new BlockPos(1, 1, 1));
            machine = new TwoSlotMachine(capacity);
            var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
            plot.block("0 0 2", AEBlocks.CRAFTING_STORAGE_64K);
            plot.cable("[1,2] 0 2");
            plot.creativeEnergyCell("1 0 1");
            var cell = plot.drive(new BlockPos(1, -1, 2)).addItemCell64k();
            cell.add(A, initiallyAvailableSets * 2L);
            cell.add(B, initiallyAvailableSets);
            plot.blockEntity(PROVIDER, AEBlocks.PATTERN_PROVIDER, blockEntity -> {
                SmartDoublingMode.set(blockEntity.getLogic().getConfigManager(), SmartDoublingMode.MACHINE_AWARE);
                pattern(blockEntity, List.of(new GenericStack(A, 2), new GenericStack(B, 1)), OUTPUT, 1);
            });
            plot.block(MACHINE, Blocks.JIGSAW);
            if (upstreamSets > 0) {
                cell.add(RAW_A, 1);
                cell.add(RAW_B, 1);
                plot.blockEntity(UPSTREAM_PROVIDER, AEBlocks.PATTERN_PROVIDER, blockEntity -> {
                    pattern(blockEntity, List.of(new GenericStack(RAW_A, 1)), A, upstreamSets * 2);
                    pattern(blockEntity, List.of(new GenericStack(RAW_B, 1)), B, upstreamSets);
                });
                plot.chest(UPSTREAM_CHEST);
            }
            plot.build(level, Platform.getFakePlayer(level, null), origin);
            var machinePos = origin.offset(MACHINE);
            MachineBatchTestMod.attachInputs(level.getBlockEntity(machinePos), machine, null, null);
            provider = (PatternProviderBlockEntity) level.getBlockEntity(origin.offset(PROVIDER));
            upstream = (PatternProviderBlockEntity) level.getBlockEntity(origin.offset(UPSTREAM_PROVIDER));
        }

        IGrid grid() {
            return provider.getLogic().getGrid();
        }

        IManagedGridNode connectProvider(CountingBatchProvider peer) {
            var node = GridHelper.createManagedNode(peer, (owner, changed) -> {})
                    .setInWorldNode(false)
                    .addService(ICraftingProvider.class, peer);
            node.create(level, null);
            GridHelper.createConnection(provider.getMainNode().getNode(), node.getNode());
            return node;
        }

        TwoSlotMachine addMachine(BlockPos providerPos, BlockPos machinePos, int capacity) {
            var plot = new Plot(new ResourceLocation(MachineBatchTestMod.MOD_ID, TEMPLATE));
            plot.blockEntity(providerPos, AEBlocks.PATTERN_PROVIDER, blockEntity -> {
                SmartDoublingMode.set(blockEntity.getLogic().getConfigManager(), SmartDoublingMode.MACHINE_AWARE);
                pattern(blockEntity, List.of(new GenericStack(A, 2), new GenericStack(B, 1)), OUTPUT, 1);
            });
            plot.block(machinePos, Blocks.JIGSAW);
            plot.build(level, Platform.getFakePlayer(level, null), origin);
            return attachMachine(machinePos, capacity);
        }

        TwoSlotMachine attachMachine(BlockPos machinePos, int capacity) {
            var position = origin.offset(machinePos);
            var second = new TwoSlotMachine(capacity);
            MachineBatchTestMod.attachInputs(level.getBlockEntity(position), second, null, null);
            return second;
        }

        void expectUpstreamInputs() {
            var chest = (ChestBlockEntity) level.getBlockEntity(origin.offset(UPSTREAM_CHEST));
            check(chest.countItem(Items.FLINT) == 1 && chest.countItem(Items.CLAY_BALL) == 1,
                    "上游机器尚未收到两种原材料");
        }

        void finishUpstream() {
            var chest = (ChestBlockEntity) level.getBlockEntity(origin.offset(UPSTREAM_CHEST));
            chest.clearContent();
            returnItems(upstream, A, upstreamSets * 2);
            returnItems(upstream, B, upstreamSets);
        }

        void process(int sets) {
            machine.expect(sets * 2, sets);
            machine.setStackInSlot(0, ItemStack.EMPTY);
            machine.setStackInSlot(1, ItemStack.EMPTY);
            returnItems(provider, OUTPUT, sets);
        }

        void expectFinished(int total) {
            expectFinished(OUTPUT, total);
        }

        void expectFinished(AEItemKey item, int total) {
            var grid = grid();
            check(grid.getCraftingService().getCpus().stream().noneMatch(cpu -> cpu.isBusy()), "CPU 仍在执行订单");
            long available = grid.getStorageService().getInventory().getAvailableStacks().get(item);
            check(available == total, "ME 仓库应有 " + total + " 个成品，实际为 " + available);
        }
    }

    private static class CountingBatchProvider implements ICraftingProvider, IMachineBatchProvider {
        private final IPatternDetails pattern;
        private long capacity;
        private int busyChecks;

        CountingBatchProvider(IPatternDetails pattern, long capacity) {
            this.pattern = pattern;
            this.capacity = capacity;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of(pattern);
        }

        @Override
        public boolean isBusy() {
            busyChecks++;
            return false;
        }

        @Override
        public long eap$currentBatchCapacity(IPatternDetails base, long requested) {
            return Math.min(capacity, requested);
        }

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] held) {
            throw new AssertionError("容量为零的测试供应器不得收到实际推送");
        }
    }

    private static final class WideMachine extends ItemStackHandler {
        private int slotReads;
        private int simulations;
        private int writes;

        WideMachine() {
            super(11);
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            slotReads++;
            return super.getStackInSlot(slot);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 16_384;
        }

        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot < 9;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (simulate) {
                simulations++;
            } else {
                writes++;
            }
            return super.insertItem(slot, stack, simulate);
        }

        void clearCounters() {
            slotReads = 0;
            simulations = 0;
            writes = 0;
        }
    }

    private static class TwoSlotMachine extends ItemStackHandler {
        private int capacity;
        private int slotReads;
        private int simulatedInserts;
        private int largestInputA;
        private int largestInputB;

        TwoSlotMachine(int capacity) {
            super(2);
            this.capacity = capacity;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            slotReads++;
            return super.getStackInSlot(slot);
        }

        @Override
        public int getSlotLimit(int slot) {
            return capacity;
        }

        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return capacity;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (simulate) {
                simulatedInserts++;
            }
            var leftover = super.insertItem(slot, stack, simulate);
            if (!simulate && stack.is(Items.IRON_INGOT)) {
                largestInputA = Math.max(largestInputA, stack.getCount() - leftover.getCount());
            }
            if (!simulate && stack.is(Items.REDSTONE)) {
                largestInputB = Math.max(largestInputB, stack.getCount() - leftover.getCount());
            }
            return leftover;
        }

        void expect(int expectedA, int expectedB) {
            int a = count(Items.IRON_INGOT);
            int b = count(Items.REDSTONE);
            check(a == expectedA && b == expectedB,
                    "预计机器收到 " + expectedA + "A + " + expectedB + "B，实际为 " + a + "A + " + b + "B");
        }

        int count(Item item) {
            int total = 0;
            for (int slot = 0; slot < getSlots(); slot++) {
                var stack = getStackInSlot(slot);
                if (stack.is(item)) {
                    total += stack.getCount();
                }
            }
            return total;
        }
    }

    private static void pattern(PatternProviderBlockEntity provider, List<GenericStack> inputs, AEItemKey output,
            int amount) {
        var stack = PatternDetailsHelper.encodeProcessingPattern(inputs.toArray(GenericStack[]::new),
                new GenericStack[] { new GenericStack(output, amount) });
        check(provider.getLogic().getPatternInv().addItems(stack).isEmpty(), "供应器未能收录样板");
    }

    private static void returnItems(PatternProviderBlockEntity provider, AEItemKey key, int count) {
        long inserted = provider.getLogic().getReturnInv().insert(key, count, Actionable.MODULATE, new BaseActionSource());
        check(inserted == count, "供应器回收了 " + inserted + " 个产物，预期为 " + count);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }
}
