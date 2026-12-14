package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.crafting.CraftingPlan;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.extendedae_plus.api.crafting.ScaledMolecularAssemblerPattern;
import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import com.extendedae_plus.mixin.advancedae.accessor.AdvCraftingCPULogicAccessor;
import com.extendedae_plus.mixin.ae2.accessor.CraftingCpuLogicAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class MatrixNetworkGameTests {
    private static final int START_DAMAGE = 7;
    private static final BlockPos CONTROLLER = new BlockPos(2, 1, 3);
    private static final BlockPos DRIVE = CONTROLLER.north();
    private static final BlockPos MATRIX_MIN = DRIVE.east();

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void wornCrystalWithCraftingCpu(GameTestHelper helper) {
        run(helper, AEBlocks.CRAFTING_STORAGE_64K.block(), null, false, 12, 1);
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void wornCrystalWithQuantumComputer(GameTestHelper helper) {
        run(helper, quantumComputer(), null, false, 12, 9, 3);
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void tenEssenceWithInfusionCrystal(GameTestHelper helper) {
        run(helper, AEBlocks.CRAFTING_STORAGE_64K.block(), ModBlocks.CRAFTING_ACCELERATOR_16x.get(), true, 10, 10);
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void tenEssenceWithQuantumComputer(GameTestHelper helper) {
        run(helper, quantumComputer(), null, true, 10, 9, 1);
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void infusionCrystalContinuesAfterFullBatch(GameTestHelper helper) {
        run(helper, AEBlocks.CRAFTING_STORAGE_64K.block(), ModBlocks.CRAFTING_ACCELERATOR_64x.get(), true, 80, 65, 15);
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void infusionCrystalLimitedByMatrix(GameTestHelper helper) {
        run(helper, AEBlocks.CRAFTING_STORAGE_64K.block(), ModBlocks.CRAFTING_ACCELERATOR_1024x.get(), true, 530, 512, 18);
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void ordinaryMatrixPatternDispatchesEntireOrder(GameTestHelper helper) {
        int crafts = 24;
        var scenario = buildNetwork(helper, AEBlocks.CRAFTING_STORAGE_64K.block(), null, true, crafts);
        var core = (HybridCoreBlockEntity) helper.getBlockEntity(MATRIX_MIN.offset(1, 1, 1));
        var coal = item("minecraft:coal");
        var coalBlock = item("minecraft:coal_block");
        core.getPatternInventory().setItemDirect(1, scenario.encode("minecraft:coal_block", coalBlock,
                coal, coal, coal, coal, coal, coal, coal, coal, coal));
        helper.startSequence()
                .thenWaitUntil(scenario::awaitNetwork)
                .thenExecute(() -> {
                    scenario.stock(coal, 9L * crafts + 1);
                    scenario.request(coalBlock);
                })
                .thenWaitUntil(() -> helper.assertTrue(scenario.plan.isDone(), "等待煤炭块合成计划"))
                .thenExecute(() -> {
                    var plan = scenario.completedPlan();
                    boolean dispatchedAsOneBatch = plan.patternTimes().size() == 1
                            && plan.patternTimes().entrySet().stream().anyMatch(entry -> entry.getValue() == 1L
                                    && entry.getKey() instanceof ScaledMolecularAssemblerPattern scaled
                                    && scaled.getMultiplier() == crafts);
                    helper.assertTrue(!plan.simulation() && dispatchedAsOneBatch, "计划应生成覆盖整笔订单的单个倍率样板");
                    scenario.submit(plan);
                    var grid = scenario.drive.getMainNode().getGrid();
                    var crafting = (CraftingService) grid.getCraftingService();
                    var cpu = (CraftingCPUCluster) crafting.getCpus().iterator().next();
                    int dispatched = cpu.craftingLogic.executeCrafting(1, crafting, grid.getEnergyService(), helper.getLevel());
                    helper.assertTrue(dispatched == 1 && core.eap$getSuperMatrixCluster().getConcurrentExecutions() == crafts,
                            "超级装配矩阵应以一次派发接收并登记整笔煤炭块订单");
                })
                .thenWaitUntil(() -> {
                    var stock = scenario.drive.getMainNode().getGrid().getStorageService().getInventory().getAvailableStacks();
                    helper.assertTrue(stock.get(coalBlock) == crafts && stock.get(coal) == 1, "等待整批煤炭块入库");
                })
                .thenSucceed();
    }

    private static Block quantumComputer() {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("advanced_ae:quantum_core")).orElseThrow();
    }

    private static void run(GameTestHelper helper, Block cpu, @Nullable Block accelerator, boolean ordinaryCrystal,
            int crafts, int... batches) {
        var scenario = buildNetwork(helper, cpu, accelerator, ordinaryCrystal, crafts);
        var sequence = helper.startSequence()
                .thenWaitUntil(scenario::awaitNetwork)
                .thenExecute(scenario::request)
                .thenWaitUntil(() -> helper.assertTrue(scenario.plan.isDone(), "等待合成计划"))
                .thenExecute(scenario::submit);
        for (int batch : batches) sequence.thenWaitUntil(() -> scenario.verifyDispatch(batch));
        sequence.thenWaitUntil(scenario::verifyResult).thenSucceed();
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void mixedTasksShareCpuDispatches(GameTestHelper helper) {
        mixedTasks(helper, AEBlocks.CRAFTING_STORAGE_64K.block(), ModBlocks.CRAFTING_ACCELERATOR_16x.get(), 16);
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void mixedTasksShareQuantumDispatches(GameTestHelper helper) {
        mixedTasks(helper, quantumComputer(), null, 9);
    }

    private static void mixedTasks(GameTestHelper helper, Block cpu, @Nullable Block accelerator, int toolCrafts) {
        var scenario = buildNetwork(helper, cpu, accelerator, true, toolCrafts);
        var patterns = ((HybridCoreBlockEntity) helper.getBlockEntity(MATRIX_MIN.offset(1, 1, 1))).getPatternInventory();
        var coal = item("minecraft:coal");
        var iron = item("minecraft:iron_ingot");
        patterns.setItemDirect(1, scenario.encode("minecraft:coal_block", item("minecraft:coal_block"),
                coal, coal, coal, coal, coal, coal, coal, coal, coal));
        patterns.setItemDirect(2, scenario.encode("minecraft:iron_block", item("minecraft:iron_block"),
                iron, iron, iron, iron, iron, iron, iron, iron, iron));
        helper.startSequence().thenWaitUntil(scenario::awaitNetwork)
                .thenExecute(() -> scenario.verifyMixedDispatch(coal, iron)).thenSucceed();
    }

    private static CraftRequest buildNetwork(GameTestHelper helper, Block cpu, @Nullable Block accelerator,
            boolean ordinaryCrystal, int crafts) {
        for (var pos : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(2, 2, 2))) {
            int boundaries = (pos.getX() == 1 ? 0 : 1) + (pos.getY() == 1 ? 0 : 1) + (pos.getZ() == 1 ? 0 : 1);
            helper.setBlock(MATRIX_MIN.offset(pos), switch (boundaries) {
                case 0 -> ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get();
                case 1 -> ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get();
                default -> ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get();
            });
        }
        helper.setBlock(CONTROLLER, AEBlocks.CONTROLLER.block());
        helper.setBlock(CONTROLLER.west(), AEBlocks.CREATIVE_ENERGY_CELL.block());
        helper.setBlock(CONTROLLER.above(), cpu);
        if (accelerator != null) helper.setBlock(CONTROLLER.above(2), accelerator);
        helper.setBlock(DRIVE, AEBlocks.DRIVE.block());
        var drive = (DriveBlockEntity) helper.getBlockEntity(DRIVE);
        drive.getInternalInventory().setItemDirect(0, AEItems.ITEM_CELL_64K.stack());
        var scenario = new CraftRequest(helper, drive, ordinaryCrystal, crafts);
        scenario.installPatterns();
        return scenario;
    }

    private static AEItemKey item(String id) {
        return AEItemKey.of(new ItemStack(BuiltInRegistries.ITEM.getOptional(new ResourceLocation(id)).orElseThrow()));
    }

    private static AEItemKey withDamage(AEItemKey key, int damage) {
        var stack = key.toStack();
        stack.setDamageValue(damage);
        return AEItemKey.of(stack);
    }

    private static class CraftRequest {
        private final GameTestHelper helper;
        private final DriveBlockEntity drive;
        private final IActionSource source;
        private final AEItemKey essence = item("mysticalagriculture:inferium_essence");
        private final AEItemKey product = item("mysticalagriculture:prudentium_essence");
        private final AEItemKey crystal;
        private final AEItemKey shard = item("mysticalagriculture:prosperity_shard");
        private final AEItemKey gemstone = item("mysticalagriculture:inferium_gemstone");
        private final AEItemKey worn;
        private final boolean ordinaryCrystal;
        private final int crafts;
        private Future<ICraftingPlan> plan;

        private CraftRequest(GameTestHelper helper, DriveBlockEntity drive, boolean ordinaryCrystal, int crafts) {
            this.helper = helper;
            this.drive = drive;
            this.source = IActionSource.ofMachine(drive);
            this.ordinaryCrystal = ordinaryCrystal;
            this.crafts = crafts;
            this.crystal = item(ordinaryCrystal ? "mysticalagriculture:infusion_crystal" : "matc:inferium_crystal");
            this.worn = withDamage(this.crystal, START_DAMAGE);
        }

        private void installPatterns() {
            var core = (HybridCoreBlockEntity) this.helper.getBlockEntity(MATRIX_MIN.offset(1, 1, 1));
            var patterns = core.getPatternInventory();
            String recipe = this.ordinaryCrystal ? "worn_tool_test:prudentium_essence" : "matc:prudentium_essence";
            patterns.setItemDirect(0, this.encode(recipe, this.product,
                    null, this.essence, null, this.essence, this.crystal, this.essence, null, this.essence, null));
            if (this.ordinaryCrystal) return;
            patterns.setItemDirect(1, this.encode("matc:crystals/inferium", this.crystal,
                    this.shard, this.essence, this.shard, this.essence, this.gemstone, this.essence,
                    this.shard, this.essence, this.shard));
        }

        private ItemStack encode(String id, AEItemKey output, AEItemKey... inputs) {
            var recipe = (CraftingRecipe) this.helper.getLevel().getRecipeManager()
                    .byKey(new ResourceLocation(id)).orElseThrow();
            var stacks = Arrays.stream(inputs).map(key -> key == null ? ItemStack.EMPTY : key.toStack())
                    .toArray(ItemStack[]::new);
            return PatternDetailsHelper.encodeCraftingPattern(recipe, stacks, output.toStack(), true, false);
        }

        private void awaitNetwork() {
            var grid = this.drive.getMainNode().getGrid();
            this.helper.assertTrue(grid != null && this.drive.getMainNode().isActive(), "等待 ME 驱动器上线");
            var crafting = grid.getCraftingService();
            this.helper.assertTrue(!crafting.getCpus().isEmpty(), "等待合成 CPU 上线");
            this.helper.assertTrue(crafting.isCraftable(this.product) && (this.ordinaryCrystal || crafting.isCraftable(this.crystal)),
                    "等待超级装配矩阵发布测试样板");
        }

        private void stock(AEItemKey key, long amount) {
            var inventory = this.drive.getMainNode().getGrid().getStorageService().getInventory();
            this.helper.assertTrue(inventory.insert(key, amount, Actionable.MODULATE, this.source) == amount,
                    "ME 驱动器未接受全部初始材料 " + key);
        }

        private void request() {
            this.stock(this.worn, 1);
            this.stock(this.essence, 8 * this.crafts);
            this.stock(this.shard, 4 * this.crafts);
            this.stock(this.gemstone, this.crafts);
            this.request(this.product);
        }

        private void request(AEItemKey output) {
            this.plan = this.drive.getMainNode().getGrid().getCraftingService().beginCraftingCalculation(
                    this.helper.getLevel(), () -> this.source, output, this.crafts, CalculationStrategy.REPORT_MISSING_ITEMS);
        }

        private ICraftingPlan completedPlan() {
            try {
                return this.plan.get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            } catch (ExecutionException failed) {
                throw new IllegalStateException(failed.getCause());
            }
        }

        private void submit() {
            var result = this.completedPlan();
            this.helper.assertTrue(!result.simulation() && result.usedItems().get(this.worn) == 1,
                    "合成计划必须使用库存中的一颗已磨损水晶");
            this.helper.assertTrue(result.patternTimes().size() == 1 && result.usedItems().get(this.gemstone) == 0,
                    "精华订单意外安排了新水晶的制作");
            this.submit(result);
        }

        private void submit(ICraftingPlan result) {
            var submitted = this.drive.getMainNode().getGrid().getCraftingService()
                    .submitJob(result, null, null, true, this.source);
            this.helper.assertTrue(submitted.successful(), "合成 CPU 拒绝订单 " + submitted.errorCode());
        }

        private void verifyDispatch(int expectedCrafts) {
            var hybrid = (HybridCoreBlockEntity) this.helper.getBlockEntity(MATRIX_MIN.offset(1, 1, 1));
            var matrix = hybrid.eap$getSuperMatrixCluster();
            this.helper.assertTrue(matrix.getStats().parallelBudget() - matrix.getAvailableExecutions() == expectedCrafts,
                    "矩阵未在一次发配中接收 " + expectedCrafts + " 份配方");
        }

        private void verifyMixedDispatch(AEItemKey coal, AEItemKey iron) {
            var grid = this.drive.getMainNode().getGrid();
            var service = (CraftingService) grid.getCraftingService();
            var cpu = service.getCpus().iterator().next();
            var matrix = ((HybridCoreBlockEntity) this.helper.getBlockEntity(MATRIX_MIN.offset(1, 1, 1))).eap$getSuperMatrixCluster();
            var patterns = matrix.getAvailablePatterns();
            var ordered = new LinkedHashMap<IPatternDetails, Long>();
            ordered.put(patterns.get(1), 1L);
            ordered.put(patterns.get(0), (long) this.crafts);
            ordered.put(patterns.get(2), 1L);
            var used = new KeyCounter();
            used.add(coal, 9);
            used.add(iron, 9);
            used.add(this.essence, 4L * this.crafts);
            used.add(this.worn, 1);
            for (var entry : used) this.stock((AEItemKey) entry.getKey(), entry.getLongValue());
            var plan = new CraftingPlan(new GenericStack(item("minecraft:iron_block"), 1), 128, false, false,
                    used, new KeyCounter(), new KeyCounter(), ordered);
            int budget = cpu.getCoProcessors() + 1;
            int pushed;
            long remainingIron;
            if (cpu instanceof CraftingCPUCluster cluster) {
                var logic = cluster.craftingLogic;
                this.helper.assertTrue(logic.trySubmitJob(grid, plan, this.source, null).successful(), "AE2 CPU 拒绝混合任务");
                orderTasks(((CraftingCpuLogicAccessor) (Object) logic).extendedae_plus$getJob(), ordered);
                pushed = logic.executeCrafting(budget, service, grid.getEnergyService(), this.helper.getLevel());
                remainingIron = logic.getInventory().list.get(iron);
            } else {
                var logic = ((AdvCraftingCPU) cpu).craftingLogic;
                this.helper.assertTrue(logic.trySubmitJob(grid, plan, this.source, null).successful(), "量子 CPU 拒绝混合任务");
                orderTasks(((AdvCraftingCPULogicAccessor) (Object) logic).eap$getAdvJob(), ordered);
                pushed = logic.executeCrafting(budget, service, grid.getEnergyService(), this.helper.getLevel());
                remainingIron = logic.getInventory().list.get(iron);
            }
            this.helper.assertTrue(pushed == budget && remainingIron == 9, "预算耗尽后 CPU 仍派发了末项，或返回次数错误");
            this.verifyDispatch(budget - 1);
        }

        private static void orderTasks(Object job, Map<IPatternDetails, Long> order) {
            // 两种 CPU 均将计划复制到散列表，测试须固定同一轮内三项任务的访问顺序。
            try {
                var field = job.getClass().getDeclaredField("tasks");
                field.setAccessible(true);
                var progress = (Map<?, ?>) field.get(job);
                var sorted = new LinkedHashMap<IPatternDetails, Object>();
                for (var pattern : order.keySet()) sorted.put(pattern, progress.get(pattern));
                field.set(job, sorted);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("无法固定 CPU 任务顺序", e);
            }
        }

        private void verifyResult() {
            var stock = this.drive.getMainNode().getGrid().getStorageService().getInventory().getAvailableStacks();
            this.helper.assertTrue(stock.get(this.product) == this.crafts, "等待全部 " + this.crafts + " 份精华入库");
            this.helper.assertTrue(stock.get(withDamage(this.crystal, START_DAMAGE + this.crafts)) == 1,
                    "等待实际使用的水晶按最终耐久返还");
            this.helper.assertTrue(stock.get(this.essence) == 4 * this.crafts && stock.get(this.shard) == 4 * this.crafts
                    && stock.get(this.gemstone) == this.crafts && stock.size() == 5, "最终库存有额外消耗、产物或水晶");
        }
    }
}
