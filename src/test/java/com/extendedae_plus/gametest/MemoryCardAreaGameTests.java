package com.extendedae_plus.gametest;

import appeng.api.implementations.items.IMemoryCard;
import appeng.api.parts.IPartHost;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import appeng.parts.crafting.PatternProviderPart;
import appeng.util.SettingsFrom;
import com.extendedae_plus.ae.MemoryCardArea;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.network.MemoryCardAreaC2SPacket;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("eap_machine_batch_test")
@PrefixGameTestTemplate(false)
public final class MemoryCardAreaGameTests {
    private static final String TEMPLATE = "machine_batch_test";
    private static final BlockPos SOURCE = new BlockPos(1, 1, 1);
    private static final BlockPos BLOCK = new BlockPos(2, 1, 2);
    private static final BlockPos PART = new BlockPos(4, 1, 2);

    private MemoryCardAreaGameTests() {}

    @GameTest(template = TEMPLATE)
    public static void mainHandAppliesSettingsToBlockAndPart(GameTestHelper helper) {
        testApply(helper, InteractionHand.MAIN_HAND, false);
    }

    @GameTest(template = TEMPLATE)
    public static void offHandAppliesSettingsToBlockAndPart(GameTestHelper helper) {
        testApply(helper, InteractionHand.OFF_HAND, false);
    }

    @GameTest(template = TEMPLATE)
    public static void mainHandAcceptsPartNamedCard(GameTestHelper helper) {
        testApply(helper, InteractionHand.MAIN_HAND, true);
    }

    @GameTest(template = TEMPLATE)
    public static void offHandAcceptsPartNamedCard(GameTestHelper helper) {
        testApply(helper, InteractionHand.OFF_HAND, true);
    }

    @GameTest(template = TEMPLATE)
    public static void changedCardAndInvalidSelectionAreRejected(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack card = configuredCard(helper, player);
        helper.setBlock(BLOCK, AEBlocks.PATTERN_PROVIDER.block());
        var target = (PatternProviderBlockEntity) helper.getBlockEntity(BLOCK);
        player.setItemInHand(InteractionHand.MAIN_HAND, card);
        var pos = helper.absolutePos(BLOCK);
        new MemoryCardAreaC2SPacket(InteractionHand.MAIN_HAND, pos, false).handleOnServer(player);
        player.setItemInHand(InteractionHand.MAIN_HAND, AEItems.MEMORY_CARD.stack());
        new MemoryCardAreaC2SPacket(InteractionHand.MAIN_HAND, pos, true).handleOnServer(player);
        helper.assertTrue(((ISmartDoublingHolder) target.getLogic()).eap$getSmartDoublingMode() == SmartDoublingMode.OFF,
                "选区建立后更换内存卡时不应应用配置");
        helper.assertTrue(MemoryCardArea.getSettings(player.getMainHandItem()) == null
                && !player.getMainHandItem().hasTag(), "读取空白内存卡不应修改其数据");
        helper.assertTrue(MemoryCardArea.isWithinLimit(BlockPos.ZERO, new BlockPos(15, 15, 15))
                && !MemoryCardArea.isWithinLimit(BlockPos.ZERO, new BlockPos(16, 0, 0))
                && !MemoryCardArea.isWithinLimit(new BlockPos(Integer.MIN_VALUE, 0, 0), new BlockPos(Integer.MAX_VALUE, 0, 0)),
                "选区边长应限制为 16 格且不受坐标溢出影响");
        helper.succeed();
    }

    private static void testApply(GameTestHelper helper, InteractionHand hand, boolean partName) {
        ServerPlayer player = player(helper);
        ItemStack card = configuredCard(helper, player);
        if (partName) {
            IMemoryCard memoryCard = (IMemoryCard) card.getItem();
            memoryCard.setMemoryCardContents(card, AEParts.PATTERN_PROVIDER.asItem().getDescriptionId(), memoryCard.getData(card));
        }
        helper.setBlock(BLOCK, AEBlocks.PATTERN_PROVIDER.block());
        var target = (PatternProviderBlockEntity) helper.getBlockEntity(BLOCK);
        helper.setBlock(PART, AEBlocks.CABLE_BUS.block());
        var host = (IPartHost) helper.getBlockEntity(PART);
        var part = (PatternProviderPart) host.addPart(AEParts.PATTERN_PROVIDER.asItem(), Direction.NORTH, player);
        helper.assertTrue(part != null, "测试应安装样板供应器面板");
        if (hand == InteractionHand.OFF_HAND) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND));
        player.setItemInHand(hand, card);

        new MemoryCardAreaC2SPacket(hand, helper.absolutePos(BLOCK), false).handleOnServer(player);
        new MemoryCardAreaC2SPacket(hand, helper.absolutePos(PART), true).handleOnServer(player);

        helper.assertTrue(((ISmartDoublingHolder) target.getLogic()).eap$getSmartDoublingMode() == SmartDoublingMode.LEGACY,
                "选区内的供应器方块应恢复内存卡配置");
        helper.assertTrue(((ISmartDoublingHolder) part.getLogic()).eap$getSmartDoublingMode() == SmartDoublingMode.LEGACY,
                "选区内的供应器面板应恢复内存卡配置");
        if (hand == InteractionHand.OFF_HAND) {
            helper.assertTrue(player.getMainHandItem().is(Items.DIAMOND), "副手批量配置不应替换主手物品");
        }
        helper.succeed();
    }

    private static ItemStack configuredCard(GameTestHelper helper, ServerPlayer player) {
        helper.setBlock(SOURCE, AEBlocks.PATTERN_PROVIDER.block());
        var source = (PatternProviderBlockEntity) helper.getBlockEntity(SOURCE);
        ((ISmartDoublingHolder) source.getLogic()).eap$setSmartDoublingMode(SmartDoublingMode.LEGACY);
        var data = new CompoundTag();
        source.exportSettings(SettingsFrom.MEMORY_CARD, data, player);
        ItemStack card = AEItems.MEMORY_CARD.stack();
        ((IMemoryCard) card.getItem()).setMemoryCardContents(card, AEBlocks.PATTERN_PROVIDER.asItem().getDescriptionId(), data);
        return card;
    }

    private static ServerPlayer player(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "memory-tester"));
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new ServerGamePacketListenerImpl(level.getServer(), connection, player) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        Vec3 position = Vec3.atCenterOf(helper.absolutePos(new BlockPos(3, 1, 0)));
        player.setPos(position.x, position.y, position.z);
        player.getAbilities().instabuild = true;
        return player;
    }
}
