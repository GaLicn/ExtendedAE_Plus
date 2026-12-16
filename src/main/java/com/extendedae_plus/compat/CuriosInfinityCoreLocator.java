package com.extendedae_plus.compat;

import com.extendedae_plus.items.InfinityCoreItem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;

/** 在 Curios 物品容器中查找玩家装备的吞噬核心。 */
public final class CuriosInfinityCoreLocator {

    private CuriosInfinityCoreLocator() {
    }

    public static ItemStack find(Player player) {
        var inventory = CuriosApi.getCuriosInventory(player);
        if (inventory.isEmpty()) {
            return ItemStack.EMPTY;
        }
        for (var handler : inventory.get().getCurios().values()) {
            if (handler == null) {
                continue;
            }
            var stacks = handler.getStacks();
            for (int slot = 0; slot < stacks.getSlots(); slot++) {
                ItemStack stack = stacks.getStackInSlot(slot);
                if (stack.getItem() instanceof InfinityCoreItem) {
                    return stack;
                }
            }
        }
        return ItemStack.EMPTY;
    }
}
