package com.extendedae_plus.util.uploadPattern;

import com.extendedae_plus.util.ExtendedAELogger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** 将样板退款交付给玩家，并按交付结果更新编码槽。 */
public final class PatternUploadRefund {
    private PatternUploadRefund() {
    }

    /**
     * 返还等量替换物。交付受阻时，空出的编码槽可保留一张替换物；
     * 其余情况下仅扣除已退款的样板。
     */
    public static boolean settle(@Nullable ServerPlayer player, Slot encodedSlot, @Nullable Slot blankSlot,
            ItemStack source, ItemStack replacement) {
        int count = replacement.getCount();
        ItemStack unreturned = deliver(player, blankSlot, replacement);
        if (count == source.getCount() && unreturned.getCount() == 1) {
            encodedSlot.set(unreturned);
            return true;
        }
        int delivered = count - unreturned.getCount();
        if (delivered > 0) {
            encodedSlot.set(source.copyWithCount(source.getCount() - delivered));
        }
        return unreturned.isEmpty();
    }

    private static ItemStack deliver(@Nullable ServerPlayer player, @Nullable Slot blankSlot, ItemStack replacement) {
        ItemStack remaining = replacement.copy();
        try {
            if (blankSlot != null && blankSlot.mayPlace(remaining)) {
                remaining = blankSlot.safeInsert(remaining);
            }
            if (player == null || remaining.isEmpty()) return remaining;

            var inventory = player.getInventory();
            while (!remaining.isEmpty()) {
                int slot = inventory.getSlotWithRemainingSpace(remaining);
                if (slot < 0) slot = inventory.getFreeSlot();
                if (slot < 0) break;
                int available = Math.min(remaining.getMaxStackSize(), inventory.getMaxStackSize())
                        - inventory.getItem(slot).getCount();
                if (available <= 0) break;
                int count = Math.min(available, remaining.getCount());
                ItemStack toInsert = remaining.copyWithCount(count);
                inventory.add(slot, toInsert);
                int added = count - toInsert.getCount();
                if (added <= 0) break;
                remaining.shrink(added);
            }
            if (!remaining.isEmpty()) {
                var dropped = player.drop(remaining.copy(), false);
                if (dropped != null && dropped.isAddedToLevel()) return ItemStack.EMPTY;
            }
        } catch (RuntimeException failure) {
            ExtendedAELogger.LOGGER.warn("样板退款交付异常，按已交付数量结算", failure);
            return remaining;
        }
        return remaining;
    }
}
