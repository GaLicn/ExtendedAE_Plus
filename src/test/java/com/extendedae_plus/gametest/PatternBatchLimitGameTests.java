package com.extendedae_plus.gametest;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.util.SettingsFrom;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.IPatternProviderMenuDoublingSync;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingAwarePattern;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.compat.AdvancedAEPatternProviderCompat;
import com.extendedae_plus.network.provider.ToggleSmartDoublingC2SPacket;
import com.extendedae_plus.util.ModCheckUtils;
import com.glodblock.github.extendedae.common.parts.PartExPatternProvider;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;

import java.util.List;
import java.util.UUID;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PatternBatchLimitGameTests {
    private static final String TEMPLATE = "machine_batch_test";
    private static final BlockPos FIRST = new BlockPos(2, 1, 2);
    private static final BlockPos SECOND = new BlockPos(4, 1, 2);

    private PatternBatchLimitGameTests() {}

    @GameTest(template = TEMPLATE)
    public static void limitsFollowTheEncodedPatternInEachProvider(GameTestHelper helper) {
        var first = provider(helper, FIRST);
        var second = provider(helper, SECOND);
        var limits = (ISmartDoublingHolder) first.getLogic();
        var independent = (ISmartDoublingHolder) second.getLogic();
        var pattern = pattern(2);
        var other = pattern(1);
        var definition = AEItemKey.of(pattern);
        var firstDetails = PatternDetailsHelper.decodePattern(pattern, helper.getLevel());
        var secondDetails = PatternDetailsHelper.decodePattern(other, helper.getLevel());
        var inventory = first.getLogic().getPatternInv();
        inventory.setItemDirect(0, pattern);
        inventory.setItemDirect(1, other);
        second.getLogic().getPatternInv().setItemDirect(0, pattern.copy());

        SmartDoublingMode.set(first.getLogic().getConfigManager(), SmartDoublingMode.LEGACY);
        limits.eap$setProviderSmartDoublingLimit(64);
        limits.eap$setPatternSmartDoublingLimit(definition, 8);
        helper.assertTrue(limits.eap$getEffectiveSmartDoublingLimit(firstDetails) == 8, "样板应限制为每批 8 份");
        helper.assertTrue(limits.eap$getEffectiveSmartDoublingLimit(secondDetails) == 64, "另一份编码应继承供应器上限");
        helper.assertTrue(independent.eap$getPatternSmartDoublingLimit(definition) == 0, "另一台供应器应独立配置");

        inventory.setItemDirect(0, ItemStack.EMPTY);
        inventory.setItemDirect(3, pattern.copy());
        first.getLogic().updatePatterns();
        var published = first.getLogic().getAvailablePatterns().stream()
                .filter(candidate -> candidate.getDefinition().equals(definition)).findFirst().orElseThrow();
        helper.assertTrue(((ISmartDoublingAwarePattern) published).eap$getMultiplierLimit() == 8, "换槽后发布的样板应保留 8 份上限");
        limits.eap$setPatternSmartDoublingLimit(definition, 80);
        helper.assertTrue(limits.eap$getEffectiveSmartDoublingLimit(firstDetails) == 32, "供应器的 64 个铁锭应限制为 32 份");

        limits.eap$setPatternSmartDoublingLimit(definition, 1);
        var saved = new CompoundTag();
        first.getLogic().writeToNBT(saved);
        second.getLogic().readFromNBT(saved);
        helper.assertTrue(independent.eap$getEffectiveSmartDoublingLimit(firstDetails) == 1, "读档后应保留逐份发配");
        independent.eap$setPatternSmartDoublingLimit(definition, 0);
        helper.assertTrue(independent.eap$getEffectiveSmartDoublingLimit(firstDetails) == 32, "清除单张上限后，手动模式应使用供应器上限");
        helper.assertTrue(limits.eap$getPatternSmartDoublingLimit(definition) == 1, "读档副本和原供应器的设置应独立");
        first.getLogic().readFromNBT(new CompoundTag());
        helper.assertTrue(limits.eap$getPatternSmartDoublingLimit(definition) == 0, "旧存档缺少样板上限时应采用默认值");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void onlyManualModeUsesTheProviderLimitDuringDispatch(GameTestHelper helper) {
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var output = AEItemKey.of(Items.COMPASS);
        var network = new BatchDispatchTestNetwork(helper, Blocks.BARREL,
                List.of(new GenericStack(iron, 2)), new GenericStack(output, 1), 20);
        var provider = network.providerLogic();
        var limits = (ISmartDoublingHolder) provider;
        var definition = AEItemKey.of(provider.getPatternInv().getStackInSlot(0));
        limits.eap$setProviderSmartDoublingLimit(6);
        limits.eap$setPatternSmartDoublingLimit(definition, 8);
        var barrel = (BarrelBlockEntity) network.target();
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            var batches = network.plan().patternTimes();
            helper.assertTrue(batches.size() == 2 && batches.entrySet().stream().anyMatch(entry ->
                            entry.getKey().getPrimaryOutput().amount() == 8 && entry.getValue() == 2),
                    "自动模式应按单张样板的 8 份上限规划，无需折算供应器的 6 个材料");
            helper.assertTrue(network.submitAndDispatchOnce() == 1 && barrel.countItem(Items.IRON_INGOT) == 16,
                    "自动模式的首批应接收 8 份");

            SmartDoublingMode.set(provider.getConfigManager(), SmartDoublingMode.LEGACY);
            helper.assertTrue(limits.eap$getProviderSmartDoublingLimit() == 6, "切回手动后应保留原来的材料上限");
            helper.assertTrue(network.dispatchOnce() == 1 && barrel.countItem(Items.IRON_INGOT) == 22,
                    "手动上限为 6 个铁锭时应补发 3 份");

            limits.eap$setPatternSmartDoublingLimit(definition, 0);
            SmartDoublingMode.set(provider.getConfigManager(), SmartDoublingMode.MACHINE_AWARE);
            helper.assertTrue(network.dispatchOnce() == 1 && barrel.countItem(Items.IRON_INGOT) == 40,
                    "自动模式清除单张限额后应一次发出余下的 9 份");
            helper.assertTrue(network.cpu().craftingLogic.getWaitingFor(output) == 20,
                    "切换模式后 CPU 应恰好等待 20 个成品");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void settingsRequireOpeningTheTargetProvider(GameTestHelper helper) throws CommandSyntaxException {
        var first = provider(helper, FIRST);
        var second = provider(helper, SECOND);
        var limits = (ISmartDoublingHolder) first.getLogic();
        var pattern = pattern(2);
        first.getLogic().getPatternInv().setItemDirect(0, pattern.copy());
        second.getLogic().getPatternInv().setItemDirect(0, pattern.copy());
        var definition = AEItemKey.of(pattern);
        ServerPlayer player = menuPlayer(helper);
        var target = Vec3.atCenterOf(helper.absolutePos(FIRST));
        player.setPos(target.x, target.y - 1, target.z + 2);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target);
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var source = player.createCommandSourceStack().withSuppressedOutput().withPermission(0);
        String command = "eap patternlimit 1 8";

        helper.assertTrue(dispatcher.execute(command, source) == 1, "普通玩家应能请求设置");
        helper.assertTrue(limits.eap$getPatternSmartDoublingLimit(definition) == 0, "未打开菜单时应保留原限额");
        helper.useBlock(SECOND, player);
        helper.assertTrue(((ISmartDoublingHolder) second.getLogic()).eap$getPatternSmartDoublingLimit(definition) == 0,
                "打开另一台供应器时应取消请求");
        player.closeContainer();
        helper.assertTrue(dispatcher.execute(command, source) == 1, "应能再次选择原供应器");
        helper.useBlock(FIRST, player);
        helper.assertTrue(limits.eap$getPatternSmartDoublingLimit(definition) == 8, "打开所指供应器后应写入 8 份上限");
        player.closeContainer();
        helper.succeed();
    }

    private static PatternProviderBlockEntity provider(GameTestHelper helper, BlockPos position) {
        helper.setBlock(position, AEBlocks.PATTERN_PROVIDER.block());
        return (PatternProviderBlockEntity) helper.getBlockEntity(position);
    }

    @GameTest(template = TEMPLATE)
    public static void originalProviderButtonCyclesInBothDirectionsAndReloads(GameTestHelper helper) {
        var provider = provider(helper, FIRST);
        var cm = provider.getLogic().getConfigManager();
        var player = menuPlayer(helper);
        var target = Vec3.atCenterOf(helper.absolutePos(FIRST));
        player.setPos(target.x, target.y - 1, target.z + 2);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, target);
        helper.useBlock(FIRST, player);
        helper.assertTrue(SmartDoublingMode.get(cm) == SmartDoublingMode.OFF, "新供应器应默认关闭智能翻倍");
        for (var expected : List.of(SmartDoublingMode.MACHINE_AWARE, SmartDoublingMode.LEGACY, SmartDoublingMode.OFF)) {
            new ToggleSmartDoublingC2SPacket().handleOnServer(player);
            checkMenuMode(helper, player, provider, expected);
        }
        for (var expected : List.of(SmartDoublingMode.LEGACY, SmartDoublingMode.MACHINE_AWARE, SmartDoublingMode.OFF)) {
            new ToggleSmartDoublingC2SPacket(true).handleOnServer(player);
            checkMenuMode(helper, player, provider, expected);
        }
        new ToggleSmartDoublingC2SPacket(true).handleOnServer(player);
        var saved = new CompoundTag();
        provider.getLogic().writeToNBT(saved);
        player.closeContainer();
        var copy = provider(helper, SECOND);
        copy.getLogic().readFromNBT(saved);
        helper.useBlock(SECOND, player);
        checkMenuMode(helper, player, copy, SmartDoublingMode.LEGACY);
        player.closeContainer();
        var oldYes = new CompoundTag();
        oldYes.putString("smart_doubling", "YES");
        copy.getLogic().readFromNBT(oldYes);
        helper.useBlock(SECOND, player);
        checkMenuMode(helper, player, copy, SmartDoublingMode.MACHINE_AWARE);
        player.closeContainer();
        var oldNo = new CompoundTag();
        oldNo.putString("smart_doubling", "NO");
        copy.getLogic().readFromNBT(oldNo);
        helper.useBlock(SECOND, player);
        checkMenuMode(helper, player, copy, SmartDoublingMode.OFF);
        player.closeContainer();
        var forgeLegacy = new CompoundTag();
        forgeLegacy.putBoolean("eap_smart_doubling", true);
        copy.getLogic().readFromNBT(forgeLegacy);
        helper.useBlock(SECOND, player);
        checkMenuMode(helper, player, copy, SmartDoublingMode.MACHINE_AWARE);
        player.closeContainer();
        forgeLegacy.putBoolean("eap_smart_doubling", false);
        forgeLegacy.remove("smart_doubling");
        copy.getLogic().readFromNBT(forgeLegacy);
        helper.useBlock(SECOND, player);
        checkMenuMode(helper, player, copy, SmartDoublingMode.OFF);
        player.closeContainer();
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void extendedProviderMemoryCardCopiesModesAndLimitsToPart(GameTestHelper helper) {
        helper.setBlock(FIRST, BatchDispatchTestNetwork.machine("expatternprovider", "ex_pattern_provider"));
        var block = (PatternProviderBlockEntity) helper.getBlockEntity(FIRST);
        var encoded = pattern(2);
        var definition = AEItemKey.of(encoded);
        var settings = (ISmartDoublingHolder) block.getLogic();
        block.getLogic().getPatternInv().setItemDirect(0, encoded);
        settings.eap$setSmartDoublingMode(SmartDoublingMode.LEGACY);
        settings.eap$setProviderSmartDoublingLimit(64);
        settings.eap$setPatternSmartDoublingLimit(definition, 8);

        var player = menuPlayer(helper);
        player.getAbilities().instabuild = true;
        var card = new CompoundTag();
        block.exportSettings(SettingsFrom.MEMORY_CARD, card, player);

        helper.setBlock(SECOND, AEBlocks.CABLE_BUS.block());
        var host = (IPartHost) helper.getBlockEntity(SECOND);
        var item = BuiltInRegistries.ITEM.getOptional(new ResourceLocation("expatternprovider", "ex_pattern_provider_part"))
                .orElseThrow();
        var part = (PartExPatternProvider) host.addPart((IPartItem<?>) item, Direction.NORTH, player);
        helper.assertTrue(part != null, "测试应在线缆总线上安装扩展样板供应器面板");
        part.importSettings(SettingsFrom.MEMORY_CARD, card, player);
        var copied = (ISmartDoublingHolder) part.getLogic();
        helper.assertTrue(definition.equals(AEItemKey.of(part.getLogic().getPatternInv().getStackInSlot(0))),
                "扩展供应器面板应恢复内存卡中的编码样板");
        helper.assertTrue(copied.eap$getSmartDoublingMode() == SmartDoublingMode.LEGACY
                        && copied.eap$getProviderSmartDoublingLimit() == 64
                        && copied.eap$getPatternSmartDoublingLimit(definition) == 8,
                "扩展供应器面板应恢复手动模式、64 份供应器上限和 8 份样板上限");

        var oldCard = new CompoundTag();
        oldCard.putBoolean("epp_smart_doubling", true);
        part.importSettings(SettingsFrom.MEMORY_CARD, oldCard, player);
        helper.assertTrue(copied.eap$getSmartDoublingMode() == SmartDoublingMode.MACHINE_AWARE,
                "旧内存卡的启用状态应迁移为自动模式");
        helper.succeed();
    }

    private static void checkMenuMode(GameTestHelper helper, ServerPlayer player, PatternProviderBlockEntity provider,
            SmartDoublingMode expected) {
        helper.assertTrue(SmartDoublingMode.get(provider.getLogic().getConfigManager()) == expected,
                "按钮操作后的供应器模式应为 " + expected);
        player.containerMenu.broadcastChanges();
        helper.assertTrue(player.containerMenu instanceof IPatternProviderMenuDoublingSync menu
                        && menu.eap$getSmartDoublingModeSynced() == expected,
                "供应器菜单应同步模式 " + expected);
    }

    @GameTest(template = TEMPLATE)
    public static void advancedProviderUsesItsOwnPatternLimit(GameTestHelper helper) {
        if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE)) {
            var id = new ResourceLocation(ModCheckUtils.MODID_AAE, "adv_pattern_provider");
            helper.setBlock(FIRST, BuiltInRegistries.BLOCK.getOptional(id).orElseThrow());
            var provider = (PatternContainer) helper.getLevel().getBlockEntity(helper.absolutePos(FIRST));
            var limits = AdvancedAEPatternProviderCompat.getBatchLimits(provider);
            helper.assertTrue(limits != null, "高级样板供应器应提供独立的样板上限");
            var settings = ((AdvPatternProviderLogicHost) provider).getLogic().getConfigManager();
            SmartDoublingMode.set(settings, SmartDoublingMode.MACHINE_AWARE);
            var pattern = pattern(2);
            provider.getTerminalPatternInventory().setItemDirect(0, pattern);
            limits.eap$setProviderSmartDoublingLimit(64);
            limits.eap$setPatternSmartDoublingLimit(AEItemKey.of(pattern), 8);
            var details = PatternDetailsHelper.decodePattern(pattern, helper.getLevel());
            helper.assertTrue(limits.eap$getEffectiveSmartDoublingLimit(details) == 8, "高级供应器应采用手动 8 份上限");
            limits.eap$setPatternSmartDoublingLimit(AEItemKey.of(pattern), 0);
            helper.assertTrue(limits.eap$getEffectiveSmartDoublingLimit(details) == 0, "自动模式应忽略高级供应器的手动材料上限");
            SmartDoublingMode.set(settings, SmartDoublingMode.LEGACY);
            helper.assertTrue(limits.eap$getEffectiveSmartDoublingLimit(details) == 32, "手动模式应恢复高级供应器的 32 份上限");
        }
        helper.succeed();
    }

    /** 保留服务端开界面和权限流程，测试连接无需客户端处理界面与聊天数据包。 */
    private static ServerPlayer menuPlayer(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "batch-tester"));
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new ServerGamePacketListenerImpl(level.getServer(), connection, player) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        return player;
    }

    private static ItemStack pattern(int iron) {
        return PatternDetailsHelper.encodeProcessingPattern(
                new GenericStack[] { new GenericStack(AEItemKey.of(Items.IRON_INGOT), iron),
                        new GenericStack(AEItemKey.of(Items.REDSTONE), 1) },
                new GenericStack[] { new GenericStack(AEItemKey.of(Items.COMPASS), 1) });
    }
}
