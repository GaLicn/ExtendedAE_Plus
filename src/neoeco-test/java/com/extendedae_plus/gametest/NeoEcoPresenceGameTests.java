package com.extendedae_plus.gametest;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEParts;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.PatternEncodingTerminalPart;
import com.extendedae_plus.compat.NeoECOAECompat;
import com.extendedae_plus.mixin.ExtendedAEPlusMixinPlugin;
import com.extendedae_plus.mixin.ae2.accessor.PatternEncodingTermMenuAccessor;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.uploadPattern.ProviderUploadUtil;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class NeoEcoPresenceGameTests {
    @GameTest(template = "machine_batch_test")
    public static void optionalCompatibilityMatchesInstalledVersion(GameTestHelper helper) throws ClassNotFoundException {
        var level = helper.getLevel();
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "eco-presence-test"), false);
        var player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        var pos = new BlockPos(2, 1, 2);
        helper.setBlock(pos, AEBlocks.CABLE_BUS.block());
        var cable = (CableBusBlockEntity) helper.getBlockEntity(pos);
        var terminal = new PatternEncodingTerminalPart(AEParts.PATTERN_ENCODING_TERMINAL.asItem());
        terminal.setPartHostInfo(Direction.NORTH, cable, cable);
        var menu = new PatternEncodingTermMenu(1, player.getInventory(), terminal);
        var encoded = ((PatternEncodingTermMenuAccessor) (Object) menu).eap$getEncodedPatternSlot();
        var recipe = level.getRecipeManager().byKey(ResourceLocation.parse("minecraft:coal_block")).orElseThrow();
        ItemStack[] inputs = new ItemStack[9];
        Arrays.setAll(inputs, ignored -> new ItemStack(Items.COAL));
        var pattern = PatternDetailsHelper.encodeCraftingPattern(
                new RecipeHolder<>(recipe.id(), (CraftingRecipe) recipe.value()), inputs,
                new ItemStack(Items.COAL_BLOCK), true, false);
        encoded.set(pattern.copy());
        helper.assertTrue(!NeoECOAECompat.isUploadPending(menu), "未检查 NeoECOAE 可用性时应能查询终端待确认状态");

        String profile = System.getProperty("extendedaeplus.test.ecoProfile");
        helper.assertTrue(ModCheckUtils.isECOLoading() == !"absent".equals(profile), "NeoECOAE 加载状态不符合测试配置");
        helper.assertTrue(NeoECOAECompat.isAvailable() == ("api".equals(profile) || "disk".equals(profile)), "上报式上传接口检测结果不正确");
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
}
