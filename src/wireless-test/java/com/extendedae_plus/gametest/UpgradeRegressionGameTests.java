package com.extendedae_plus.gametest;

import appeng.api.upgrades.UpgradeInventories;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.AEBaseBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.helpers.InterfaceLogicHost;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import com.extendedae_plus.api.bridge.CompatUpgradeProvider;
import com.extendedae_plus.api.bridge.PatternProviderLogicAppfluxBridge;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;

import java.util.ArrayList;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class UpgradeRegressionGameTests {
    private static final String TEMPLATE = "machine_batch_test";
    private static final BlockPos MACHINE = new BlockPos(1, 2, 1);
    private static final String OVERFLOW_UPGRADES = "eap_overflow_upgrades";

    @GameTest(template = TEMPLATE)
    public static void legacyMegaInterfaceUpgradeRemainsActive(GameTestHelper helper) {
        if (ModList.get().isLoaded("appflux") || !ModList.get().isLoaded("megacells")) {
            helper.succeed();
            return;
        }
        var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("megacells:mega_interface")).orElseThrow();
        helper.setBlock(MACHINE, block);
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var inventory = ((InterfaceLogicHost) entity).getUpgrades();
        helper.assertTrue(inventory.size() == 1, "MEGA 接口应保留原有的单槽库存");

        var oldData = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        putUpgrade(helper, oldData, "upgrades", 1, AEItems.CRAFTING_CARD.stack());
        entity.loadTag(oldData, helper.getLevel().registryAccess());
        helper.assertTrue(inventory.getStackInSlot(0).is(AEItems.CRAFTING_CARD.asItem()),
                "越界合成卡应迁入空置的有效槽");
        helper.assertTrue(inventory.isInstalled(AEItems.CRAFTING_CARD), "合成卡应生效");

        var saved = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        helper.assertTrue(saved.getList("upgrades", Tag.TAG_COMPOUND).size() == 1
                        && !saved.contains(OVERFLOW_UPGRADES),
                "迁入的合成卡应只保存一次");
        entity.loadTag(saved, helper.getLevel().registryAccess());
        helper.assertTrue(countDrops(entity, AEItems.CRAFTING_CARD) == 1, "拆除时应返还一张合成卡");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void overflowUpgradeRespectsSlotAndUpgradeLimits(GameTestHelper helper) {
        helper.setBlock(MACHINE, AEBlocks.INTERFACE.block());
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var inventory = ((InterfaceLogicHost) entity).getUpgrades();
        var oldData = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        putUpgrade(helper, oldData, "upgrades", 0, AEItems.CRAFTING_CARD.stack());
        putUpgrade(helper, oldData, "upgrades", inventory.size(), AEItems.CRAFTING_CARD.stack());
        putUpgrade(helper, oldData, "upgrades", inventory.size() + 1, new ItemStack(Items.STICK));
        entity.loadTag(oldData, helper.getLevel().registryAccess());

        helper.assertTrue(inventory.getStackInSlot(0).is(AEItems.CRAFTING_CARD.asItem())
                        && inventory.getStackInSlot(1).isEmpty(),
                "应保留原有槽位，并拒绝超出安装限制或类型不匹配的物品");
        var saved = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        helper.assertTrue(saved.getList(OVERFLOW_UPGRADES, Tag.TAG_COMPOUND).size() == 2,
                "未迁入的物品应独立保存");
        entity.loadTag(saved, helper.getLevel().registryAccess());
        helper.assertTrue(countDrops(entity, AEItems.CRAFTING_CARD) == 2 && countDrops(entity, Items.STICK) == 1,
                "拆除机器时应返还库存和溢出物品");
        entity.clearContent();
        helper.assertTrue(countDrops(entity, AEItems.CRAFTING_CARD) == 0 && countDrops(entity, Items.STICK) == 0,
                "清空机器内容后不应再次返还物品");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void missingUpgradeSurvivesSaveFromAnActiveSlot(GameTestHelper helper) {
        helper.setBlock(MACHINE, AEBlocks.INTERFACE.block());
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var saved = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        var missing = (CompoundTag) AEItems.CRAFTING_CARD.stack().save(helper.getLevel().registryAccess());
        missing.putString("id", "eap_machine_batch_test:unavailable_upgrade");
        missing.putString("testData", "preserve");
        missing.putInt("Slot", 0);
        var items = new ListTag();
        items.add(missing);
        saved.put("upgrades", items);
        entity.loadTag(saved, helper.getLevel().registryAccess());
        var migrated = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        entity.loadTag(migrated, helper.getLevel().registryAccess());
        var preserved = entity.saveWithoutMetadata(helper.getLevel().registryAccess()).getList(OVERFLOW_UPGRADES, Tag.TAG_COMPOUND);
        helper.assertTrue(preserved.size() == 1 && missing.equals(preserved.getCompound(0)),
                "依赖模组缺失时应完整保留原升级卡条目");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void patternProviderMigratesBetweenUpgradeInventories(GameTestHelper helper) {
        boolean appflux = ModList.get().isLoaded("appflux");
        String active = appflux ? "upgrades" : "compat_upgrades";
        String legacy = appflux ? "compat_upgrades" : "upgrades";
        helper.setBlock(MACHINE, AEBlocks.PATTERN_PROVIDER.block());
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var host = (PatternProviderLogicHost) entity;
        var inventory = ((CompatUpgradeProvider) host.getLogic()).eap$getEffectiveUpgrades();
        helper.assertTrue(inventory.size() >= 2, "支持频道卡的样板供应器应有至少两个升级槽");

        var oldData = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        putUpgrade(helper, oldData, active, 0, ModItems.VIRTUAL_CRAFTING_CARD.get().getDefaultInstance());
        putUpgrade(helper, oldData, legacy, 0, ModItems.CHANNEL_CARD.get().getDefaultInstance());
        entity.loadTag(oldData, helper.getLevel().registryAccess());
        helper.assertTrue(inventory.getStackInSlot(0).is(ModItems.VIRTUAL_CRAFTING_CARD.get())
                        && inventory.getStackInSlot(1).is(ModItems.CHANNEL_CARD.get()),
                "应保留有效槽位并将另一种库存中的卡迁入空位");

        var saved = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        helper.assertTrue(saved.getList(active, Tag.TAG_COMPOUND).size() == 2
                        && !saved.contains(legacy) && !saved.contains(OVERFLOW_UPGRADES),
                "旧升级库存应合并到当前生效的库存中");
        entity.loadTag(saved, helper.getLevel().registryAccess());
        helper.assertTrue(countDrops(entity, ModItems.CHANNEL_CARD.get()) == 1
                        && countDrops(entity, ModItems.VIRTUAL_CRAFTING_CARD.get()) == 1,
                "重新加载后两张卡各返还一次");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void advancedProviderMigratesChannelCardToActiveInventory(GameTestHelper helper) {
        if (!ModList.get().isLoaded("advanced_ae")) {
            helper.succeed();
            return;
        }
        boolean appflux = ModList.get().isLoaded("appflux");
        String active = appflux ? "upgrades" : "eap_channel_card_upgrades";
        String legacy = appflux ? "eap_channel_card_upgrades" : "upgrades";
        var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("advanced_ae:adv_pattern_provider")).orElseThrow();
        helper.setBlock(MACHINE, block);
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var host = (AdvPatternProviderLogicHost) entity;
        var inventory = ((CompatUpgradeProvider) host.getLogic()).eap$getEffectiveUpgrades();
        var card = ModItems.CHANNEL_CARD.get();
        var oldData = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        putUpgrade(helper, oldData, legacy, 0, card.getDefaultInstance());
        entity.loadTag(oldData, helper.getLevel().registryAccess());
        helper.assertTrue(inventory.isInstalled(card), "高级样板供应器应读取另一种升级库存中的频道卡");
        var saved = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        helper.assertTrue(saved.getList(active, Tag.TAG_COMPOUND).size() == 1
                        && !saved.contains(legacy) && !saved.contains(OVERFLOW_UPGRADES),
                "频道卡应仅保存到当前生效的升级库存");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void appfluxPatternProviderPreservesUpgradeFromRetiredSlot(GameTestHelper helper) {
        if (!ModList.get().isLoaded("appflux") || !ModList.get().isLoaded("megacells")) {
            helper.succeed();
            return;
        }
        var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("megacells:mega_pattern_provider")).orElseThrow();
        var card = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("appflux:induction_card")).orElseThrow();
        helper.setBlock(MACHINE, block);
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var host = (PatternProviderLogicHost) entity;
        var inventory = ((CompatUpgradeProvider) host.getLogic()).eap$getEffectiveUpgrades();
        helper.assertTrue(inventory.size() == 1, "MEGA 样板供应器应保留 Applied Flux 的原有槽数");

        var oldData = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        putUpgrade(helper, oldData, "upgrades", 1, card.getDefaultInstance());
        entity.loadTag(oldData, helper.getLevel().registryAccess());
        var saved = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        helper.assertTrue(saved.getList("upgrades", Tag.TAG_COMPOUND).size()
                        + saved.getList(OVERFLOW_UPGRADES, Tag.TAG_COMPOUND).size() == 1,
                "缩减 Applied Flux 槽位后仍应保存原有升级卡");
        entity.loadTag(saved, helper.getLevel().registryAccess());
        helper.assertTrue(countDrops(entity, card) == 1, "重新加载后应返还一张升级卡");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void mirrorProviderUsesInheritedAppfluxInventory(GameTestHelper helper) {
        helper.setBlock(MACHINE, ModBlocks.MIRROR_PATTERN_PROVIDER_BLOCK.get());
        var provider = (PatternProviderBlockEntity) helper.getBlockEntity(MACHINE);
        var logic = provider.getLogic();
        var inventory = ((CompatUpgradeProvider) logic).eap$getEffectiveUpgrades();
        if (ModList.get().isLoaded("appflux")) {
            helper.assertTrue(((PatternProviderLogicAppfluxBridge) logic).eap$ensureAppfluxUpgradeSlots() == inventory,
                    "继承供应器逻辑的子类应复用原有升级槽");
            helper.assertTrue(((IUpgradeableObject) logic).getUpgrades() == inventory, "升级槽引用应保持一致");
        }
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void independentHostRetainsNativeUpgrades(GameTestHelper helper) {
        helper.setBlock(MACHINE, AEBlocks.PATTERN_PROVIDER.block());
        var provider = (PatternProviderBlockEntity) helper.getBlockEntity(MACHINE);
        var nativeInventory = UpgradeInventories.forMachine(AEBlocks.PATTERN_PROVIDER, 8, null);
        class NativeHost extends PatternProviderBlockEntity implements IUpgradeableObject {
            NativeHost() {
                super(provider.getType(), provider.getBlockPos(), provider.getBlockState());
            }
            @Override
            public IUpgradeInventory getUpgrades() {
                return nativeInventory;
            }
        }
        var host = new NativeHost();
        var logic = host.getLogic();
        var registries = helper.getLevel().registryAccess();
        var data = new CompoundTag();
        var card = ModItems.CHANNEL_CARD.get();
        putUpgrade(helper, data, "upgrades", 0, card.getDefaultInstance());
        putUpgrade(helper, data, "upgrades", 7, card.getDefaultInstance());
        nativeInventory.readFromNBT(data, "upgrades", registries);
        logic.readFromNBT(data, registries);
        nativeInventory.writeToNBT(data, "upgrades", registries);
        var nativeData = data.getList("upgrades", Tag.TAG_COMPOUND).copy();
        logic.writeToNBT(data, registries);
        helper.assertTrue(nativeData.equals(data.getList("upgrades", Tag.TAG_COMPOUND)),
                "供应器逻辑保存时应保留宿主已写入的独立库存");
        helper.assertTrue(nativeInventory.getStackInSlot(0).is(card) && nativeInventory.getStackInSlot(7).is(card),
                "独立库存应保留原有槽位");
        helper.assertTrue(((CompatUpgradeProvider) logic).eap$getEffectiveUpgrades().isEmpty()
                        && !data.contains(OVERFLOW_UPGRADES), "供应器逻辑不得重复读取独立库存");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void reloadClearsRetiredSlotsAndRestoresOverflow(GameTestHelper helper) {
        helper.setBlock(MACHINE, AEBlocks.INTERFACE.block());
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var inventory = ((InterfaceLogicHost) entity).getUpgrades();
        var registries = helper.getLevel().registryAccess();
        var data = entity.saveWithoutMetadata(registries);
        putUpgrade(helper, data, "upgrades", 0, AEItems.CRAFTING_CARD.stack());
        putUpgrade(helper, data, "upgrades", inventory.size(), AEItems.CRAFTING_CARD.stack());
        entity.loadTag(data, registries);
        var saved = entity.saveWithoutMetadata(registries);
        saved.remove("upgrades");
        entity.loadTag(saved, registries);
        helper.assertTrue(inventory.isInstalled(AEItems.CRAFTING_CARD) && countDrops(entity, AEItems.CRAFTING_CARD) == 1,
                "释放安装限额后应恢复暂存的升级卡");
        entity.loadTag(data.copy(), registries);
        entity.loadTag(new CompoundTag(), registries);
        helper.assertTrue(inventory.isEmpty() && countDrops(entity, AEItems.CRAFTING_CARD) == 0,
                "重复加载空库存应清除旧槽和溢出物品");
        helper.succeed();
    }

    private static void putUpgrade(GameTestHelper helper, CompoundTag data, String key, int slot, ItemStack stack) {
        ListTag items = data.getList(key, Tag.TAG_COMPOUND);
        CompoundTag item = (CompoundTag) stack.save(helper.getLevel().registryAccess());
        item.putInt("Slot", slot);
        items.add(item);
        data.put(key, items);
    }

    private static int countDrops(AEBaseBlockEntity entity, ItemLike item) {
        var drops = new ArrayList<ItemStack>();
        entity.addAdditionalDrops(entity.getLevel(), entity.getBlockPos(), drops);
        return drops.stream().filter(stack -> stack.is(item.asItem())).mapToInt(ItemStack::getCount).sum();
    }
}
