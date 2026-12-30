package com.extendedae_plus.gametest;

import appeng.api.upgrades.IUpgradeableObject;
import appeng.blockentity.AEBaseBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.helpers.InterfaceLogicHost;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import com.extendedae_plus.api.bridge.CompatUpgradeProvider;
import com.extendedae_plus.compat.UpgradeSlotCompat;
import com.extendedae_plus.init.ModItems;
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
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;

import java.util.ArrayList;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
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
        var block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("megacells:mega_interface")).orElseThrow();
        helper.setBlock(MACHINE, block);
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var inventory = ((InterfaceLogicHost) entity).getUpgrades();
        helper.assertTrue(inventory.size() == 1, "MEGA 接口应保留原有的单槽库存");

        var oldData = entity.saveWithoutMetadata();
        putUpgrade(oldData, "upgrades", 1, AEItems.CRAFTING_CARD.stack());
        entity.load(oldData);
        helper.assertTrue(inventory.getStackInSlot(0).is(AEItems.CRAFTING_CARD.asItem()),
                "越界合成卡应迁入空置的有效槽");
        helper.assertTrue(inventory.isInstalled(AEItems.CRAFTING_CARD), "合成卡应生效");

        var saved = entity.saveWithoutMetadata();
        helper.assertTrue(saved.getList("upgrades", Tag.TAG_COMPOUND).size() == 1
                        && !saved.contains(OVERFLOW_UPGRADES),
                "迁入的合成卡应只保存一次");
        entity.load(saved);
        helper.assertTrue(countDrops(entity, AEItems.CRAFTING_CARD) == 1, "拆除时应返还一张合成卡");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void overflowUpgradeRespectsSlotAndUpgradeLimits(GameTestHelper helper) {
        helper.setBlock(MACHINE, AEBlocks.INTERFACE.block());
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var inventory = ((InterfaceLogicHost) entity).getUpgrades();
        var oldData = entity.saveWithoutMetadata();
        putUpgrade(oldData, "upgrades", 0, AEItems.CRAFTING_CARD.stack());
        putUpgrade(oldData, "upgrades", inventory.size(), AEItems.CRAFTING_CARD.stack());
        putUpgrade(oldData, "upgrades", inventory.size() + 1, new ItemStack(Items.STICK));
        entity.load(oldData);

        helper.assertTrue(inventory.getStackInSlot(0).is(AEItems.CRAFTING_CARD.asItem())
                        && inventory.getStackInSlot(1).isEmpty(),
                "应保留原有槽位，并拒绝超出安装限制或类型不匹配的物品");
        var saved = entity.saveWithoutMetadata();
        helper.assertTrue(saved.getList(OVERFLOW_UPGRADES, Tag.TAG_COMPOUND).size() == 2,
                "未迁入的物品应独立保存");
        entity.load(saved);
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
        var saved = entity.saveWithoutMetadata();
        var missing = AEItems.CRAFTING_CARD.stack().save(new CompoundTag());
        missing.putString("id", "eap_machine_batch_test:unavailable_upgrade");
        missing.putString("testData", "preserve");
        missing.putInt("Slot", 0);
        var items = new ListTag();
        items.add(missing);
        saved.put("upgrades", items);
        entity.load(saved);
        var migrated = entity.saveWithoutMetadata();
        entity.load(migrated);
        var preserved = entity.saveWithoutMetadata().getList(OVERFLOW_UPGRADES, Tag.TAG_COMPOUND);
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

        var oldData = entity.saveWithoutMetadata();
        putUpgrade(oldData, active, 0, ModItems.VIRTUAL_CRAFTING_CARD.get().getDefaultInstance());
        putUpgrade(oldData, legacy, 0, ModItems.CHANNEL_CARD.get().getDefaultInstance());
        entity.load(oldData);
        helper.assertTrue(inventory.getStackInSlot(0).is(ModItems.VIRTUAL_CRAFTING_CARD.get())
                        && inventory.getStackInSlot(1).is(ModItems.CHANNEL_CARD.get()),
                "应保留有效槽位并将另一种库存中的卡迁入空位");

        var saved = entity.saveWithoutMetadata();
        helper.assertTrue(saved.getList(active, Tag.TAG_COMPOUND).size() == 2
                        && !saved.contains(legacy) && !saved.contains(OVERFLOW_UPGRADES),
                "旧升级库存应合并到当前生效的库存中");
        entity.load(saved);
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
        var block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("advanced_ae:adv_pattern_provider")).orElseThrow();
        helper.setBlock(MACHINE, block);
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var host = (AdvPatternProviderLogicHost) entity;
        var inventory = ((CompatUpgradeProvider) host.getLogic()).eap$getEffectiveUpgrades();
        var card = ModItems.CHANNEL_CARD.get();
        var oldData = entity.saveWithoutMetadata();
        putUpgrade(oldData, legacy, 0, card.getDefaultInstance());
        entity.load(oldData);
        helper.assertTrue(inventory.isInstalled(card), "高级样板供应器应读取另一种升级库存中的频道卡");
        var saved = entity.saveWithoutMetadata();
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
        var block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("megacells:mega_pattern_provider")).orElseThrow();
        var card = BuiltInRegistries.ITEM.getOptional(new ResourceLocation("appflux:induction_card")).orElseThrow();
        helper.setBlock(MACHINE, block);
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var host = (PatternProviderLogicHost) entity;
        var inventory = ((CompatUpgradeProvider) host.getLogic()).eap$getEffectiveUpgrades();
        helper.assertTrue(inventory.size() == 1, "MEGA 样板供应器应保留 Applied Flux 的原有槽数");

        var oldData = entity.saveWithoutMetadata();
        putUpgrade(oldData, "upgrades", 1, card.getDefaultInstance());
        entity.load(oldData);
        var saved = entity.saveWithoutMetadata();
        helper.assertTrue(saved.getList("upgrades", Tag.TAG_COMPOUND).size()
                        + saved.getList(OVERFLOW_UPGRADES, Tag.TAG_COMPOUND).size() == 1,
                "缩减 Applied Flux 槽位后仍应保存原有升级卡");
        entity.load(saved);
        helper.assertTrue(countDrops(entity, card) == 1, "重新加载后应返还一张升级卡");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void appfluxProviderSubclassResolvesInheritedUpgradeCallback(GameTestHelper helper)
            throws ReflectiveOperationException {
        if (!ModList.get().isLoaded("appflux") || !ModList.get().isLoaded("insaneae")) {
            helper.succeed();
            return;
        }
        var block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("insaneae:insane_pattern_provider")).orElseThrow();
        helper.setBlock(MACHINE, block);
        var host = (PatternProviderLogicHost) helper.getBlockEntity(MACHINE);
        helper.assertTrue(UpgradeSlotCompat.invokePatternProviderAppfluxUpgradesChanged(host.getLogic()),
                "应从供应器逻辑的父类解析 Applied Flux 升级变更方法");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void quantumCpuDoesNotDuplicateNativeUpgrades(GameTestHelper helper) {
        if (!ModList.get().isLoaded("insaneae")) {
            helper.succeed();
            return;
        }
        var block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("insaneae:quantum_cpu")).orElseThrow();
        var card = BuiltInRegistries.ITEM.getOptional(new ResourceLocation("insaneae:quantum_acceleration_card")).orElseThrow();
        helper.setBlock(MACHINE, block);
        var entity = (AEBaseBlockEntity) helper.getBlockEntity(MACHINE);
        var host = (PatternProviderLogicHost) entity;
        var inventory = ((IUpgradeableObject) entity).getUpgrades();
        var logicInventory = ((CompatUpgradeProvider) host.getLogic()).eap$getEffectiveUpgrades();
        helper.assertTrue(inventory.size() == 8, "Quantum CPU 应保留八个原生升级槽");
        helper.assertTrue(logicInventory.size() == (ModList.get().isLoaded("appflux") ? 1 : 0),
                "Quantum CPU 不应获得附加升级槽");

        var oldData = entity.saveWithoutMetadata();
        putUpgrade(oldData, "upgrades", 0, card.getDefaultInstance());
        putUpgrade(oldData, "upgrades", 7, card.getDefaultInstance());
        entity.load(oldData);
        helper.assertTrue(inventory.getStackInSlot(0).is(card) && inventory.getStackInSlot(7).is(card),
                "原生升级卡应保留在原槽位");
        helper.assertTrue(logicInventory.isEmpty(), "供应器逻辑不应读取宿主原生升级卡的副本");
        helper.assertTrue(countDrops(entity, card) == 2, "原生升级卡应各返还一次");
        helper.succeed();
    }

    private static void putUpgrade(CompoundTag data, String key, int slot, ItemStack stack) {
        ListTag items = data.getList(key, Tag.TAG_COMPOUND);
        CompoundTag item = stack.save(new CompoundTag());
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
