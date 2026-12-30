package com.extendedae_plus.compat;

import appeng.api.parts.IPart;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.UpgradeInventories;
import appeng.api.upgrades.Upgrades;
import com.extendedae_plus.init.ModItems;
import com.glodblock.github.extendedae.common.parts.PartExPatternProvider;
import com.glodblock.github.extendedae.common.tileentities.TileExPatternProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 统一管理样板供应器升级槽与扩展样板供应器的扩容页逻辑。
 */
public final class UpgradeSlotCompat {
    private static final String APPFLUX_MOD_ID = "appflux";
    private static final String OVERFLOW_UPGRADES_TAG = "eap_overflow_upgrades";
    private static final String SLOT_TAG = "Slot";
    private static final int BASE_PATTERN_PROVIDER_UPGRADE_SLOTS = 2;
    private static final int EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS = 3;
    private static final int EXTENDED_PATTERN_PROVIDER_BASE_PAGES = 1;
    private static final int EXTENDED_PATTERN_PROVIDER_SLOTS_PER_PAGE = 36;
    private static final String[] APPFLUX_UPGRADES_FIELD_NAMES = { "af_upgrades", "af_$upgrades" };
    private static final String[] APPFLUX_UPGRADES_CHANGED_METHOD_NAMES = { "af_onUpgradesChanged", "af_$onUpgradesChanged" };

    private static final ClassValue<AppfluxUpgradeMembers> APPFLUX_UPGRADE_MEMBERS = new ClassValue<>() {
        @Override
        protected AppfluxUpgradeMembers computeValue(Class<?> type) {
            return new AppfluxUpgradeMembers(findField(type, APPFLUX_UPGRADES_FIELD_NAMES),
                    findMethod(type, APPFLUX_UPGRADES_CHANGED_METHOD_NAMES));
        }
    };

    private UpgradeSlotCompat() {
    }

    public static boolean isAppfluxPresent() {
        return ModList.get().isLoaded(APPFLUX_MOD_ID);
    }

    public static boolean usesDedicatedUpgradeSlots() {
        return !isAppfluxPresent();
    }

    public static boolean usesAppfluxUpgradeSlots() {
        return isAppfluxPresent();
    }

    public static boolean shouldEnableUpgradeSlots() {
        return usesDedicatedUpgradeSlots();
    }

    public static boolean shouldManageLocalUpgradeInventory() {
        return usesDedicatedUpgradeSlots();
    }

    public static boolean shouldEnableChannelCard() {
        return true;
    }

    public static boolean shouldListenToAppfluxUpgrades() {
        return usesAppfluxUpgradeSlots();
    }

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

    /** 保留已占用槽位，并按当前机器的安装规则恢复越界或旧库存中的升级卡。 */
    public static UpgradeMigration migrateUpgrades(CompoundTag data, String name, IUpgradeInventory inventory,
            @Nullable String legacyName) {
        int activeSlots = inventory.size();
        var currentItems = data.getList(name, Tag.TAG_COMPOUND);
        var pending = new ListTag();
        for (var entry : currentItems) {
            var item = (CompoundTag) entry;
            int slot = item.getInt(SLOT_TAG);
            var itemId = ResourceLocation.tryParse(item.getString("id"));
            // 依赖模组卸载后，仍处于有效槽位的升级卡也需要保留原始数据。
            boolean missingItem = item.getByte("Count") > 0 && itemId != null && !BuiltInRegistries.ITEM.containsKey(itemId);
            if (slot < 0 || slot >= activeSlots || missingItem) {
                pending.add(entry);
            }
        }
        if (legacyName != null) {
            pending.addAll(data.getList(legacyName, Tag.TAG_COMPOUND));
        }
        pending.addAll(data.getList(OVERFLOW_UPGRADES_TAG, Tag.TAG_COMPOUND));
        if (activeSlots == 0 || (pending.isEmpty() && inventory.isEmpty())) {
            return new UpgradeMigration(data, pending.copy());
        }

        // 使用无回调的临时库存，避免在宿主读取配置和网络状态前触发升级槽变更。
        var restored = UpgradeInventories.forMachine(inventory.getUpgradableItem(), activeSlots, null);
        var activeData = new CompoundTag();
        activeData.put(name, currentItems.copy());
        restored.readFromNBT(activeData, name);
        var overflow = new ListTag();
        boolean moved = false;
        for (var entry : pending) {
            var itemTag = ((CompoundTag) entry).copy();
            var stack = ItemStack.of(itemTag);
            if (stack.isEmpty()) {
                // 保留当前无法解析的物品数据，以便依赖模组恢复后重新读取。
                overflow.add(itemTag);
                continue;
            }

            var remaining = restored.addItems(stack);
            moved |= remaining.getCount() < stack.getCount();
            if (!remaining.isEmpty()) {
                overflow.add(remaining.save(itemTag));
            }
        }

        // AE2 读取库存时只覆盖列出的槽位。重新读取时显式覆盖本次迁移后为空的旧槽位。
        var clearedSlots = new ListTag();
        for (int slot = 0; slot < activeSlots; slot++) {
            if (restored.getStackInSlot(slot).isEmpty() && !inventory.getStackInSlot(slot).isEmpty()) {
                var emptySlot = ItemStack.EMPTY.save(new CompoundTag());
                emptySlot.putInt(SLOT_TAG, slot);
                clearedSlots.add(emptySlot);
            }
        }
        if (!moved && clearedSlots.isEmpty()) {
            return new UpgradeMigration(data, overflow);
        }

        var migratedData = data.copy();
        restored.writeToNBT(migratedData, name);
        var restoredItems = migratedData.getList(name, Tag.TAG_COMPOUND);
        restoredItems.addAll(clearedSlots);
        migratedData.put(name, restoredItems);
        return new UpgradeMigration(migratedData, overflow);
    }

    public static void writeOverflowUpgrades(CompoundTag data, ListTag overflow) {
        if (overflow.isEmpty()) {
            data.remove(OVERFLOW_UPGRADES_TAG);
        } else {
            data.put(OVERFLOW_UPGRADES_TAG, overflow.copy());
        }
    }

    public record UpgradeMigration(CompoundTag data, ListTag overflow) {}

    public static void addOverflowUpgradeDrops(ListTag overflow, List<ItemStack> drops) {
        for (var entry : overflow) {
            var stack = ItemStack.of((CompoundTag) entry);
            if (!stack.isEmpty()) {
                drops.add(stack);
            }
        }
    }

    public static int getPatternProviderLocalUpgradeSlots() {
        return getPatternProviderLocalUpgradeSlots(null);
    }

    public static int getPatternProviderLocalUpgradeSlots(Object host) {
        return BASE_PATTERN_PROVIDER_UPGRADE_SLOTS
                + (isExtendedPatternProviderHost(host) ? EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS : 0);
    }

    public static int getPatternProviderAppfluxUpgradeSlots() {
        return getPatternProviderAppfluxUpgradeSlots(null);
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

    public static int getExtendedPatternProviderPatternCapacity() {
        return getExtendedPatternProviderTotalPages() * EXTENDED_PATTERN_PROVIDER_SLOTS_PER_PAGE;
    }

    public static int getExtendedPatternProviderTotalPages() {
        return EXTENDED_PATTERN_PROVIDER_BASE_PAGES + EXTENDED_PATTERN_PROVIDER_EXTRA_UPGRADE_SLOTS;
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

    public static IUpgradeInventory getPatternProviderAppfluxUpgrades(Object logicInstance) {
        Field field = APPFLUX_UPGRADE_MEMBERS.get(logicInstance.getClass()).upgrades();
        if (field == null) {
            return null;
        }

        try {
            Object value = field.get(logicInstance);
            return value instanceof IUpgradeInventory inventory ? inventory : null;
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    public static boolean setPatternProviderAppfluxUpgrades(Object logicInstance, IUpgradeInventory inventory) {
        Field field = APPFLUX_UPGRADE_MEMBERS.get(logicInstance.getClass()).upgrades();
        if (field == null) {
            return false;
        }

        try {
            field.set(logicInstance, inventory);
            return true;
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    public static boolean invokePatternProviderAppfluxUpgradesChanged(Object logicInstance) throws ReflectiveOperationException {
        Method method = APPFLUX_UPGRADE_MEMBERS.get(logicInstance.getClass()).upgradesChanged();
        if (method == null) {
            return false;
        }

        method.invoke(logicInstance);
        return true;
    }

    private record AppfluxUpgradeMembers(@Nullable Field upgrades, @Nullable Method upgradesChanged) {}

    @Nullable
    private static Field findField(Class<?> owner, String[] candidates) {
        for (Class<?> type = owner; type != null && type != Object.class; type = type.getSuperclass()) {
            for (String candidate : candidates) {
                try {
                    Field field = type.getDeclaredField(candidate);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException ignored) {
                }
            }
        }
        return null;
    }

    @Nullable
    private static Method findMethod(Class<?> owner, String[] candidates) {
        for (Class<?> type = owner; type != null && type != Object.class; type = type.getSuperclass()) {
            for (String candidate : candidates) {
                try {
                    Method method = type.getDeclaredMethod(candidate);
                    method.setAccessible(true);
                    return method;
                } catch (NoSuchMethodException ignored) {
                }
            }
        }
        return null;
    }
}
