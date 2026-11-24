package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.ObjLongConsumer;

/** 从同一份库存快照为整批材料分配物品槽。每个槽在本批中只接收一种物品。 */
public final class ItemBatchLayout {
    private final List<Placement> placements;

    private ItemBatchLayout(List<Placement> placements) {
        this.placements = placements;
    }

    public static long maxCopies(IItemHandler handler, Map<AEItemKey, Long> perCraft, long requested) {
        if (requested <= 0 || perCraft.isEmpty()) {
            return 0;
        }
        var snapshot = new Snapshot(handler, perCraft, requested);
        long high = snapshot.upperBound(requested);
        if (high == 0 || snapshot.allocate(high, null)) {
            return high;
        }
        long low = 0;
        while (high - low > 1) {
            long middle = low + (high - low) / 2;
            if (snapshot.allocate(middle, null)) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low;
    }

    public static @Nullable ItemBatchLayout plan(IItemHandler handler, Map<AEItemKey, Long> totals) {
        if (totals.isEmpty()) {
            return null;
        }
        var snapshot = new Snapshot(handler, totals, 1);
        var placements = new ArrayList<Placement>();
        if (snapshot.upperBound(1) == 0 || !snapshot.allocate(1, placements)) {
            return null;
        }
        for (var placement : placements) {
            if (accepted(handler, placement.slot, placement.key, placement.amount, true) != placement.amount) {
                return null;
            }
        }
        return new ItemBatchLayout(placements);
    }

    public void commit(IItemHandler handler, ObjLongConsumer<AEKey> remainder) {
        for (var placement : placements) {
            int inserted = accepted(handler, placement.slot, placement.key, placement.amount, false);
            if (inserted < placement.amount) {
                remainder.accept(placement.key, placement.amount - inserted);
            }
        }
    }

    private static int accepted(IItemHandler handler, int slot, AEItemKey key, int amount, boolean simulate) {
        if (slot >= handler.getSlots()) {
            return 0;
        }
        ItemStack rest = handler.insertItem(slot, key.toStack(amount), simulate);
        return amount - Math.clamp(rest.getCount(), 0, amount);
    }

    private static int probe(IItemHandler handler, int slot, AEItemKey key, int amount) {
        int inserted = accepted(handler, slot, key, amount, true);
        if (inserted > 0 || amount == 1) {
            return inserted;
        }
        // 部分库存整笔拒绝超出单次限额的请求。先以单件确认输入权限，再查找可接受的数量。
        if (accepted(handler, slot, key, 1, true) == 0) {
            return 0;
        }
        int low = 1;
        int high = amount;
        while (high - low > 1) {
            int middle = low + (high - low) / 2;
            int result = accepted(handler, slot, key, middle, true);
            if (result == middle) {
                low = middle;
            } else if (result == 0) {
                high = middle;
            } else {
                return Math.max(low, result);
            }
        }
        return low;
    }

    private record Placement(int slot, AEItemKey key, int amount) {}

    private record Slot(int index, int[] capacities, int alternatives) {}

    private static final class Snapshot {
        private static final int MAX_SEARCH_SLOTS = 18;
        private static final int MAX_SEARCH_NODES = 4096;

        private final AEItemKey[] keys;
        private final long[] units;
        private final long[] capacity;
        private final List<Slot> slots = new ArrayList<>();
        private int sharedStart;
        private boolean uniformShared;
        private long[] sharedCapacity;
        private int[] sharedMaximum;
        private long totalCapacity;
        private long totalUnits;

        Snapshot(IItemHandler handler, Map<AEItemKey, Long> materials, long requested) {
            keys = materials.keySet().toArray(AEItemKey[]::new);
            units = new long[keys.length];
            capacity = new long[keys.length];
            int[] probeLimits = new int[keys.length];
            ItemStack[] samples = new ItemStack[keys.length];
            for (int i = 0; i < keys.length; i++) {
                units[i] = materials.get(keys[i]);
                if (units[i] <= 0) {
                    return;
                }
                totalUnits += Math.min(units[i], Long.MAX_VALUE - totalUnits);
                samples[i] = keys[i].toStack();
                probeLimits[i] = units[i] > Integer.MAX_VALUE / requested
                        ? Integer.MAX_VALUE : (int) (units[i] * requested);
            }
            int count = handler.getSlots();
            long nextCheck = 16;
            for (int index = 0; index < count; index++) {
                ItemStack current = handler.getStackInSlot(index);
                int free = handler.getSlotLimit(index) - current.getCount();
                if (free <= 0) {
                    continue;
                }
                int[] capacities = new int[keys.length];
                int alternatives = 0;
                int maximum = 0;
                for (int i = 0; i < keys.length; i++) {
                    if ((!current.isEmpty() && !keys[i].matches(current))
                            || !handler.isItemValid(index, samples[i])) {
                        continue;
                    }
                    // 槽位声明的容量仅限定探测范围，插入模拟负责核对组件、输入面和真实堆叠限制。
                    int accepted = probe(handler, index, keys[i], Math.min(free, probeLimits[i]));
                    if (accepted > 0) {
                        capacities[i] = accepted;
                        capacity[i] += accepted;
                        maximum = Math.max(maximum, accepted);
                        alternatives++;
                    }
                }
                if (alternatives > 0) {
                    slots.add(new Slot(index, capacities, alternatives));
                    totalCapacity += maximum;
                }
                if (slots.size() == nextCheck) {
                    sortSlots();
                    if (upperBound(requested) == requested && allocate(requested, null)) {
                        return;
                    }
                    nextCheck *= 2;
                }
            }
            sortSlots();
        }

        private void sortSlots() {
            slots.sort(Comparator.comparingInt(Slot::alternatives));
            sharedStart = 0;
            while (sharedStart < slots.size() && slots.get(sharedStart).alternatives == 1) {
                sharedStart++;
            }
            uniformShared = true;
            sharedCapacity = new long[keys.length];
            sharedMaximum = new int[keys.length];
            for (int i = sharedStart; i < slots.size(); i++) {
                int[] capacities = slots.get(i).capacities;
                if (uniformShared && !Arrays.equals(slots.get(sharedStart).capacities, capacities)) {
                    uniformShared = false;
                }
                for (int k = 0; k < keys.length; k++) {
                    sharedCapacity[k] += capacities[k];
                    sharedMaximum[k] = Math.max(sharedMaximum[k], capacities[k]);
                }
            }
        }

        long upperBound(long requested) {
            long result = requested;
            for (int i = 0; i < keys.length; i++) {
                if (units[i] <= 0) {
                    return 0;
                }
                result = Math.min(result, capacity[i] / units[i]);
            }
            return totalUnits == 0 ? 0 : Math.min(result, totalCapacity / totalUnits);
        }

        boolean allocate(long copies, @Nullable List<Placement> output) {
            long[] remaining = new long[keys.length];
            for (int i = 0; i < keys.length; i++) {
                remaining[i] = units[i] * copies;
            }
            for (int i = 0; i < sharedStart; i++) {
                assignFirst(slots.get(i), remaining, output);
            }
            if (complete(remaining)) {
                return true;
            }
            if (sharedStart == slots.size()) {
                return false;
            }
            if (uniformShared) {
                // 相同规格的共享槽可直接按每种剩余材料所需的槽数求和，普通箱子不需要搜索槽位排列。
                long neededSlots = 0;
                int[] sizes = slots.get(sharedStart).capacities;
                for (int i = 0; i < keys.length; i++) {
                    if (remaining[i] > 0) {
                        if (sizes[i] == 0) {
                            return false;
                        }
                        neededSlots += 1 + (remaining[i] - 1) / sizes[i];
                    }
                }
                if (neededSlots > slots.size() - sharedStart) {
                    return false;
                }
                if (output == null) {
                    return true;
                }
            }
            long[] greedy = uniformShared ? remaining : remaining.clone();
            int fixedPlacements = output == null ? 0 : output.size();
            int[] order = uniformShared ? null : materialOrder(remaining);
            for (int i = sharedStart; i < slots.size(); i++) {
                Slot slot = slots.get(i);
                if (order == null) {
                    assignFirst(slot, greedy, output);
                } else {
                    for (int key : order) {
                        if (assign(slot, key, greedy, output)) {
                            break;
                        }
                    }
                }
                if (complete(greedy)) {
                    return true;
                }
            }
            if (output != null) {
                output.subList(fixedPlacements, output.size()).clear();
            }
            if (matchSingleSlots(remaining, output)) {
                return true;
            }
            // 专用槽的分配不存在争用。只对规模有限的共享槽尝试其他排列，以限制复杂过滤库存的单次开销。
            return slots.size() - sharedStart <= MAX_SEARCH_SLOTS
                    && search(sharedStart, remaining, output, new int[]{MAX_SEARCH_NODES});
        }

        private int[] materialOrder(long[] remaining) {
            // 剩余容量越接近实际需求，对可用槽的依赖越高。优先处理这些材料，避免通用材料占用唯一入口。
            int[] order = new int[keys.length];
            double[] spareSlots = new double[keys.length];
            for (int i = 0; i < keys.length; i++) {
                spareSlots[i] = remaining[i] == 0 || sharedMaximum[i] == 0 ? Double.MAX_VALUE
                        : (double) (sharedCapacity[i] - remaining[i]) / sharedMaximum[i];
                int index = i;
                while (index > 0 && spareSlots[order[index - 1]] > spareSlots[i]) {
                    order[index] = order[index - 1];
                    index--;
                }
                order[index] = i;
            }
            return order;
        }

        private void assignFirst(Slot slot, long[] remaining, @Nullable List<Placement> output) {
            for (int i = 0; i < keys.length; i++) {
                if (assign(slot, i, remaining, output)) {
                    return;
                }
            }
        }

        private boolean assign(Slot slot, int key, long[] remaining, @Nullable List<Placement> output) {
            int amount = (int) Math.min(remaining[key], slot.capacities[key]);
            if (amount == 0) {
                return false;
            }
            remaining[key] -= amount;
            if (output != null) {
                output.add(new Placement(slot.index, keys[key], amount));
            }
            return true;
        }

        private boolean matchSingleSlots(long[] remaining, @Nullable List<Placement> output) {
            // 每种剩余材料均可放入单槽时，二分图匹配允许重新分配已占用的共享槽。
            for (int key = 0; key < keys.length; key++) {
                if (remaining[key] > sharedMaximum[key]) {
                    return false;
                }
            }
            int[] owners = new int[slots.size() - sharedStart];
            int[] visited = new int[owners.length];
            Arrays.fill(owners, -1);
            for (int key = 0; key < keys.length; key++) {
                if (remaining[key] > 0 && !match(key, key + 1, owners, visited, remaining)) {
                    return false;
                }
            }
            if (output != null) {
                for (int i = 0; i < owners.length; i++) {
                    int key = owners[i];
                    if (key != -1) {
                        output.add(new Placement(slots.get(sharedStart + i).index, keys[key], (int) remaining[key]));
                    }
                }
            }
            return true;
        }

        private boolean match(int key, int visit, int[] owners, int[] visited, long[] remaining) {
            for (int i = 0; i < owners.length; i++) {
                if (visited[i] == visit || slots.get(sharedStart + i).capacities[key] < remaining[key]) {
                    continue;
                }
                visited[i] = visit;
                if (owners[i] == -1 || match(owners[i], visit, owners, visited, remaining)) {
                    owners[i] = key;
                    return true;
                }
            }
            return false;
        }

        private boolean search(int index, long[] remaining, @Nullable List<Placement> output, int[] budget) {
            if (complete(remaining)) {
                return true;
            }
            if (index == slots.size() || budget[0]-- <= 0) {
                return false;
            }
            Slot slot = slots.get(index);
            boolean usable = false;
            for (int i = 0; i < keys.length; i++) {
                int amount = (int) Math.min(remaining[i], slot.capacities[i]);
                if (amount == 0) {
                    continue;
                }
                usable = true;
                remaining[i] -= amount;
                if (search(index + 1, remaining, output, budget)) {
                    if (output != null) {
                        output.add(new Placement(slot.index, keys[i], amount));
                    }
                    return true;
                }
                remaining[i] += amount;
            }
            return !usable && search(index + 1, remaining, output, budget);
        }

        private static boolean complete(long[] remaining) {
            for (long amount : remaining) {
                if (amount > 0) {
                    return false;
                }
            }
            return true;
        }
    }
}
