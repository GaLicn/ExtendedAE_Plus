package com.extendedae_plus.gametest;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import com.extendedae_plus.api.crafting.ScaledMolecularAssemblerPattern;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCalculator;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCluster;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixStats;
import com.extendedae_plus.content.matrix.supermatrix.UltimateSuperAssemblerMatrixStructure;
import com.extendedae_plus.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.Consumer;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class MatrixRegressionGameTests {

    private static final String TEMPLATE = "machine_batch_test";
    private static final int UPDATE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final BlockPos WORK_MATRIX = new BlockPos(2, 1, 2);
    private static final BlockPos WORK_DRIVE = WORK_MATRIX.west();
    private static final BlockPos WORK_ENERGY = WORK_DRIVE.west();

    @GameTest(template = TEMPLATE, timeoutTicks = 750)
    public static void matrixRecoversFullChunkWithoutLoadingOutside(GameTestHelper helper) {
        var level = helper.getLevel();
        var left = new ChunkPos(-256, 256);
        var right = new ChunkPos(left.x + 1, left.z);
        var outside = new ChunkPos(left.x, left.z - 1);
        var origin = new BlockPos(left.getMinBlockX() + 8, -40, left.getMinBlockZ());
        var framePos = origin.offset(4, 4, 0);
        var energyPos = framePos.below();
        level.setChunkForced(left.x, left.z, true);
        level.setChunkForced(right.x, right.z, true);
        var blocks = UltimateSuperAssemblerMatrixStructure.getPreviewBlocks(level.getServer().getResourceManager());
        helper.assertTrue(blocks.size() == 1280, "结构定义应包含 1280 个方块");
        for (var block : blocks) {
            level.setBlock(origin.offset(block.offset()), block.block().defaultBlockState(), UPDATE_FLAGS);
        }
        level.setBlock(energyPos, AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState(), UPDATE_FLAGS);
        helper.assertTrue(SuperAssemblerMatrixCalculator.formUltimate(level, origin), "矩阵初次成型失败");

        int[] outsideLoads = { 0 };
        Consumer<ChunkEvent.Load> countOutsideLoads = event -> {
            if (event.getLevel() == level && event.getChunk().getPos().equals(outside)) {
                outsideLoads[0]++;
            }
        };
        var fullTicket = TicketType.FORCED;
        helper.startSequence().thenWaitUntil(() -> {
            var frame = loadedFrame(level, framePos);
            helper.assertTrue(frame != null && frame.eap$getSuperMatrixCluster() != null
                    && frame.getMainNode().isActive(), "拆除票据前矩阵应成型并通电");
        }).thenExecute(() -> {
            level.getChunkSource().addRegionTicket(fullTicket, left, 0, left);
            level.getChunk(left.x, left.z);
            level.setChunkForced(left.x, left.z, false);
            level.setChunkForced(right.x, right.z, false);
        }).thenExecuteAfter(310, () -> {
            helper.assertTrue(level.getChunkSource().getChunkNow(right.x, right.z) == null, "右侧区块应失去 FULL 可用性");
            helper.assertTrue(level.getChunkSource().getChunkNow(outside.x, outside.z) == null, "外侧区块应保持卸载");
            var frame = loadedFrame(level, framePos);
            helper.assertTrue(frame.getMainNode().isReady(), "已加载侧的框架节点应保持就绪");
            helper.assertTrue(frame.eap$getSuperMatrixCluster() == null, "矩阵应在部分区块失去 FULL 后解除集群");
            NeoForge.EVENT_BUS.addListener(countOutsideLoads);
            level.getChunkSource().addRegionTicket(fullTicket, right, 0, right);
            level.getChunk(right.x, right.z);
        }).thenExecuteAfter(150, () -> {
            NeoForge.EVENT_BUS.unregister(countOutsideLoads);
            try {
                helper.assertTrue(UltimateSuperAssemblerMatrixStructure.matchesAt(level, origin), "恢复区块后结构应完整");
                var frame = loadedFrame(level, framePos);
                helper.assertTrue(frame.eap$getSuperMatrixCluster() != null, "全部区块恢复 FULL 后应自动成型");
                helper.assertTrue(frame.getMainNode().isActive(), "已恢复矩阵应继续接入网络");
                helper.assertTrue(outsideLoads[0] == 0 && level.getChunkSource().getChunkNow(outside.x, outside.z) == null,
                        "矩阵恢复导致外侧区块加载");
            } finally {
                level.getChunkSource().removeRegionTicket(fullTicket, right, 0, right);
                level.getChunkSource().removeRegionTicket(fullTicket, left, 0, left);
            }
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 250)
    public static void matrixPreservesQueuedActiveAndBufferedWork(GameTestHelper helper) {
        placeWorkMatrix(helper);
        var level = helper.getLevel();
        var originalCore = loadedFrame(level, helper.absolutePos(WORK_MATRIX));
        var coalPattern = encodeRecipe(level, "coal_block", Items.COAL_BLOCK, Items.COAL, 9);
        var cakePattern = encodeCake(level);
        int parallelBudget = new SuperAssemblerMatrixStats(1, 1, 1, 0).parallelBudget();
        var updatedCore = new SuperAssemblerMatrixBlockEntity[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(originalCore.getMainNode().isActive()
                        && originalCore.eap$getSuperMatrixCluster() != null, "等待矩阵与测试网络上线"))
                .thenExecute(() -> {
                    var matrix = originalCore.eap$getSuperMatrixCluster();
                    push(helper, matrix, coalPattern, matrix.getStats().parallelBudget() + 1);
                    matrix.tick(1);
                    // 接单方块实体离开集群，同时保存等待中与运行中的批次。
                    updatedCore[0] = reloadWorkHost(helper, originalCore);
                })
                .thenWaitUntil(() -> helper.assertTrue(updatedCore[0].getMainNode().isActive()
                        && updatedCore[0].eap$getSuperMatrixCluster() != null, "等待重建矩阵与测试网络上线"))
                .thenExecute(() -> {
                    var core = updatedCore[0];
                    var matrix = core.eap$getSuperMatrixCluster();
                    int available = matrix.getStats().parallelBudget();
                    helper.assertTrue(matrix.getConcurrentExecutions() == available,
                            "运行中的普通批次应恢复并继续占用并行额度");
                    matrix.tick(matrix.getStats().singleCraftTicks());
                    push(helper, matrix, cakePattern, 1);
                    matrix.tick(1);
                    // 此时煤炭块已交付首批，末批与包含空桶返还的蛋糕仍在运行。
                    updatedCore[0] = reloadWorkHost(helper, core);
                })
                .thenWaitUntil(() -> helper.assertTrue(updatedCore[0].getMainNode().isActive()
                        && updatedCore[0].eap$getSuperMatrixCluster() != null, "等待含返还物的矩阵重新上线"))
                .thenExecute(() -> {
                    var core = updatedCore[0];
                    var matrix = core.eap$getSuperMatrixCluster();
                    var drive = (DriveBlockEntity) helper.getBlockEntity(WORK_DRIVE);
                    var storage = drive.getMainNode().getGrid().getStorageService().getInventory();
                    helper.assertTrue(storage.getAvailableStacks().get(AEItemKey.of(Items.COAL_BLOCK)) == parallelBudget,
                            "存储离线前应已交付首批产物");
                    var cell = drive.getInternalInventory().extractItem(0, 1, false);
                    helper.setBlock(WORK_DRIVE, Blocks.AIR);
                    matrix.tick(matrix.getStats().singleCraftTicks());
                    matrix.tick(matrix.getStats().singleCraftTicks());
                    var buffered = core.saveWithoutMetadata(level.registryAccess()).getCompound("craftWork");
                    helper.assertTrue(countBuffered(level.registryAccess(), buffered, Items.CAKE) == 1 && countBuffered(level.registryAccess(), buffered, Items.BUCKET) == 3,
                            "网络存储离线时应保存全部待交付产物和返还物");
                    helper.setBlock(WORK_ENERGY, Blocks.AIR);
                    updatedCore[0] = reloadWorkHost(helper, core);
                    helper.setBlock(WORK_DRIVE, AEBlocks.DRIVE.block());
                    var replacementDrive = (DriveBlockEntity) helper.getBlockEntity(WORK_DRIVE);
                    replacementDrive.getInternalInventory().setItemDirect(0, cell);
                })
                .thenIdle(24)
                .thenExecute(() -> {
                    var buffered = updatedCore[0].saveWithoutMetadata(level.registryAccess()).getCompound("craftWork");
                    helper.assertTrue(countBuffered(level.registryAccess(), buffered, Items.CAKE) == 1 && countBuffered(level.registryAccess(), buffered, Items.BUCKET) == 3,
                            "断电期间产物与返还物应保留在输出缓冲");
                    helper.setBlock(WORK_ENERGY, AEBlocks.CREATIVE_ENERGY_CELL.block());
                })
                .thenWaitUntil(() -> {
                    var drive = (DriveBlockEntity) helper.getBlockEntity(WORK_DRIVE);
                    helper.assertTrue(drive.getMainNode().isActive(), "等待驱动器恢复供电");
                    var stock = drive.getMainNode().getGrid().getStorageService().getInventory().getAvailableStacks();
                    long coalBlocks = stock.get(AEItemKey.of(Items.COAL_BLOCK));
                    long cakes = stock.get(AEItemKey.of(Items.CAKE));
                    long buckets = stock.get(AEItemKey.of(Items.BUCKET));
                    helper.assertTrue(coalBlocks == parallelBudget + 1 && cakes == 1 && buckets == 3,
                            "重建后的产物数量异常，煤炭块 " + coalBlocks + "，蛋糕 " + cakes + "，空桶 " + buckets);
                })
                .thenIdle(24)
                .thenExecute(() -> {
                    var core = updatedCore[0];
                    var drops = new ArrayList<ItemStack>();
                    core.addAdditionalDrops(level, core.getBlockPos(), drops);
                    helper.assertTrue(!core.saveWithoutMetadata(level.registryAccess()).contains("craftWork") && drops.isEmpty(),
                            "交付完成后方块实体应清空任务和输出缓冲");
                    var matrix = core.eap$getSuperMatrixCluster();
                    push(helper, matrix, coalPattern, 1);
                    matrix.cancelWork();
                    helper.assertTrue(!core.saveWithoutMetadata(level.registryAccess()).contains("craftWork"), "取消任务应同步清空存档内容");
                })
                .thenSucceed();
    }

    private static void placeWorkMatrix(GameTestHelper helper) {
        for (var pos : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(2, 2, 2))) {
            int boundaries = (pos.getX() == 1 ? 0 : 1) + (pos.getY() == 1 ? 0 : 1) + (pos.getZ() == 1 ? 0 : 1);
            helper.setBlock(WORK_MATRIX.offset(pos), switch (boundaries) {
                case 0 -> ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get();
                case 1 -> ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get();
                default -> ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get();
            });
        }
        helper.setBlock(WORK_DRIVE, AEBlocks.DRIVE.block());
        ((DriveBlockEntity) helper.getBlockEntity(WORK_DRIVE)).getInternalInventory()
                .setItemDirect(0, AEItems.ITEM_CELL_64K.stack());
        helper.setBlock(WORK_ENERGY, AEBlocks.CREATIVE_ENERGY_CELL.block());
    }

    private static SuperAssemblerMatrixBlockEntity loadedFrame(ServerLevel level, BlockPos pos) {
        return (SuperAssemblerMatrixBlockEntity) SuperAssemblerMatrixCalculator.getLoadedBlockEntity(level, pos);
    }

    private static SuperAssemblerMatrixBlockEntity reloadWorkHost(GameTestHelper helper, SuperAssemblerMatrixBlockEntity previous) {
        helper.assertTrue(previous.isCore(), "测试宿主应是矩阵核心");
        var level = helper.getLevel();
        var pos = previous.getBlockPos();
        var state = previous.getBlockState();
        var saved = previous.saveWithoutMetadata(level.registryAccess());
        helper.assertTrue(saved.contains("craftWork", Tag.TAG_COMPOUND), "任务应持久化在接收方块实体");
        level.removeBlockEntity(pos);
        var restored = (SuperAssemblerMatrixBlockEntity) previous.getType().create(pos, state);
        restored.loadTag(saved, level.registryAccess());
        level.setBlockEntity(restored);
        SuperAssemblerMatrixCalculator.scheduleRecalculate(level, pos);
        return restored;
    }

    private static IMolecularAssemblerSupportedPattern encodeRecipe(ServerLevel level, String recipeId,
            Item output, Item input, int count) {
        var grid = new ItemStack[9];
        Arrays.fill(grid, 0, count, new ItemStack(input));
        Arrays.fill(grid, count, grid.length, ItemStack.EMPTY);
        return encode(level, recipeId, output, grid);
    }

    private static IMolecularAssemblerSupportedPattern encodeCake(ServerLevel level) {
        return encode(level, "cake", Items.CAKE, new ItemStack[] {
                new ItemStack(Items.MILK_BUCKET), new ItemStack(Items.MILK_BUCKET), new ItemStack(Items.MILK_BUCKET),
                new ItemStack(Items.SUGAR), new ItemStack(Items.EGG), new ItemStack(Items.SUGAR),
                new ItemStack(Items.WHEAT), new ItemStack(Items.WHEAT), new ItemStack(Items.WHEAT)
        });
    }

    private static IMolecularAssemblerSupportedPattern encode(ServerLevel level, String recipeId, Item output,
            ItemStack[] grid) {
        var holder = level.getRecipeManager().byKey(ResourceLocation.parse(recipeId)).orElseThrow();
        var recipe = new RecipeHolder<>(holder.id(), (CraftingRecipe) holder.value());
        var encoded = PatternDetailsHelper.encodeCraftingPattern(recipe, grid, new ItemStack(output), false, false);
        return (IMolecularAssemblerSupportedPattern) PatternDetailsHelper.decodePattern(encoded, level);
    }

    private static void push(GameTestHelper helper, SuperAssemblerMatrixCluster matrix,
            IMolecularAssemblerSupportedPattern pattern, int count) {
        var scaled = new ScaledMolecularAssemblerPattern(pattern, count);
        var inputs = scaled.getInputs();
        var counters = new KeyCounter[inputs.length];
        for (int i = 0; i < inputs.length; i++) {
            counters[i] = new KeyCounter();
            var input = inputs[i];
            var stack = input.getPossibleInputs()[0];
            counters[i].add(stack.what(), stack.amount() * input.getMultiplier());
        }
        helper.assertTrue(matrix.pushPattern(scaled, counters), "矩阵应接受完整配方");
        for (var counter : counters) {
            helper.assertTrue(counter.isEmpty(), "接单后应消费 CPU 提供的材料");
        }
    }

    private static long countBuffered(HolderLookup.Provider registries, CompoundTag work, Item item) {
        long total = 0;
        var key = AEItemKey.of(item);
        for (var tag : work.getList("output", Tag.TAG_COMPOUND)) {
            var stack = GenericStack.readTag(registries, (CompoundTag) tag);
            if (stack != null && stack.what().equals(key)) {
                total += stack.amount();
            }
        }
        return total;
    }
}
