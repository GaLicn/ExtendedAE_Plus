package com.extendedae_plus.items;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 吞噬核心物品。
 */
public class InfinityCoreItem extends Item {
    public InfinityCoreItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack,
                                @NotNull TooltipContext context,
                                List<Component> tooltip,
                                @NotNull TooltipFlag tooltipFlag) {
        tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.description"));
    }
}
