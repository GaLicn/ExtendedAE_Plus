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
        try {
            var resolved = CuriosApi.getCuriosInventory(player).resolve();
            if (resolved.isEmpty()) {
                return ItemStack.EMPTY;
            }
            for (var stacksHandler : resolved.get().getCurios().values()) {
                if (stacksHandler == null) {
                    continue;
                }
                var stacks = stacksHandler.getStacks();
                for (int slot = 0; slot < stacks.getSlots(); slot++) {
                    ItemStack stack = stacks.getStackInSlot(slot);
                    if (stack.getItem() instanceof InfinityCoreItem) {
                        return stack;
                    }
                }
            }
        } catch (LinkageError | RuntimeException ignored) {
            // Curios API 在版本不匹配或容器初始化失败时不可用，渲染逻辑按未装备处理。
        }
        return ItemStack.EMPTY;
    }
}
