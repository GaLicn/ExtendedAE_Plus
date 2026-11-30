package com.extendedae_plus.util.smartDoubling;

import appeng.api.behaviors.GenericInternalInventory;
import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntUnaryOperator;
import java.util.function.ObjLongConsumer;

/** 根据各槽的真实可插入量分配整批输入，每个物理槽至多分给一种材料。 */
final class SlotBatchLayout implements MachineInputStorage {
    private final Slots storage;
    private final Map<? extends AEKey, Long> materials;
    private @Nullable Snapshot capacitySnapshot;
    private long capacityRequest;

    SlotBatchLayout(Slots storage, Map<? extends AEKey, Long> materials) {
        this.storage = storage;
        this.materials = materials;
    }

    interface Slots {
        int size();

        void probeSlot(int slot, AEKey[] keys, int[] limits, int[] accepted);

        int insert(int slot, AEKey key, int amount, boolean simulate);
    }

    record Placement(int slot, AEKey key, int amount) {}

    static Slots genericSlots(GenericInternalInventory inventory) {
        return new Slots() {
            @Override
            public int size() {
                return inventory.size();
            }

            @Override
            public void probeSlot(int slot, AEKey[] keys, int[] limits, int[] accepted) {
                var current = inventory.getKey(slot);
                long storedAmount = inventory.getAmount(slot);
                for (int i = 0; i < keys.length; i++) {
                    var key = keys[i];
                    if (current != null && !current.equals(key)) continue;
                    int offer = Math.clamp(inventory.getMaxAmount(key) - storedAmount, 0, limits[i]);
                    accepted[i] = probe(amount -> insert(slot, key, amount, true), offer);
                }
            }

            @Override
            public int insert(int slot, AEKey key, int amount, boolean simulate) {
                if (slot >= inventory.size()) return 0;
                return Math.clamp(inventory.insert(slot, key, amount, Actionable.ofSimulate(simulate)), 0, amount);
            }
        };
    }

    @Override
    public long maxCopies(long requested, boolean retainLayout) {
        if (requested <= 0 || materials.isEmpty()) {
            return 0;
        }
        var snapshot = new Snapshot(storage, materials, requested, retainLayout);
        capacitySnapshot = retainLayout ? snapshot : null;
        capacityRequest = requested;
        long high = snapshot.upperBound(requested);
        if (high == 0 || materials.size() == 1 || snapshot.findSolution(high)) {
            return high;
        }
        long low = 0;
        while (high - low > 1) {
            long middle = low + (high - low) / 2;
            if (snapshot.findSolution(middle)) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low;
    }

    @Override
    public Dispatch plan(long copies, BooleanSupplier targetPresent) {
        var snapshot = capacitySnapshot;
        if (snapshot != null && copies <= capacityRequest) {
            var placements = placements(snapshot, copies);
            if (placements != null) {
                return remainder -> commit(storage, placements, targetPresent, remainder);
            }
        }
        if (!targetPresent.getAsBoolean()) return Dispatch.REJECTED;
        var placements = placements(copies);
        return placements == null ? Dispatch.REJECTED : remainder -> commit(storage, placements, targetPresent, remainder);
    }

    @Nullable List<Placement> placements(long copies) {
        return materials.isEmpty() ? null : placements(new Snapshot(storage, materials, copies, true), copies);
    }

    private @Nullable List<Placement> placements(Snapshot snapshot, long copies) {
        if (snapshot.upperBound(copies) < copies) return null;
        var placements = new ArrayList<Placement>();
        if (!snapshot.allocate(copies, placements)) return null;
        for (var placement : placements) {
            if (storage.insert(placement.slot, placement.key, placement.amount, true) != placement.amount) return null;
        }
        return placements;
    }

    static void commit(Slots storage, List<Placement> placements, BooleanSupplier targetPresent,
            ObjLongConsumer<AEKey> remainder) {
        for (var placement : placements) {
            int inserted = targetPresent.getAsBoolean() ? storage.insert(placement.slot, placement.key, placement.amount, false) : 0;
            if (inserted < placement.amount) remainder.accept(placement.key, placement.amount - inserted);
        }
    }

    /** 部分机器整笔拒绝超出单次上限的请求，先以单个单位核对权限，再查找可接收量。 */
    static int probe(IntUnaryOperator simulate, int amount) {
        if (amount <= 0) return 0;
        int inserted = simulate.applyAsInt(amount);
        if (inserted > 0 || amount == 1) {
            return inserted;
        }
        if (simulate.applyAsInt(1) == 0) {
            return 0;
        }
        int low = 1;
        int high = amount;
        while (high - low > 1) {
            int middle = low + (high - low) / 2;
            int result = simulate.applyAsInt(middle);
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

    private record Slot(int index, int[] capacities, int alternatives) {}

    private static final class Snapshot {
        private static final int MAX_SEARCH_SLOTS = 18;
        private static final int MAX_SEARCH_NODES = 4096;

        private final AEKey[] keys;
        private final long[] units;
        private final long[] capacity;
        private final long[] dedicatedCapacity;
        private final boolean retainLayout;
        private final List<Slot> slots = new ArrayList<>();
        private int sharedStart;
        private boolean uniformShared;
        private long[] sharedCapacity;
        private int[] sharedMaximum;
        private long totalCapacity;
        private long totalUnits;
        private long solvedCopies;
        private @Nullable List<Placement> sharedSolution;

        Snapshot(Slots storage, Map<? extends AEKey, Long> materials, long requested, boolean retainLayout) {
            this.retainLayout = retainLayout;
            keys = materials.keySet().toArray(AEKey[]::new);
            units = new long[keys.length];
            capacity = new long[keys.length];
            dedicatedCapacity = new long[keys.length];
            int[] probeLimits = new int[keys.length];
            for (int i = 0; i < keys.length; i++) {
                units[i] = materials.get(keys[i]);
                if (units[i] <= 0) {
                    return;
                }
                totalUnits += Math.min(units[i], Long.MAX_VALUE - totalUnits);
                probeLimits[i] = units[i] > Integer.MAX_VALUE / requested
                        ? Integer.MAX_VALUE : (int) (units[i] * requested);
            }
            boolean singleMaterial = keys.length == 1;
            long singleRequest = Long.MAX_VALUE;
            if (singleMaterial && units[0] <= Long.MAX_VALUE / requested) {
                singleRequest = units[0] * requested;
            }
            int count = storage.size();
            long nextCheck = 16;
            int[] capacities = null;
            for (int index = 0; index < count; index++) {
                if (capacities == null) capacities = new int[keys.length];
                storage.probeSlot(index, keys, probeLimits, capacities);
                int alternatives = 0;
                int maximum = 0;
                int lastKey = 0;
                for (int i = 0; i < keys.length; i++) {
                    int accepted = capacities[i];
                    if (accepted > 0) {
                        capacity[i] += accepted;
                        maximum = Math.max(maximum, accepted);
                        alternatives++;
                        lastKey = i;
                    }
                }
                // 没有可插入容量的槽位无需保留探测数组。
                if (alternatives == 0) continue;
                if (alternatives == 1) dedicatedCapacity[lastKey] += maximum;
                slots.add(new Slot(index, capacities, alternatives));
                capacities = null;
                totalCapacity += maximum;
                if (singleMaterial) {
                    if (capacity[0] >= singleRequest) break;
                } else if (slots.size() == nextCheck) {
                    if (upperBound(requested) == requested) {
                        sortSlots();
                        if (findSolution(requested)) return;
                    }
                    nextCheck *= 2;
                }
            }
            if (singleMaterial) {
                sharedStart = slots.size();
            } else if (!slots.isEmpty()) {
                sortSlots();
            }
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

        boolean findSolution(long copies) {
            if (solvedCopies == copies) return true;
            long[] remaining = new long[keys.length];
            for (int i = 0; i < keys.length; i++) {
                remaining[i] = Math.max(0, units[i] * copies - dedicatedCapacity[i]);
            }
            List<Placement> shared = retainLayout && !uniformShared && !complete(remaining) ? new ArrayList<>() : null;
            if (!allocateShared(remaining, shared)) return false;
            solvedCopies = copies;
            sharedSolution = shared;
            return true;
        }

        boolean allocate(long copies, List<Placement> output) {
            long[] remaining = new long[keys.length];
            for (int i = 0; i < keys.length; i++) {
                remaining[i] = units[i] * copies;
            }
            for (int i = 0; i < sharedStart; i++) {
                assignFirst(slots.get(i), remaining, output);
            }
            if (solvedCopies == copies && sharedSolution != null) {
                output.addAll(sharedSolution);
                return true;
            }
            return allocateShared(remaining, output);
        }

        private boolean allocateShared(long[] remaining, @Nullable List<Placement> output) {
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
