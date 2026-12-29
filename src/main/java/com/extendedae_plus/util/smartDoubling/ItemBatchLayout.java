package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.function.ObjLongConsumer;

/** 按机器公开的物品槽规划与写入一批输入。 */
public final class ItemBatchLayout {
    private final List<SlotBatchLayout.Placement> placements;

    private ItemBatchLayout(List<SlotBatchLayout.Placement> placements) {
        this.placements = placements;
    }

    public static long maxCopies(IItemHandler handler, Map<AEItemKey, Long> perCraft, long requested) {
        return new SlotBatchLayout(slots(handler), perCraft).maxCopies(requested, false);
    }

    public static @Nullable ItemBatchLayout plan(IItemHandler handler, Map<AEItemKey, Long> totals) {
        var placements = new SlotBatchLayout(slots(handler), totals).placements(1);
        return placements == null ? null : new ItemBatchLayout(placements);
    }

    public void commit(IItemHandler handler, ObjLongConsumer<AEKey> remainder) {
        SlotBatchLayout.commit(slots(handler), placements, () -> true, remainder);
    }

    static SlotBatchLayout.Slots slots(IItemHandler handler) {
        return new SlotBatchLayout.Slots() {
            @Override
            public int size() {
                return handler.getSlots();
            }

            @Override
            public void probeSlot(int slot, AEKey[] keys, long[] limits, long[] accepted) {
                ItemStack current = handler.getStackInSlot(slot);
                int free = handler.getSlotLimit(slot) - current.getCount();
                if (free <= 0) return;
                for (int i = 0; i < keys.length; i++) {
                    var item = (AEItemKey) keys[i];
                    if ((!current.isEmpty() && !item.matches(current)) || !handler.isItemValid(slot, item.toStack())) continue;
                    accepted[i] = SlotBatchLayout.probe(amount -> insert(slot, item, amount, true), Math.min(free, limits[i]));
                }
            }

            @Override
            public long insert(int slot, AEKey key, long amount, boolean simulate) {
                if (slot >= handler.getSlots()) return 0;
                ItemStack rest = handler.insertItem(slot, ((AEItemKey) key).toStack(Math.toIntExact(amount)), simulate);
                return amount - Math.min(amount, Math.max(0, rest.getCount()));
            }
        };
    }
}
