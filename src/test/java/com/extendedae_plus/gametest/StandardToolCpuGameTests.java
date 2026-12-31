package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.IPartHost;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.util.AEColor;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import appeng.crafting.CraftingCalculation;
import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GlobalTestReporter;
import net.minecraft.gametest.framework.JUnitLikeTestReporter;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;

import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

@GameTestHolder("eap_issue176")
public class StandardToolCpuGameTests {
    private static final BlockPos CONTROLLER = new BlockPos(6, 2, 4);
    private static final BlockPos DRIVE = CONTROLLER.north();
    private static final BlockPos MATRIX = DRIVE.east();
    private static final int CRAFTS = 10;
    private static final int IRON_INGOTS = CRAFTS + 2;
    private static final String TEMPLATE = "eap_issue176:cpu_compat";

    @BeforeBatch(batch = "standard_tool_cpu")
    public static void installReporter(ServerLevel level) throws ParserConfigurationException {
        GlobalTestReporter.replaceWith(new JUnitLikeTestReporter(new File("standard-tool-results.xml")));
    }

    @GameTestGenerator
    public static List<TestFunction> standardToolCompatibility() {
        String profile = System.getProperty("extendedaeplus.wornToolCpu", "");
        if (profile.isEmpty()) return List.of();
        var tests = new ArrayList<>(List.of(
                new TestFunction("standard_tool_cpu", profile + "_reuses_worn_hammer", TEMPLATE, 1000, 0, true,
                        helper -> run(helper, profile, false, false)),
                new TestFunction("standard_tool_cpu", profile + "_uses_last_hammer_durability", TEMPLATE, 1000, 0, true,
                        helper -> run(helper, profile, true, false))));
        if (profile.equals("ae2lt")) {
            tests.add(new TestFunction("standard_tool_cpu", "ae2lt_vanilla_plan_reuses_worn_hammer", TEMPLATE, 1000, 0, true,
                    helper -> run(helper, profile, false, true)));
            tests.add(new TestFunction("standard_tool_cpu", "ae2lt_vanilla_plan_uses_last_hammer_durability", TEMPLATE, 1000, 0, true,
                    helper -> run(helper, profile, true, true)));
        }
        return tests;
    }

    private static void run(GameTestHelper helper, String profile, boolean breaksOnLastCraft, boolean vanillaPlan) {
        var order = new HammerOrder(helper, profile, breaksOnLastCraft, vanillaPlan);
        helper.startSequence()
                .thenWaitUntil(order::awaitNetwork)
                .thenExecute(order::request)
                .thenWaitUntil(() -> helper.assertTrue(order.plan.isDone(), "等待工程锤合成计划"))
                .thenExecute(order::submit)
                .thenWaitUntil(order::verifyAssignedCpu)
                .thenWaitUntil(order::verifyResult)
                .thenExecute(order::verifyExecution)
                .thenSucceed();
    }

    private static void buildNetwork(GameTestHelper helper, String profile) {
        for (var offset : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(2, 2, 2))) {
            int boundaries = (offset.getX() == 1 ? 0 : 1) + (offset.getY() == 1 ? 0 : 1) + (offset.getZ() == 1 ? 0 : 1);
            helper.setBlock(MATRIX.offset(offset), switch (boundaries) {
                case 0 -> ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get();
                case 1 -> ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get();
                default -> ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get();
            });
        }
        helper.setBlock(CONTROLLER, AEBlocks.CONTROLLER.block());
        helper.setBlock(CONTROLLER.west(), AEBlocks.CREATIVE_ENERGY_CELL.block());
        helper.setBlock(DRIVE, AEBlocks.DRIVE.block());
        switch (profile) {
            case "aae" -> helper.setBlock(CONTROLLER.above(), block("advanced_ae:quantum_core"));
            case "neoeco" -> buildEcoCpu(helper);
            case "ae2lt" -> buildTimeWheelCpu(helper);
            default -> throw new IllegalArgumentException("未知的耐久工具测试 CPU " + profile);
        }
    }

    private static void buildEcoCpu(GameTestHelper helper) {
        var controller = CONTROLLER.offset(-2, 0, 1);
        var casing = block("neoecoae:computation_casing");
        for (var pos : BlockPos.betweenClosed(controller.offset(-3, -1, 0), controller.offset(1, 1, 1))) {
            helper.setBlock(pos, casing);
        }
        placeFacing(helper, controller.offset(-2, 0, 0), "neoecoae:computation_transmitter", Direction.NORTH);
        placeFacing(helper, controller.offset(-2, 0, 1), "neoecoae:computation_threading_core_l4", Direction.SOUTH);
        placeFacing(helper, controller.offset(-3, 0, 0), "neoecoae:computation_cooling_controller_l4", Direction.WEST);
        for (int height : new int[] {-1, 1}) {
            placeFacing(helper, controller.offset(-2, height, 1), "neoecoae:computation_parallel_core_l4", Direction.SOUTH);
            var drive = controller.offset(-2, height, 0);
            placeFacing(helper, drive, "neoecoae:computation_drive", Direction.NORTH);
            var inventory = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, helper.absolutePos(drive), null);
            helper.assertTrue(inventory != null, "ECO 计算驱动器没有物品接口");
            helper.assertTrue(inventory.insertItem(0, item("neoecoae:eco_computation_cell_l4"), false).isEmpty(),
                    "ECO 计算驱动器没有接收存储元件");
        }
        helper.setBlock(controller.offset(1, 0, 1), block("neoecoae:computation_interface"));
        placeFacing(helper, controller, "neoecoae:computation_system_l4", Direction.NORTH);
        placeCable(helper, CONTROLLER.south());
        placeCable(helper, CONTROLLER.south(2));
    }

    private static void buildTimeWheelCpu(GameTestHelper helper) {
        var min = CONTROLLER.offset(-3, 3, -3);
        var casing = block("ae2lt:tianshu_supercomputer_casing");
        var glass = block("ae2lt:tianshu_supercomputer_glass");
        var cooling = block("ae2lt:phase_change_cooling_unit");
        var blank = block("ae2lt:tianshu_blank_unit");
        for (var pos : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(6, 6, 6))) {
            int x = pos.getX();
            int y = pos.getY();
            int z = pos.getZ();
            boolean middle = x >= 2 && x <= 4 && z >= 2 && z <= 4;
            boolean interior = x > 0 && x < 6 && z > 0 && z < 6;
            if (y == 0 || y == 6) {
                helper.setBlock(min.offset(pos), middle ? cooling : casing);
            } else if (interior) {
                helper.setBlock(min.offset(pos), middle && y >= 2 && y <= 4 ? blank : glass);
            } else if ((x == 0 || x == 6) && (z == 0 || z == 6)) {
                helper.setBlock(min.offset(pos), casing);
            }
        }
        helper.setBlock(min.offset(3, 3, 3), block("ae2lt:tianshu_baseline_main_core"));
        helper.setBlock(min.offset(3, 0, 3), block("ae2lt:tianshu_supercomputer_port"));
        placeCable(helper, CONTROLLER.above());
        placeCable(helper, CONTROLLER.above(2));
        placeFacing(helper, min.offset(6, 0, 3), "ae2lt:tianshu_supercomputer_controller", Direction.WEST);
    }

    private static void placeCable(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, AEBlocks.CABLE_BUS.block());
        var host = (IPartHost) helper.getBlockEntity(pos);
        host.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, null);
    }

    private static void placeFacing(GameTestHelper helper, BlockPos pos, String id, Direction facing) {
        helper.setBlock(pos, block(id).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow();
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow());
    }

    private static final class HammerOrder {
        private final GameTestHelper helper;
        private final String profile;
        private final DriveBlockEntity drive;
        private final IActionSource source;
        private final HybridCoreBlockEntity matrix;
        private final AEItemKey iron = AEItemKey.of(item("minecraft:iron_ingot"));
        private final AEItemKey plate = AEItemKey.of(item("immersiveengineering:plate_iron"));
        private final AEItemKey wornHammer;
        private final AEItemKey returnedHammer;
        private final boolean vanillaPlan;
        private Future<ICraftingPlan> plan;
        private ICraftingCPU target;
        private long peak;

        private HammerOrder(GameTestHelper helper, String profile, boolean breaksOnLastCraft, boolean vanillaPlan) {
            this.helper = helper;
            this.profile = profile;
            this.vanillaPlan = vanillaPlan;
            buildNetwork(helper, profile);
            this.drive = (DriveBlockEntity) helper.getBlockEntity(DRIVE);
            this.drive.getInternalInventory().setItemDirect(0, AEItems.ITEM_CELL_64K.stack());
            this.source = IActionSource.ofMachine(this.drive);
            this.matrix = (HybridCoreBlockEntity) helper.getBlockEntity(MATRIX.offset(1, 1, 1));
            var hammer = item("immersiveengineering:hammer");
            var recipe = helper.getLevel().getRecipeManager()
                    .byKey(ResourceLocation.parse("immersiveengineering:crafting/plate_iron_hammering")).orElseThrow();
            var inputs = new ItemStack[] {this.iron.toStack(), hammer.copy(), ItemStack.EMPTY, ItemStack.EMPTY,
                    ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
            this.matrix.getPatternInventory().setItemDirect(0,
                    PatternDetailsHelper.encodeCraftingPattern(new RecipeHolder<>(recipe.id(), (CraftingRecipe) recipe.value()),
                            inputs, this.plate.toStack(), true, false));
            // 沉浸工程在磨损值超过上限时销毁工程锤。
            hammer.setDamageValue(breaksOnLastCraft ? hammer.getMaxDamage() - CRAFTS + 1 : 7);
            this.wornHammer = AEItemKey.of(hammer.copy());
            hammer.setDamageValue(hammer.getDamageValue() + CRAFTS);
            this.returnedHammer = breaksOnLastCraft ? null : AEItemKey.of(hammer);
        }

        private void awaitNetwork() {
            var node = this.drive.getMainNode();
            this.helper.assertTrue(node.getGrid() != null && node.isActive(), "等待 ME 驱动器上线");
            var crafting = node.getGrid().getCraftingService();
            this.helper.assertTrue(crafting.isCraftable(this.plate), "等待超级装配矩阵发布工程锤样板");
            String cpuClass = switch (this.profile) {
                case "aae" -> "AdvCraftingCPU";
                case "neoeco" -> "ECOCraftingCPU";
                case "ae2lt" -> "TimeWheelCraftingCpuPool";
                default -> throw new IllegalStateException(this.profile);
            };
            this.target = crafting.getCpus().stream()
                    .filter(cpu -> cpu.getClass().getSimpleName().equals(cpuClass))
                    .filter(cpu -> !cpu.isBusy() && cpu.getAvailableStorage() > 0)
                    .findFirst().orElse(null);
            this.helper.assertTrue(this.target != null, "等待目标合成 CPU 上线 " + cpuClass);
        }

        private void request() {
            var grid = this.drive.getMainNode().getGrid();
            var inventory = grid.getStorageService().getInventory();
            this.helper.assertTrue(inventory.insert(this.wornHammer, 1, Actionable.MODULATE, this.source) == 1,
                    "ME 驱动器没有接收已磨损的工程锤");
            this.helper.assertTrue(inventory.insert(this.iron, IRON_INGOTS, Actionable.MODULATE, this.source) == IRON_INGOTS,
                    "ME 驱动器没有接收足量铁锭");
            if (this.vanillaPlan) {
                // 使用原版 AE2 规划器生成对照计划，单独校验时轮 CPU 的执行路径。
                var calculation = new CraftingCalculation(this.helper.getLevel(), grid, () -> this.source,
                        new GenericStack(this.plate, CRAFTS), CalculationStrategy.REPORT_MISSING_ITEMS);
                this.plan = CompletableFuture.supplyAsync(calculation::run);
            } else {
                this.plan = grid.getCraftingService().beginCraftingCalculation(this.helper.getLevel(), () -> this.source,
                        this.plate, CRAFTS, CalculationStrategy.REPORT_MISSING_ITEMS);
            }
        }

        private void submit() {
            ICraftingPlan result;
            try {
                result = this.plan.get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            } catch (ExecutionException failed) {
                throw new IllegalStateException(failed.getCause());
            }
            if (result.simulation() || result.usedItems().get(this.wornHammer) != 1
                    || result.usedItems().get(this.iron) != CRAFTS || result.patternTimes().size() != 1
                    || !result.patternTimes().containsValue((long) CRAFTS)) {
                var missing = new StringJoiner(", ", "[", "]");
                for (var entry : result.missingItems()) {
                    missing.add(entry.getKey().getId() + " × " + entry.getLongValue());
                }
                this.helper.fail("合成计划必须用一把已磨损工程锤和十个铁锭执行十次样板，实际 simulation="
                        + result.simulation() + "，工程锤=" + result.usedItems().get(this.wornHammer)
                        + "，铁锭=" + result.usedItems().get(this.iron)
                        + "，样板执行次数=" + result.patternTimes().values() + "，缺少=" + missing);
            }
            var submitted = this.drive.getMainNode().getGrid().getCraftingService()
                    .submitJob(result, null, this.target, true, this.source);
            this.helper.assertTrue(submitted.successful(), "目标合成 CPU 拒绝订单 " + submitted.errorCode());
        }

        private void verifyAssignedCpu() {
            String executor = this.profile.equals("ae2lt") ? "TimeWheelCraftingCPU" : this.target.getClass().getSimpleName();
            var crafting = this.drive.getMainNode().getGrid().getCraftingService();
            this.helper.assertTrue(crafting.getCpus().stream().anyMatch(cpu ->
                    cpu.getClass().getSimpleName().equals(executor) && cpu.isBusy()
                            && cpu.getJobStatus() != null && this.plate.equals(cpu.getJobStatus().crafting().what())),
                    "等待目标 CPU 实际执行铁板订单 " + executor);
        }

        private void verifyResult() {
            this.peak = Math.max(this.peak, this.matrix.eap$getSuperMatrixCluster().getConcurrentExecutions());
            var stock = this.drive.getMainNode().getGrid().getStorageService().getInventory().getAvailableStacks();
            this.helper.assertTrue(stock.get(this.plate) == CRAFTS, "等待十块铁板入库，实际数量 " + stock.get(this.plate));
            this.helper.assertTrue(stock.get(this.iron) == IRON_INGOTS - CRAFTS, "铁锭消耗量错误");
            int expectedTypes = this.returnedHammer == null ? 2 : 3;
            this.helper.assertTrue(stock.size() == expectedTypes
                    && (this.returnedHammer == null || stock.get(this.returnedHammer) == 1),
                    "工具的最终返还数量或耐久错误");
        }

        private void verifyExecution() {
            long expectedPeak = this.profile.equals("aae") ? 9 : 1;
            this.helper.assertTrue(this.peak == expectedPeak,
                    "矩阵峰值并行份数应为 " + expectedPeak + "，实际为 " + this.peak);
        }
    }
}
