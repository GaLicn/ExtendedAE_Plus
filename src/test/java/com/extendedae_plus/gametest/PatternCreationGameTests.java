package com.extendedae_plus.gametest;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.core.definitions.AEItems;
import com.extendedae_plus.network.pattern.CreateAndUploadPatternC2SPacket;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("eap_machine_batch_test")
@PrefixGameTestTemplate(false)
public final class PatternCreationGameTests {
    private static final String TEMPLATE = "machine_batch_test";

    private PatternCreationGameTests() {}

    @GameTest(template = TEMPLATE)
    public static void craftingPatternCanBeCreatedWithoutNetwork(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.getInventory().add(AEItems.BLANK_PATTERN.stack());
        var request = request(new ResourceLocation("minecraft", "stick"), List.of(
                new ItemStack(Items.OAK_PLANKS), ItemStack.EMPTY, ItemStack.EMPTY, new ItemStack(Items.OAK_PLANKS)));

        CreateAndUploadPatternC2SPacket.handleForPlayer(request, player);

        helper.assertTrue(player.getInventory().countItem(AEItems.BLANK_PATTERN.asItem()) == 0, "应消耗一张空白样板");
        helper.assertTrue(encodedPatterns(player) == 1, "无网络时应将编码样板放入背包");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void invalidCraftingInputsRefundBlankPattern(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.getInventory().add(AEItems.BLANK_PATTERN.stack());
        var request = request(new ResourceLocation("minecraft", "stick"), List.of());

        CreateAndUploadPatternC2SPacket.handleForPlayer(request, player);

        helper.assertTrue(player.getInventory().countItem(AEItems.BLANK_PATTERN.asItem()) == 1, "编码失败应退还一张空白样板");
        helper.assertTrue(encodedPatterns(player) == 0, "编码失败时不应生成样板");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void missingRecipeDoesNotConsumeBlankPattern(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.getInventory().add(AEItems.BLANK_PATTERN.stack());
        var request = request(new ResourceLocation("extendedae_plus", "missing_test_recipe"), List.of());

        CreateAndUploadPatternC2SPacket.handleForPlayer(request, player);

        helper.assertTrue(player.getInventory().countItem(AEItems.BLANK_PATTERN.asItem()) == 1, "配方不存在时不应消耗空白样板");
        helper.assertTrue(encodedPatterns(player) == 0, "配方不存在时不应生成样板");
        helper.succeed();
    }

    private static CreateAndUploadPatternC2SPacket request(ResourceLocation id, List<ItemStack> inputs) {
        var original = new CreateAndUploadPatternC2SPacket(id, true, inputs, List.of(), false, false);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        CreateAndUploadPatternC2SPacket.encode(original, buffer);
        return CreateAndUploadPatternC2SPacket.decode(buffer);
    }

    private static int encodedPatterns(ServerPlayer player) {
        return (int) player.getInventory().items.stream().filter(PatternDetailsHelper::isEncodedPattern).count();
    }

    private static ServerPlayer player(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "pattern-tester"));
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new ServerGamePacketListenerImpl(level.getServer(), connection, player) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        return player;
    }
}
