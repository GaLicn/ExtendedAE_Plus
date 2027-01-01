package com.extendedae_plus.compat;

import appeng.api.parts.IPart;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.UpgradeInventories;
import appeng.api.upgrades.Upgrades;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.util.ModCheckUtils;
import com.glodblock.github.extendedae.common.parts.PartExPatternProvider;
import com.glodblock.github.extendedae.common.tileentities.TileExPatternProvider;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;

import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 升级卡槽兼容性管理类
 * 统一管理：
 * 1. 是否由我们自己提供升级槽
 * 2. appflux存在时是否复用其升级槽
 */
public final class UpgradeSlotCompat {
    private static final String OVERFLOW_UPGRADES_TAG = "eap_overflow_upgrades";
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

    /** 保留有效槽位，按当前机器的安装规则迁移旧库存和越界物品。 */
    public static UpgradeMigration migrateUpgrades(CompoundTag data, String name, IUpgradeInventory inventory,
            @Nullable String legacyName, HolderLookup.Provider registries) {
        int activeSlots = inventory.size();
        var active = new ListTag();
        var pending = new ListTag();
        for (var entry : data.getList(name, Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) entry;
            int slot = item.getInt("Slot");
            if (slot >= 0 && slot < activeSlots && !ItemStack.parseOptional(registries, item).isEmpty()) {
                active.add(item.copy());
            } else if (item.contains("id")) {
                // 依赖模组缺失时保留原始组件，供后续恢复。
                pending.add(item.copy());
            }
        }
        if (legacyName != null) {
            pending.addAll(data.getList(legacyName, Tag.TAG_COMPOUND).copy());
        }
        pending.addAll(data.getList(OVERFLOW_UPGRADES_TAG, Tag.TAG_COMPOUND).copy());
        if (activeSlots == 0 || (pending.isEmpty() && inventory.isEmpty())) {
            return new UpgradeMigration(data, pending);
        }

        // 临时库存复用 AE2 的安装数量限制，避免在宿主加载期间触发升级回调。
        var restored = UpgradeInventories.forMachine(inventory.getUpgradableItem(), activeSlots, null);
        var migrated = data.copy();
        migrated.put(name, active);
        restored.readFromNBT(migrated, name, registries);
        var overflow = new ListTag();
        for (var entry : pending) {
            var item = (CompoundTag) entry;
            var stack = ItemStack.parseOptional(registries, item);
            if (stack.isEmpty()) {
                overflow.add(item);
                continue;
            }
            var remaining = restored.addItems(stack);
            if (!remaining.isEmpty()) {
                var remainder = (CompoundTag) remaining.save(registries);
                remainder.putInt("Slot", item.getInt("Slot"));
                overflow.add(remainder);
            }
        }

        restored.writeToNBT(migrated, name, registries);
        var items = migrated.getList(name, Tag.TAG_COMPOUND);
        // AE2 只覆盖列出的槽位，重复读取时需要显式清空本次存档中缺失的槽位。
        for (int slot = 0; slot < activeSlots; slot++) {
            if (restored.getStackInSlot(slot).isEmpty() && !inventory.getStackInSlot(slot).isEmpty()) {
                var empty = new CompoundTag();
                empty.putInt("Slot", slot);
                items.add(empty);
            }
        }
        migrated.put(name, items);
        return new UpgradeMigration(migrated, overflow);
    }

    public record UpgradeMigration(CompoundTag data, ListTag overflow) {}

    public static void writeOverflowUpgrades(CompoundTag data, ListTag overflow) {
        if (overflow.isEmpty()) {
            data.remove(OVERFLOW_UPGRADES_TAG);
        } else {
            data.put(OVERFLOW_UPGRADES_TAG, overflow.copy());
        }
    }

    /** 独立宿主库存与 Applied Flux 共用 upgrades 键，只有逻辑库存拥有该键时才允许迁移。 */
    public static boolean ownsUpgradeData(Object host, IUpgradeInventory inventory) {
        if (host instanceof IUpgradeableObject upgradeable) {
            var nativeUpgrades = upgradeable.getUpgrades();
            return nativeUpgrades == null || nativeUpgrades == inventory || nativeUpgrades.size() == 0;
        }
        return true;
    }

    /** Applied Flux 在原始保存逻辑中写入 upgrades，独立宿主的同名库存须保留原有内容。 */
    public static void writeProviderUpgrades(Object host, IUpgradeInventory effective, IUpgradeInventory local,
            String localName, ListTag overflow, CompoundTag tag, HolderLookup.Provider registries, Operation<Void> original) {
        boolean ownsData = ownsUpgradeData(host, effective);
        var nativeData = ownsData ? null : tag.get("upgrades");
        original.call(tag, registries);
        if (!ownsData && nativeData != null) {
            tag.put("upgrades", nativeData);
        } else if (!ownsData || shouldManageLocalUpgradeInventory()) {
            tag.remove("upgrades");
        }
        if (shouldManageLocalUpgradeInventory() && local.size() > 0) {
            local.writeToNBT(tag, localName, registries);
        } else {
            tag.remove(localName);
        }
        writeOverflowUpgrades(tag, overflow);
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
