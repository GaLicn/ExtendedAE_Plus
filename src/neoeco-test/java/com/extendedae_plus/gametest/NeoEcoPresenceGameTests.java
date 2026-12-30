package com.extendedae_plus.gametest;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.block.crafting.PatternProviderBlock;
import appeng.block.crafting.PushDirection;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEParts;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.PatternEncodingTerminalPart;
import com.extendedae_plus.api.upload.IPatternUploadMenu;
import com.extendedae_plus.compat.NeoECOAECompat;
import com.extendedae_plus.mixin.ExtendedAEPlusMixinPlugin;
import com.extendedae_plus.mixin.ae2.accessor.PatternEncodingTermMenuAccessor;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.uploadPattern.ProviderUploadUtil;
import com.extendedae_plus.util.uploadPattern.ProviderUploadUtil.UploadOutcome;
import com.extendedae_plus.util.uploadPattern.RecipeTypeNameConfig;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.EventBusSubscriber.Bus;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = "extendedae_plus", bus = Bus.MOD)
public final class NeoEcoPresenceGameTests {
    @SubscribeEvent
    public static void registerCraftingTypeWithSamePath(RegisterEvent event) {
        event.register(Registries.RECIPE_TYPE, ResourceLocation.fromNamespaceAndPath("extendedae_plus", "crafting"),
                () -> new RecipeType<CraftingRecipe>() {});
    }

    @GameTest(template = "machine_batch_test")
    public static void vanillaCraftingPresetUsesFullIdWhenPathIsShared(GameTestHelper helper) {
        helper.assertTrue(RecipeTypeNameConfig.isAmbiguousPath("crafting"), "原版与测试合成配方类型应使用相同路径");
        RecipeTypeNameConfig.presetCraftingProviderSearchKey();
        helper.assertTrue("minecraft:crafting".equals(RecipeTypeNameConfig.consumeLastProviderSearchKey()),
                "配方类型路径重名时，合成样板应使用原版配方类型的完整 ID");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void optionalCompatibilityMatchesInstalledVersion(GameTestHelper helper) throws ClassNotFoundException {
        var player = createPlayer(helper);
        var pos = new BlockPos(2, 1, 2);
        helper.setBlock(pos, AEBlocks.CABLE_BUS.block());
        var cable = (CableBusBlockEntity) helper.getBlockEntity(pos);
        var terminal = new PatternEncodingTerminalPart(AEParts.PATTERN_ENCODING_TERMINAL.asItem());
        terminal.setPartHostInfo(Direction.NORTH, cable, cable);
        var menu = new PatternEncodingTermMenu(1, player.getInventory(), terminal);
        var encoded = ((PatternEncodingTermMenuAccessor) (Object) menu).eap$getEncodedPatternSlot();
        var pattern = createCraftingPattern(helper);
        encoded.set(pattern.copy());
        helper.assertTrue(!NeoECOAECompat.isUploadPending(menu), "未检查 NeoECOAE 可用性时应能查询终端待确认状态");

        String profile = System.getProperty("extendedaeplus.test.ecoProfile");
        helper.assertTrue(ModCheckUtils.isECOLoading() == !"absent".equals(profile), "NeoECOAE 加载状态不符合测试配置");
        helper.assertTrue(NeoECOAECompat.isAvailable() == !"absent".equals(profile), "上传接口检测结果不正确");
        helper.assertTrue(!ProviderUploadUtil.uploadFromEncodingMenuByPriority(player, menu, null)
                        && ItemStack.isSameItemSameComponents(encoded.getItem(), pattern),
                "没有可用目标时应保留编码样板");
        boolean legacy = new ExtendedAEPlusMixinPlugin().shouldApplyMixin("unused",
                "com.extendedae_plus.mixin.neoecoae.accessor.ECOCraftingCPULogicAccessor");
        helper.assertTrue(legacy == Boolean.getBoolean("extendedaeplus.test.ecoLegacyMixin"), "旧版 Mixin 守卫结果不正确");
        if (legacy) {
            var targets = Map.of(
                    "cn.dancingsnow.neoecoae.api.me.ECOCraftingCPULogic",
                    "com.extendedae_plus.mixin.neoecoae.accessor.ECOCraftingCPULogicAccessor",
                    "cn.dancingsnow.neoecoae.api.me.ExecutingCraftingJob",
                    "com.extendedae_plus.mixin.neoecoae.accessor.ECOExecutingCraftingJobAccessor",
                    "cn.dancingsnow.neoecoae.api.me.ExecutingCraftingJob$TaskProgress",
                    "com.extendedae_plus.mixin.neoecoae.accessor.ECOTaskProgressAccessor");
            for (var target : targets.entrySet()) {
                Class<?> actual = Class.forName(target.getKey(), false, NeoEcoPresenceGameTests.class.getClassLoader());
                helper.assertTrue(Arrays.stream(actual.getInterfaces()).anyMatch(type -> type.getName().equals(target.getValue())),
                        "旧版 ECO 访问器未应用到目标类：" + target.getKey());
            }
            Class<?> provider = Class.forName("appeng.helpers.patternprovider.PatternProviderLogic",
                    false, NeoEcoPresenceGameTests.class.getClassLoader());
            helper.assertTrue(Arrays.stream(provider.getDeclaredMethods())
                    .anyMatch(method -> method.getName().contains("neoecoaeVirtualCompletion")),
                    "旧版 ECO 虚拟合成 Mixin 未应用");
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void namedProviderRequiresCraftingMachineForCraftingPattern(GameTestHelper helper) {
        var providerPos = new BlockPos(2, 1, 2);
        var machinePos = providerPos.east();
        var terminalPos = providerPos.south();
        helper.setBlock(providerPos, AEBlocks.PATTERN_PROVIDER.block().defaultBlockState()
                .setValue(PatternProviderBlock.PUSH_DIRECTION, PushDirection.ALL));
        helper.setBlock(providerPos.west(), AEBlocks.CREATIVE_ENERGY_CELL.block());
        helper.setBlock(machinePos, Blocks.CRAFTING_TABLE);
        helper.setBlock(terminalPos, AEBlocks.CABLE_BUS.block());
        var provider = (PatternProviderBlockEntity) helper.getBlockEntity(providerPos);
        var cable = (CableBusBlockEntity) helper.getBlockEntity(terminalPos);
        var terminal = new PatternEncodingTerminalPart(AEParts.PATTERN_ENCODING_TERMINAL.asItem()) {
            @Override
            public IGridNode getActionableNode() {
                return provider.getMainNode().getNode();
            }
        };
        terminal.setPartHostInfo(Direction.NORTH, cable, cable);
        var player = createPlayer(helper);
        var menu = new PatternEncodingTermMenu(1, player.getInventory(), terminal);
        var encoded = ((PatternEncodingTermMenuAccessor) (Object) menu).eap$getEncodedPatternSlot();
        var uploadMenu = (IPatternUploadMenu) menu;
        var crafting = createCraftingPattern(helper);
        var processing = PatternDetailsHelper.encodeProcessingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.IRON_ORE), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.IRON_INGOT), 1)));

        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(provider.getMainNode().isActive(), "供应器应已连接到供电网络"))
                .thenExecute(() -> {
                    var name = ProviderUploadUtil.getProviderDisplayNameComponent(provider);
                    encoded.set(crafting.copy());
                    helper.assertTrue(ProviderUploadUtil.uploadFromEncodingMenuToNamedProvider(player, uploadMenu, name)
                                    == UploadOutcome.FAILED && ItemStack.matches(encoded.getItem(), crafting),
                            "相邻普通工作台的供应器应保留编码槽内的合成样板");
                    encoded.set(processing);
                    helper.assertTrue(ProviderUploadUtil.uploadFromEncodingMenuToNamedProvider(player, uploadMenu, name)
                                    == UploadOutcome.SUCCESS && encoded.getItem().isEmpty(),
                            "供应器应继续接收处理样板");
                    helper.setBlock(machinePos, AEBlocks.MOLECULAR_ASSEMBLER.block());
                })
                .thenExecuteAfter(2, () -> {
                    encoded.set(crafting.copy());
                    helper.assertTrue(ProviderUploadUtil.uploadFromEncodingMenuToNamedProvider(
                                    player, uploadMenu, ProviderUploadUtil.getProviderDisplayNameComponent(provider))
                                    == UploadOutcome.SUCCESS && ProviderUploadUtil.providerContainsPattern(provider, crafting),
                            "连接分子装配室的供应器应接收合成样板");
                })
                .thenSucceed();
    }

    private static ServerPlayer createPlayer(GameTestHelper helper) {
        var level = helper.getLevel();
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "eco-presence-test"), false);
        var player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        return player;
    }

    private static ItemStack createCraftingPattern(GameTestHelper helper) {
        var recipe = helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse("minecraft:coal_block")).orElseThrow();
        ItemStack[] inputs = new ItemStack[9];
        Arrays.setAll(inputs, ignored -> new ItemStack(Items.COAL));
        return PatternDetailsHelper.encodeCraftingPattern(
                new RecipeHolder<>(recipe.id(), (CraftingRecipe) recipe.value()), inputs,
                new ItemStack(Items.COAL_BLOCK), true, false);
    }
}
