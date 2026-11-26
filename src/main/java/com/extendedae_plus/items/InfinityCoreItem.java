package com.extendedae_plus.items;

import com.extendedae_plus.util.ModCheckUtils;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 吞噬核心物品。
 *
 * <p>实现 {@link Equipable} 并声明为头部槽位，使其与头盔一致；潜行右键可将其装备到头部，
 * 普通右键用于切换黑洞显示模式。</p>
 */
public class InfinityCoreItem extends Item implements Equipable {

    public static final String DISPLAY_MODE_TAG = "BlackHoleDisplayMode";
    public static final int MODE_BOTH = 0;
    public static final int MODE_SKY_ONLY = 1;
    public static final int MODE_HEAD_ONLY = 2;

    public InfinityCoreItem(Properties properties) {
        super(properties);
    }

    public static int getDisplayMode(ItemStack stack) {
        if (!stack.hasTag()) {
            return MODE_BOTH;
        }
        int mode = stack.getTag().getByte(DISPLAY_MODE_TAG);
        return mode >= MODE_BOTH && mode <= MODE_HEAD_ONLY ? mode : MODE_BOTH;
    }

    public static boolean rendersSky(ItemStack stack) {
        int mode = getDisplayMode(stack);
        return mode == MODE_BOTH || mode == MODE_SKY_ONLY;
    }

    public static boolean rendersHead(ItemStack stack) {
        int mode = getDisplayMode(stack);
        return mode == MODE_BOTH || mode == MODE_HEAD_ONLY;
    }

    private static String modeTranslationKey(int mode) {
        return switch (mode) {
            case MODE_SKY_ONLY -> "tooltip.extendedae_plus.infinity_core.mode.sky";
            case MODE_HEAD_ONLY -> "tooltip.extendedae_plus.infinity_core.mode.head";
            default -> "tooltip.extendedae_plus.infinity_core.mode.both";
        };
    }

    private static int cycleDisplayMode(ItemStack stack) {
        int mode = (getDisplayMode(stack) + 1) % 3;
        stack.getOrCreateTag().putByte(DISPLAY_MODE_TAG, (byte) mode);
        return mode;
    }

    private static void displayModeChanged(Player player, int mode) {
        if (!player.level().isClientSide) {
            player.displayClientMessage(Component.translatable(
                    "tooltip.extendedae_plus.infinity_core.mode.changed",
                    Component.translatable(modeTranslationKey(mode))), true);
        }
    }

    @Override
    public Rarity getRarity(ItemStack stack) {
        return Rarity.EPIC;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            return swapWithEquipmentSlot(this, level, player, hand);
        }

        int mode = cycleDisplayMode(stack);
        displayModeChanged(player, mode);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack stack, ItemStack other, Slot slot, ClickAction action,
            Player player, SlotAccess access) {
        if (action != ClickAction.SECONDARY || !other.isEmpty() || !slot.allowModification(player)) {
            return false;
        }

        int mode = cycleDisplayMode(stack);
        displayModeChanged(player, mode);
        return true;
    }

    @Override
    public EquipmentSlot getEquipmentSlot() {
        return EquipmentSlot.HEAD;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        boolean curiosLoaded = ModCheckUtils.isLoaded(ModCheckUtils.MODID_CURIOS);
        if (curiosLoaded) {
            tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.worn"));
            tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.singularity"));
            tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.night_sky"));
            tooltip.add(Component.empty());
        }
        tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.description"));
        if (curiosLoaded) {
            tooltip.add(Component.empty());
            tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.toggle"));
            tooltip.add(Component.translatable("tooltip.extendedae_plus.infinity_core.mode",
                    Component.translatable(modeTranslationKey(getDisplayMode(stack)))));
        }
    }
}
