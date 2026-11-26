package com.extendedae_plus.content.matrix.supermatrix;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ICraftingInventory;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.util.crafting.StrictMolecularAssemblerPattern;
import com.extendedae_plus.util.smartDoubling.AdaptiveBatchPreparation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;

/** 在 CPU 已取出第一份材料后，以同一格工具的实际配方返还结算一批装配。 */
public final class MatrixToolBatch {
    private final StrictMolecularAssemblerPattern pattern;
    private final KeyCounter[] firstInputs;
    private final ICraftingInventory inventory;
    private final KeyCounter outputs;
    private final KeyCounter remainders;
    private final Map<IPatternDetails, Long> tasks;
    private final @Nullable AEKey finalOutput;
    private final int toolSlot;
    private final int limit;
    private int acceptedCrafts = 1;

    private MatrixToolBatch(StrictMolecularAssemblerPattern pattern, KeyCounter[] firstInputs,
            ICraftingInventory inventory, KeyCounter outputs, KeyCounter remainders,
            Map<IPatternDetails, Long> tasks, @Nullable AEKey finalOutput, int toolSlot, int limit) {
        this.pattern = pattern;
        this.firstInputs = firstInputs;
        this.inventory = inventory;
        this.outputs = outputs;
        this.remainders = remainders;
        this.tasks = tasks;
        this.finalOutput = finalOutput;
        this.toolSlot = toolSlot;
        this.limit = limit;
    }

    public static <T> @Nullable MatrixToolBatch offer(StrictMolecularAssemblerPattern pattern, KeyCounter[] inputs,
            ICraftingInventory inventory, KeyCounter outputs, KeyCounter remainders, long remainingCrafts,
            Map<IPatternDetails, T> tasks, ToLongFunction<T> remaining, @Nullable AEKey finalOutput) {
        // 同一 CPU 向多个供应器发配时复用计数器，上一份工具的键可能仍以零数量保留。
        outputs.removeZeros();
        remainders.removeZeros();
        if (remainingCrafts <= 1 || outputs.size() != 1 || !(outputs.getFirstKey() instanceof AEItemKey product)
                || outputs.get(product) <= 0 || remainders.size() != 1
                || !(remainders.getFirstKey() instanceof AEItemKey tool) || remainders.get(tool) != 1) {
            return null;
        }
        int slot = pattern.getReusableToolSlot(tool);
        if (slot < 0) return null;
        long representable = Math.min(remainingCrafts, Long.MAX_VALUE / outputs.get(product));
        int limit = (int) Math.min(representable, pattern.getToolBatchLimit());
        int configuredLimit = ModConfigs.SMART_SCALING_MAX_MULTIPLIER.get();
        if (configuredLimit > 0) limit = Math.min(limit, configuredLimit);
        if (limit < 2) return null;
        Map<IPatternDetails, Long> taskCrafts = Map.of();
        if (tasks.size() > 1) {
            taskCrafts = new LinkedHashMap<>();
            for (var task : tasks.entrySet()) {
                taskCrafts.put(task.getKey(), remaining.applyAsLong(task.getValue()));
            }
        }
        return new MatrixToolBatch(pattern, inputs, inventory, outputs, remainders, taskCrafts, finalOutput, slot, limit);
    }

    int acceptedCrafts() {
        return this.acceptedCrafts;
    }

    record Delivery(int crafts, GenericStack product, @Nullable GenericStack tool) {}

    @Nullable Delivery take(IPatternDetails offeredPattern, KeyCounter[] holder, Level level, int parallelBudget) {
        if (offeredPattern != this.pattern || holder != this.firstInputs || parallelBudget < 2) return null;
        var grid = new ItemStack[9];
        if (!SuperAssemblerMatrixCluster.fillCraftingGrid(this.pattern,
                SuperAssemblerMatrixCluster.copyCounters(holder), grid)) return null;
        var tool = AEItemKey.of(grid[this.toolSlot]);
        if (tool == null || !grid[this.toolSlot].isDamageableItem()
                || !this.pattern.isItemValid(this.toolSlot, tool, level)) return null;

        Map<AEKey, Long> materials = new HashMap<>();
        for (var counter : holder) {
            for (var entry : counter) {
                if (entry.getLongValue() == 0) continue;
                if (!(entry.getKey() instanceof AEItemKey) || entry.getLongValue() < 0
                        || entry.getLongValue() > grid.length) return null;
                materials.merge(entry.getKey(), entry.getLongValue(), Math::addExact);
            }
        }
        if (!materials.remove(tool, 1L) || materials.containsKey(this.outputs.getFirstKey())
                || tool.equals(this.outputs.getFirstKey())) return null;
        int crafts = (int) AdaptiveBatchPreparation.availableCrafts(this.pattern, Math.min(this.limit, parallelBudget),
                materials, this.tasks, this.inventory, level);
        if (crafts < 2) return null;

        Set<AEKey> requiredTools = new HashSet<>();
        if (this.finalOutput != null) requiredTools.add(this.finalOutput);
        for (var task : this.tasks.entrySet()) {
            if (task.getKey() == this.pattern || task.getValue() <= 0) continue;
            for (var input : task.getKey().getInputs()) {
                if (input == null) continue;
                var candidates = input.getPossibleInputs();
                if (candidates == null) continue;
                for (var candidate : candidates) {
                    // 其他任务指定的磨损状态须先返还，避免批内连续使用越过该状态。
                    if (candidate != null && candidate.what() instanceof AEItemKey item && item.getItem() == tool.getItem()) {
                        requiredTools.add(item);
                    }
                }
            }
        }

        var delivery = this.evaluate(grid, level, crafts, requiredTools);
        if (delivery == null) return null;
        if (delivery.crafts() > 1 && !AdaptiveBatchPreparation.reserveAdditionalInputs(
                this.inventory, materials, delivery.crafts() - 1L)) return null;
        for (var counter : holder) counter.clear();
        this.outputs.set(delivery.product().what(), delivery.product().amount());
        this.remainders.clear();
        if (delivery.tool() != null) this.remainders.add(delivery.tool().what(), 1);
        this.acceptedCrafts = delivery.crafts();
        return delivery;
    }

    private @Nullable Delivery evaluate(ItemStack[] grid, Level level, int limit, Set<AEKey> requiredTools) {
        var product = this.outputs.getFirstKey();
        long perCraft = this.outputs.get(product);
        var originalTool = grid[this.toolSlot].getItem();
        GenericStack lastTool = null;
        int count = 0;
        while (count < limit) {
            var positioned = SuperAssemblerMatrixCluster.createPositionedCraftingInput(grid);
            var input = positioned.input();
            // 配方余料按裁剪后的网格编号，样板校验仍使用编码九宫格内的原始格位。
            int toolIndex = (this.toolSlot / 3 - positioned.top()) * input.width()
                    + this.toolSlot % 3 - positioned.left();
            var result = GenericStack.fromItemStack(this.pattern.assemble(input, level));
            if (result == null || !product.equals(result.what()) || result.amount() != perCraft) break;
            var remaining = this.pattern.getRemainingItems(input);
            if (remaining.size() != input.size()) break;
            boolean extraRemainder = false;
            for (int slot = 0; slot < remaining.size(); slot++) {
                if (slot != toolIndex && !remaining.get(slot).isEmpty()) extraRemainder = true;
            }
            var next = remaining.get(toolIndex);
            if (extraRemainder || !next.isEmpty() && (!next.is(originalTool) || next.getCount() != 1)) break;
            count++;
            var nextKey = AEItemKey.of(next);
            lastTool = nextKey == null ? null : new GenericStack(nextKey, 1);
            if (nextKey == null || count == limit || requiredTools.contains(nextKey)
                    || !this.pattern.isItemValid(this.toolSlot, nextKey, level)) break;
            grid[this.toolSlot] = next.copy();
        }
        return count == 0 ? null : new Delivery(count, new GenericStack(product, Math.multiplyExact(perCraft, count)), lastTool);
    }
}
