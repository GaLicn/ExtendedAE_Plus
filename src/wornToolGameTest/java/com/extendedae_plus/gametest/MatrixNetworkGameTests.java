package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.init.ModBlocks;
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

import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class MatrixNetworkGameTests {
    private static final int CRAFTS = 12;
    private static final int START_DAMAGE = 7;
    private static final BlockPos CONTROLLER = new BlockPos(2, 1, 3);
    private static final BlockPos DRIVE = CONTROLLER.north();
    private static final BlockPos MATRIX_MIN = DRIVE.east();

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void wornCrystalWithCraftingCpu(GameTestHelper helper) {
        run(helper, AEBlocks.CRAFTING_STORAGE_64K.block());
    }

    @GameTest(template = "igloo/top", timeoutTicks = 700)
    public static void wornCrystalWithQuantumComputer(GameTestHelper helper) {
        run(helper, BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("advanced_ae:quantum_core")).orElseThrow());
    }

    private static void run(GameTestHelper helper, Block cpu) {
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
        helper.setBlock(DRIVE, AEBlocks.DRIVE.block());
        var drive = (DriveBlockEntity) helper.getBlockEntity(DRIVE);
        drive.getInternalInventory().setItemDirect(0, AEItems.ITEM_CELL_64K.stack());
        var scenario = new CraftRequest(helper, drive);
        scenario.installPatterns();
        helper.startSequence()
                .thenWaitUntil(scenario::awaitNetwork)
                .thenExecute(scenario::request)
                .thenWaitUntil(() -> helper.assertTrue(scenario.plan.isDone(), "等待合成计划"))
                .thenExecute(scenario::submit)
                .thenWaitUntil(scenario::verifyResult)
                .thenSucceed();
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
        private final AEItemKey crystal = item("matc:inferium_crystal");
        private final AEItemKey shard = item("mysticalagriculture:prosperity_shard");
        private final AEItemKey gemstone = item("mysticalagriculture:inferium_gemstone");
        private final AEItemKey worn = withDamage(this.crystal, START_DAMAGE);
        private Future<ICraftingPlan> plan;

        private CraftRequest(GameTestHelper helper, DriveBlockEntity drive) {
            this.helper = helper;
            this.drive = drive;
            this.source = IActionSource.ofMachine(drive);
        }

        private void installPatterns() {
            var core = (HybridCoreBlockEntity) this.helper.getBlockEntity(MATRIX_MIN.offset(1, 1, 1));
            var patterns = core.getPatternInventory();
            patterns.setItemDirect(0, this.encode("matc:prudentium_essence", this.product,
                    null, this.essence, null, this.essence, this.crystal, this.essence, null, this.essence, null));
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
            this.helper.assertTrue(crafting.isCraftable(this.product) && crafting.isCraftable(this.crystal),
                    "等待超级装配矩阵发布精华和备用水晶两张样板");
        }

        private void stock(AEItemKey key, long amount) {
            var inventory = this.drive.getMainNode().getGrid().getStorageService().getInventory();
            this.helper.assertTrue(inventory.insert(key, amount, Actionable.MODULATE, this.source) == amount,
                    "ME 驱动器未接受全部初始材料 " + key);
        }

        private void request() {
            this.stock(this.worn, 1);
            this.stock(this.essence, 8 * CRAFTS);
            this.stock(this.shard, 4 * CRAFTS);
            this.stock(this.gemstone, CRAFTS);
            this.plan = this.drive.getMainNode().getGrid().getCraftingService().beginCraftingCalculation(
                    this.helper.getLevel(), () -> this.source, this.product, CRAFTS, CalculationStrategy.REPORT_MISSING_ITEMS);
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
            this.helper.assertTrue(!result.simulation() && result.usedItems().get(this.worn) == 1,
                    "合成计划必须使用库存中的一颗已磨损水晶");
            this.helper.assertTrue(result.patternTimes().size() == 1 && result.usedItems().get(this.gemstone) == 0,
                    "精华订单意外安排了新水晶的制作");
            var submitted = this.drive.getMainNode().getGrid().getCraftingService()
                    .submitJob(result, null, null, true, this.source);
            this.helper.assertTrue(submitted.successful(), "合成 CPU 拒绝订单 " + submitted.errorCode());
        }

        private void verifyResult() {
            var stock = this.drive.getMainNode().getGrid().getStorageService().getInventory().getAvailableStacks();
            this.helper.assertTrue(stock.get(this.product) == CRAFTS, "等待全部 " + CRAFTS + " 份精华入库");
            this.helper.assertTrue(stock.get(withDamage(this.crystal, START_DAMAGE + CRAFTS)) == 1,
                    "等待实际使用的水晶按最终耐久返还");
            this.helper.assertTrue(stock.get(this.essence) == 4 * CRAFTS && stock.get(this.shard) == 4 * CRAFTS
                    && stock.get(this.gemstone) == CRAFTS && stock.size() == 5, "最终库存有额外消耗、产物或水晶");
        }
    }
}
