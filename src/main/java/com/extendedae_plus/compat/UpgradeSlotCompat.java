package com.extendedae_plus.compat;

import appeng.api.parts.IPart;
import appeng.api.upgrades.Upgrades;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.util.ModCheckUtils;
import com.glodblock.github.extendedae.common.parts.PartExPatternProvider;
import com.glodblock.github.extendedae.common.tileentities.TileExPatternProvider;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

/**
 * 升级卡槽兼容性管理类
 * 统一管理：
 * 1. 是否由我们自己提供升级槽
 * 2. appflux存在时是否复用其升级槽
 */
public final class UpgradeSlotCompat {
    private static final int BASE_PATTERN_PROVIDER_UPGRADE_SLOTS = 2;
    private static final int EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS = 3;
    private static final int EXTENDED_PATTERN_PROVIDER_BASE_PAGES = 1;
    private static final int EXTENDED_PATTERN_PROVIDER_SLOTS_PER_PAGE = 36;

    private UpgradeSlotCompat() {
    }

    /**
     * 检测 Applied Flux 模组是否存在
     */
    public static boolean isAppfluxPresent() {
        return ModCheckUtils.isAppfluxLoading();
    }

    /**
     * 是否由我们自己提供升级槽实现。
     */
    public static boolean usesDedicatedUpgradeSlots() {
        return !isAppfluxPresent();
    }

    /**
     * 是否应当复用 appflux 注入到 PatternProviderLogic 上的升级槽。
     */
    public static boolean usesAppfluxUpgradeSlots() {
        return isAppfluxPresent();
    }

    /**
     * 检测是否应该启用我们的升级卡槽功能
     */
    public static boolean shouldEnableUpgradeSlots() {
        return usesDedicatedUpgradeSlots();
    }

    /**
     * 是否需要持久化和管理我们本地创建的升级槽。
     */
    public static boolean shouldManageLocalUpgradeInventory() {
        return usesDedicatedUpgradeSlots();
    }

    /**
     * 频道卡是我们独有的功能，即使 appflux 存在也应该启用。
     */
    public static boolean shouldEnableChannelCard() {
        return true;
    }

    /**
     * appflux 存在时，我们仍然需要监听其升级槽变化来驱动额外的兼容逻辑。
     */
    public static boolean shouldListenToAppfluxUpgrades() {
        return usesAppfluxUpgradeSlots();
    }

    /**
     * 客户端界面是否需要显示升级面板。
     */
    public static boolean shouldAddUpgradePanelToScreen() {
        return usesDedicatedUpgradeSlots();
    }

    /** 以 AE2 的升级卡注册为准，避免为复用相同逻辑的未适配机器分配升级槽。 */
    public static boolean supportsChannelCard(Item machine) {
        return Upgrades.getMaxInstallable(ModItems.CHANNEL_CARD.get(), machine) > 0;
    }

    /** 升级卡支持按宿主物品判定，终端图标可能沿用父类定义。 */
    public static Item getMachineItem(Object host) {
        if (host instanceof IPart part) {
            return part.getPartItem().asItem();
        }
        if (host instanceof BlockEntity blockEntity) {
            return blockEntity.getBlockState().getBlock().asItem();
        }
        return Items.AIR;
    }

    /** 保留旧版位于现有升级槽范围之外的物品数据，用于拆除机器时返还。 */
    public static ListTag readOverflowUpgrades(CompoundTag data, String name, int activeSlots) {
        var overflow = new ListTag();
        for (var entry : data.getList(name, Tag.TAG_COMPOUND)) {
            if (((CompoundTag) entry).getInt("Slot") >= activeSlots) {
                overflow.add(entry.copy());
            }
        }
        return overflow;
    }

    public static void writeOverflowUpgrades(CompoundTag data, String name, int activeSlots, ListTag overflow) {
        if (activeSlots == 0) {
            data.remove(name);
        }
        if (overflow.isEmpty()) {
            return;
        }

        var upgrades = data.getList(name, Tag.TAG_COMPOUND);
        // 覆盖本次保存涉及的越界槽数据，避免重用 NBT 时追加相同物品。
        upgrades.removeIf(entry -> ((CompoundTag) entry).getInt("Slot") >= activeSlots);
        upgrades.addAll(overflow.copy());
        data.put(name, upgrades);
    }

    public static void addOverflowUpgradeDrops(ListTag overflow, List<ItemStack> drops, HolderLookup.Provider registries) {
        for (var entry : overflow) {
            var stack = ItemStack.parseOptional(registries, (CompoundTag) entry);
            if (!stack.isEmpty()) {
                drops.add(stack);
            }
        }
    }

    public static int getPatternProviderLocalUpgradeSlots() {
        return getPatternProviderLocalUpgradeSlots(null);
    }

    public static int getPatternProviderAppfluxUpgradeSlots() {
        return getPatternProviderAppfluxUpgradeSlots(null);
    }

    public static int getPatternProviderLocalUpgradeSlots(Object host) {
        return BASE_PATTERN_PROVIDER_UPGRADE_SLOTS
                + (isExtendedPatternProviderHost(host) ? EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS : 0);
    }

    public static int getPatternProviderAppfluxUpgradeSlots(Object host) {
        return BASE_PATTERN_PROVIDER_UPGRADE_SLOTS
                + (isExtendedPatternProviderHost(host) ? EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS : 0);
    }

    public static boolean isExtendedPatternProviderHost(Object host) {
        return host instanceof TileExPatternProvider || host instanceof PartExPatternProvider;
    }

    public static int getExtendedPatternProviderExtraUpgradeSlots() {
        return EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS;
    }

    public static int getExtendedPatternProviderTotalPages() {
        return EXTENDED_PATTERN_PROVIDER_BASE_PAGES + EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS;
    }

    public static int getExtendedPatternProviderPatternCapacity() {
        return EXTENDED_PATTERN_PROVIDER_SLOTS_PER_PAGE * getExtendedPatternProviderTotalPages();
    }

    public static int getUnlockedExtendedPatternProviderPages(Iterable<ItemStack> upgrades) {
        int expansionCards = 0;
        if (upgrades != null) {
            for (ItemStack stack : upgrades) {
                if (isExtendedPatternProviderExpansionCard(stack)) {
                    expansionCards++;
                }
            }
        }

        expansionCards = Math.min(expansionCards, EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS);
        return EXTENDED_PATTERN_PROVIDER_BASE_PAGES + expansionCards;
    }

    public static int getUnlockedExtendedPatternProviderSlots(Iterable<ItemStack> upgrades) {
        return getUnlockedExtendedPatternProviderPages(upgrades) * EXTENDED_PATTERN_PROVIDER_SLOTS_PER_PAGE;
    }

    public static boolean isExtendedPatternProviderExpansionCard(ItemStack stack) {
        return stack != null
                && !stack.isEmpty()
                && stack.getItem() == ModItems.EXTENDED_PATTERN_PROVIDER_EXPANSION_CARD_PLUS.get();
    }
}
