package com.extendedae_plus.util.uploadPattern;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.core.definitions.AEItems;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AESmithingTablePattern;
import appeng.crafting.pattern.AEStonecuttingPattern;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.menu.slot.RestrictedInputSlot;
import com.extendedae_plus.content.matrix.PatternCorePlusBlockEntity;
import com.extendedae_plus.content.matrix.UploadCoreBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixBlockEntity;
import com.extendedae_plus.mixin.ae2.accessor.PatternEncodingTermMenuAccessor;
import com.glodblock.github.extendedae.common.me.matrix.ClusterAssemblerMatrix;
import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixPattern;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.extendedae_plus.util.GlobalSendMessage.sendPlayerMessage;

/**
 * ExtendedAE 装配矩阵样板上传
 * 用于从 AE2 的样板编码终端上传至装配矩阵（仅合成样板）。
 */
public final class MatrixUploadUtil {
    private MatrixUploadUtil() {}

    public record MatrixInventoryTarget(InternalInventory insertInventory,
                                        InternalInventory patternInventory,
                                        BlockPos pos,
                                        boolean plus) {}

    /**
     * 从 AE2 的样板编码终端菜单上传当前“已编码合成样板”至 ExtendedAE 装配矩阵（仅合成样板）
     *
     * @param player 服务器玩家
     * @param menu   PatternEncodingTermMenu
     * @return 矩阵已接收样板或已处理重复样板时返回 {@code true}
     */
    public static boolean uploadFromEncodingMenuToMatrix(ServerPlayer player, PatternEncodingTermMenu menu) {
        if (player == null || menu == null) return false;
        // 读取已编码槽位的物品
        RestrictedInputSlot encodedSlot = ((PatternEncodingTermMenuAccessor) menu).eap$getEncodedPatternSlot();
        ItemStack stack = encodedSlot.getItem();
        if (stack.isEmpty() || !PatternDetailsHelper.isEncodedPattern(stack)) return false;

        // 仅允许“合成/锻造台/切石机样板”
        IPatternDetails details = PatternDetailsHelper.decodePattern(stack, player.level());
        if (!(details instanceof AECraftingPattern
                || details instanceof AESmithingTablePattern
                || details instanceof AEStonecuttingPattern)) {
            return false;
        }

        // 获取 AE 网络
        IGridNode node = menu.getNetworkNode();
        if (node == null) return false;

        IGrid grid = node.getGrid();
        if (grid == null) return false;

        int stackCount = stack.getCount();
        ItemStack toInsert = stack.copy();

        // 收集所有可用的装配矩阵（图样模块）内部库存并逐一尝试（遵循其过滤规则）
        List<MatrixInventoryTarget> inventories = findAllMatrixPatternInventories(grid);

        // 在尝试上传之前，检查装配矩阵是否已经存在相同样板（物品与NBT完全一致）
        if (matrixContainsPattern(inventories, stack)) {
            // 直接提醒并跳过上传，并将同等数量的空白样板放回空白样板槽，否则退回玩家背包
            sendPlayerMessage(player, Component.translatable("extendedae_plus.upload_to_matrix.repetition"));
            refundBlankPattern(player, menu, stackCount);
            encodedSlot.set(ItemStack.EMPTY);
            return true;
        }
        // 尝试插入
        for (MatrixInventoryTarget target : inventories) {
            if (target == null || target.insertInventory() == null || target.patternInventory() == null) continue;
            ItemStack[] before = snapshotInventory(target.patternInventory());
            ItemStack remain = target.insertInventory().addItems(toInsert);
            if (remain.getCount() < stackCount) {
                completeUploadSuccess(player, encodedSlot, stack, remain, target, findLastChangedSlot(target.patternInventory(), before));
                return true;
            }
        }
        return false;
    }
    /**
     * 直接上传已创建的样板到装配矩阵（不从菜单读取）
     *
     * @param player 服务器玩家
     * @param pattern 已编码的样板
     * @param grid AE网络
     * @return 是否上传成功
     */
    public static boolean uploadPatternToMatrix(ServerPlayer player, ItemStack pattern, IGrid grid) {
        return uploadPatternToMatrix(player, pattern, grid, false);
    }

    /**
     * @param quiet true 时结果提示走动作栏（供合成链批量编码等场景使用，避免刷聊天框）
     */
    public static boolean uploadPatternToMatrix(ServerPlayer player, ItemStack pattern, IGrid grid, boolean quiet) {
        if (player == null || pattern.isEmpty() || grid == null) {
            return false;
        }

        // 验证是否为已编码的样板
        if (!PatternDetailsHelper.isEncodedPattern(pattern)) {
            return false;
        }

        // 仅允许"合成/锻造台/切石机样板"
        IPatternDetails details = PatternDetailsHelper.decodePattern(pattern, player.level());
        if (!(details instanceof AECraftingPattern
                || details instanceof AESmithingTablePattern
                || details instanceof AEStonecuttingPattern)) {
            return false;
        }

        ItemStack toInsert = pattern.copy();

        // 收集所有可用的装配矩阵（图样模块）内部库存并逐一尝试（遵循其过滤规则）
        List<MatrixInventoryTarget> inventories = findAllMatrixPatternInventories(grid);

        // 在尝试上传之前，检查装配矩阵是否已经存在相同样板（物品与NBT完全一致）
        if (matrixContainsPattern(inventories, pattern)) {
            // 直接提醒并跳过上传
            eap$notify(player, Component.translatable("extendedae_plus.upload_to_matrix.repetition"), quiet);
            return false;
        }

        // 尝试插入
        for (MatrixInventoryTarget target : inventories) {
            if (target == null || target.insertInventory() == null || target.patternInventory() == null) continue;
            ItemStack[] before = snapshotInventory(target.patternInventory());
            ItemStack remain = target.insertInventory().addItems(toInsert);
            if (remain.getCount() < pattern.getCount()) {
                // 上传成功
                eap$notify(player, Component.translatable("extendedae_plus.upload_to_matrix.success"), quiet);
                ProviderUploadUtil.recordMatrixUpload(
                        player,
                        target.pos(),
                        player.level().dimension().location().toString(),
                        target.plus(),
                        findLastChangedSlot(target.patternInventory(), before)
                );
                return true;
            }
        }

        // 所有矩阵都满了
        eap$notify(player, Component.translatable("extendedae_plus.upload_to_matrix.full"), quiet);
        return false;
    }



    private static void eap$notify(ServerPlayer player, Component msg, boolean quiet) {
        if (player == null) return;
        if (quiet) player.displayClientMessage(msg, true);
        else sendPlayerMessage(player, msg);
    }

    /**
     * 在给定 AE Grid 中收集所有已成型且在线的装配矩阵“样板核心”的用于外部插入的内部库存
     */
    public static List<MatrixInventoryTarget> findAllMatrixPatternInventories(IGrid grid) {
        List<MatrixInventoryTarget> result = new ArrayList<>();
        if (grid == null) return result;

        try {
            // 超级矩阵由主控聚合所有混合核心库存，不依赖装配矩阵上传核心。
            for (SuperAssemblerMatrixBlockEntity superMatrix : findSuperMatrices(grid)) {
                if (superMatrix == null || !superMatrix.isVisibleInTerminal() || superMatrix.getGrid() != grid) {
                    continue;
                }
                InternalInventory inventory = superMatrix.getTerminalPatternInventory();
                if (inventory != null && inventory.size() > 0) {
                    result.add(new MatrixInventoryTarget(inventory, inventory,
                            superMatrix.getBlockPos(), true));
                }
            }

            // 获取网络中所有 Pattern Tile
            Set<TileAssemblerMatrixPattern> allTiles = grid.getMachines(TileAssemblerMatrixPattern.class);
            Set<PatternCorePlusBlockEntity> myAllTiles = grid.getMachines(PatternCorePlusBlockEntity.class);

            // 用 Set 记录已经扫描过的集群，避免重复调用 clusterHasSingleUploadCore
            Set<ClusterAssemblerMatrix> scannedClusters = new HashSet<>();

            for (TileAssemblerMatrixPattern tile : allTiles) {
                if (tile == null || !tile.isFormed() || !tile.getMainNode().isActive()) continue;

                ClusterAssemblerMatrix cluster = tile.getCluster();
                if (cluster == null) continue;

                // 如果该集群已经扫描过，或者该集群含 UploadCore，则处理 tile
                if (scannedClusters.contains(cluster) || clusterHasSingleUploadCore(cluster)) {
                    scannedClusters.add(cluster); // 标记为已扫描

                    InternalInventory insertInv = tile.getExposedInventory();
                    InternalInventory patternInv = tile.getTerminalPatternInventory();
                    if (insertInv != null && patternInv != null) {
                        result.add(new MatrixInventoryTarget(insertInv, patternInv, tile.getBlockPos(), false));
                    }
                }
            }

            for (PatternCorePlusBlockEntity myTile : myAllTiles) {
                if (myTile == null || !myTile.isFormed() || !myTile.getMainNode().isActive()) continue;

                ClusterAssemblerMatrix cluster = myTile.getCluster();
                if (cluster == null) continue;

                // 如果该集群已经扫描过，或者该集群含 UploadCore，则处理 tile
                if (scannedClusters.contains(cluster) || clusterHasSingleUploadCore(cluster)) {
                    scannedClusters.add(cluster); // 标记为已扫描

                    InternalInventory insertInv = myTile.getExposedInventory();
                    InternalInventory patternInv = myTile.getTerminalPatternInventory();
                    if (insertInv != null && patternInv != null) {
                        result.add(new MatrixInventoryTarget(insertInv, patternInv, myTile.getBlockPos(), true));
                    }
                }
            }

        } catch (Throwable ignored) {}
        return result;
    }

    /**
     * AE2 按节点实际类索引机器，需遍历框架、墙等具体子类才能找到超级矩阵主控。
     */
    private static List<SuperAssemblerMatrixBlockEntity> findSuperMatrices(IGrid grid) {
        List<SuperAssemblerMatrixBlockEntity> result = new ArrayList<>();
        if (grid == null) {
            return result;
        }

        for (Class<?> machineClass : grid.getMachineClasses()) {
            if (!SuperAssemblerMatrixBlockEntity.class.isAssignableFrom(machineClass)) {
                continue;
            }
            for (Object machine : grid.getMachines(machineClass)) {
                if (machine instanceof SuperAssemblerMatrixBlockEntity superMatrix) {
                    result.add(superMatrix);
                }
            }
        }
        return result;
    }

    /**
     * 检查装配矩阵（所有已成型矩阵的样板核心）中是否已存在与给定样板完全相同的物品（含NBT）
     */
    private static boolean matrixContainsPattern(@NotNull List<MatrixInventoryTarget> inventories, @NotNull ItemStack pattern) {
        for (MatrixInventoryTarget target : inventories) {
            InternalInventory inv = target.patternInventory();
            if (inv == null) continue;
            ItemStack patternCopy = pattern.copy();
            if (patternCopy.getTag() != null) {
                patternCopy.getTag().remove("encodePlayer");
            }
            for (int i = 0; i < inv.size(); i++) {
                ItemStack s = inv.getStackInSlot(i);
                ItemStack sCopy = s.copy();
                if (sCopy.getTag() != null) {
                    sCopy.getTag().remove("encodePlayer");
                }
                if (!s.isEmpty() && ItemStack.isSameItemSameTags(sCopy, patternCopy)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 判断给定矩阵集群中是否存在“装配矩阵上传核心”。
     */
    private static boolean clusterHasSingleUploadCore(@NotNull ClusterAssemblerMatrix cluster) {
        try {
            var it = cluster.getBlockEntities();
            while (it.hasNext()) {
                if (it.next() instanceof UploadCoreBlockEntity) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /**
     * 上传成功后处理：清空编码槽，发送提示。
     */
    private static void completeUploadSuccess(ServerPlayer player,
                                              RestrictedInputSlot encodedSlot,
                                              ItemStack stack,
                                              ItemStack remain,
                                              MatrixInventoryTarget target,
                                              int slot) {
        int inserted = stack.getCount() - remain.getCount();
        if (inserted > 0) {
            stack.shrink(inserted);
            if (stack.isEmpty()) encodedSlot.set(ItemStack.EMPTY);
            sendPlayerMessage(player, Component.translatable("extendedae_plus.upload_to_matrix.success"));
            ProviderUploadUtil.recordMatrixUpload(
                    player,
                    target.pos(),
                    player.level().dimension().location().toString(),
                    target.plus(),
                    slot
            );
        }
    }

    private static ItemStack[] snapshotInventory(InternalInventory inv) {
        ItemStack[] snapshot = new ItemStack[inv.size()];
        for (int i = 0; i < inv.size(); i++) {
            snapshot[i] = inv.getStackInSlot(i).copy();
        }
        return snapshot;
    }

    private static int findLastChangedSlot(InternalInventory inv, ItemStack[] before) {
        int changedSlot = -1;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack previous = i < before.length ? before[i] : ItemStack.EMPTY;
            ItemStack current = inv.getStackInSlot(i);
            if (!ItemStack.matches(previous, current)) {
                changedSlot = i;
            }
        }
        return changedSlot;
    }

    /**
     * 当发现重复样板时返还空白样板。
     */
    private static void refundBlankPattern(ServerPlayer player, PatternEncodingTermMenu menu, int count) {
        try {
            var accessor = (PatternEncodingTermMenuAccessor) menu;
            var blankSlot = accessor.eap$getBlankPatternSlot();
            ItemStack blanks = AEItems.BLANK_PATTERN.stack(count);
            if (blankSlot != null && blankSlot.mayPlace(blanks)) {
                ItemStack remain = blankSlot.safeInsert(blanks);
                if (!remain.isEmpty() && player != null) {
                    player.getInventory().placeItemBackInInventory(remain, false);
                }
            } else if (player != null) {
                player.getInventory().placeItemBackInInventory(blanks, false);
            }
        } catch (Throwable t) {
            if (player != null) {
                player.getInventory().placeItemBackInInventory(AEItems.BLANK_PATTERN.stack(count), false);
            }
        }
    }
}
