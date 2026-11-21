package com.extendedae_plus.items;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 吞噬核心物品。
 *
 * <p>实现 {@link Equipable} 并声明为头部槽位，使其与头盔一致，可通过右键直接装备到头部；
 * 装备完成后由 {@code BlackHoleHeadRenderer} 在头顶绘制黑洞。</p>
 */
public class InfinityCoreItem extends Item implements Equipable {

    public InfinityCoreItem(Properties properties) {
        super(properties);
    }

    @Override
    public EquipmentSlot getEquipmentSlot() {
        return EquipmentSlot.HEAD;
    }

    @Override
    public void appendHoverText(ItemStack stack,
                                @NotNull TooltipContext context,
                                List<Component> tooltip,
                                @NotNull TooltipFlag tooltipFlag) {
        tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.worn"));
        tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.singularity"));
        tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.night_sky"));
        tooltip.add(Component.empty());
        tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.description"));
    }
}
