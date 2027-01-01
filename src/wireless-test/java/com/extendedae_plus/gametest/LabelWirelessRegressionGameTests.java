package com.extendedae_plus.gametest;

import appeng.core.definitions.AEItems;
import com.extendedae_plus.ae.wireless.LabelNetworkRegistry;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.content.wireless.LabeledWirelessTransceiverBlockEntity;
import com.extendedae_plus.content.wireless.WirelessTransceiverBlockEntity;
import com.extendedae_plus.hooks.WrenchHook;
import com.extendedae_plus.init.ModBlocks;
import com.extendedae_plus.menu.LabeledWirelessTransceiverMenu;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class LabelWirelessRegressionGameTests {
    private static final String TEMPLATE = "machine_batch_test";
    private static final String BATCH = "label_wireless";
    private static final BlockPos FIRST = new BlockPos(1, 2, 1);
    private static final BlockPos SECOND = new BlockPos(4, 2, 1);

    private LabelWirelessRegressionGameTests() {}

    @GameTest(template = TEMPLATE, batch = BATCH)
    public static void deletedNetworkStaysDeletedAcrossReload(GameTestHelper helper) {
        var first = placeEndpoint(helper, FIRST);
        var second = placeEndpoint(helper, SECOND);
        var registry = LabelNetworkRegistry.get(helper.getLevel());
        var label = "delete_" + first.getBlockPos().asLong();

        helper.startSequence().thenWaitUntil(() -> {
            helper.assertTrue(first.getGridNode() != null && second.getGridNode() != null, "标签端点应就绪");
        }).thenExecute(() -> {
            first.applyLabel(label);
            second.applyLabel(label);
            var original = registry.getNetwork(helper.getLevel(), label, null);
            long deletedChannel = original.channel();
            var saved = second.saveWithoutMetadata(helper.getLevel().registryAccess());
            helper.setBlock(SECOND, Blocks.AIR);
            helper.assertTrue(original.connectedEndpointCount() == 1, "另一端点移除后应仅保留一个连接");

            helper.assertTrue(registry.removeNetwork(helper.getLevel(), label, null), "应删除标签网络");
            helper.assertTrue(first.getFrequency() == 0 && first.getLabelForDisplay() == null,
                    "删除网络应同步清除已加载端点的绑定");
            helper.assertTrue(first.getGridNode().getConnections().isEmpty(), "删除网络应立即断开无线连接");

            first.applyLabel(label);
            helper.assertTrue(first.getFrequency() != deletedChannel, "同名网络重新创建时应分配新频道");
            var restored = placeEndpoint(helper, SECOND);
            restored.loadTag(saved, helper.getLevel().registryAccess());
        }).thenWaitUntil(() -> {
            var restored = (LabeledWirelessTransceiverBlockEntity) helper.getBlockEntity(SECOND);
            helper.assertTrue(restored.getGridNode() != null && restored.getFrequency() == 0 && restored.getLabelForDisplay() == null,
                    "带旧频道的端点重载时应清除绑定");
            var replacement = registry.getNetwork(helper.getLevel(), label, null);
            helper.assertTrue(replacement.connectedEndpointCount() == 1 && replacement.saveEndpoints().size() == 1,
                    "旧端点不得加入同名的新频道");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = BATCH)
    public static void labelMembershipFollowsOwnerAndDimensionScope(GameTestHelper helper) {
        var endpoint = placeEndpoint(helper, FIRST);
        var registry = LabelNetworkRegistry.get(helper.getLevel());
        var label = "migrate_" + endpoint.getBlockPos().asLong();
        var owner = UUID.randomUUID();

        helper.startSequence().thenWaitUntil(() -> {
            helper.assertTrue(endpoint.getGridNode() != null, "标签端点应就绪");
        }).thenExecute(() -> {
            endpoint.applyLabel(" " + label + " ");
            var original = registry.getNetwork(helper.getLevel(), label, null);
            endpoint.applyLabel("invalid label");
            helper.assertTrue(label.equals(endpoint.getLabelForDisplay()) && original.channel() == endpoint.getFrequency(),
                    "非法标签不得覆盖已有的规范化绑定");

            endpoint.setPlacerId(owner, "owner");
            var owned = registry.getNetwork(helper.getLevel(), label, owner);
            helper.assertTrue(endpoint.getFrequency() == owned.channel() && original.saveEndpoints().isEmpty()
                    && original.connectedEndpointCount() == 0 && owned.saveEndpoints().size() == 1,
                    "更换放置者时应迁移端点，旧网络不再引用该端点");

            boolean crossDimension = ModConfigs.WIRELESS_CROSS_DIM_ENABLE.get();
            try {
                ModConfigs.WIRELESS_CROSS_DIM_ENABLE.set(!crossDimension);
                registry.refreshLoadedEndpoints();
                var scoped = registry.getNetwork(helper.getLevel(), label, owner);
                helper.assertTrue(scoped.channel() == endpoint.getFrequency() && scoped.channel() != owned.channel()
                        && owned.connectedEndpointCount() == 0 && owned.saveEndpoints().isEmpty()
                        && scoped.connectedEndpointCount() == 1 && scoped.saveEndpoints().size() == 1,
                        "跨维设置切换时应迁移连接和持久化成员");
            } finally {
                ModConfigs.WIRELESS_CROSS_DIM_ENABLE.set(crossDimension);
                registry.refreshLoadedEndpoints();
            }
            helper.assertTrue(owned.channel() == endpoint.getFrequency() && owned.connectedEndpointCount() == 1,
                    "恢复跨维设置时应复用原频道");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, batch = BATCH)
    public static void labelMenuRequiresAuthorizedLiveEndpoint(GameTestHelper helper) {
        var endpoint = placeEndpoint(helper, FIRST);
        var pos = endpoint.getBlockPos();
        var owner = helper.makeMockPlayer(GameType.SURVIVAL);
        var visitor = helper.makeMockPlayer(GameType.SURVIVAL);
        owner.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        visitor.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);

        var menu = new LabeledWirelessTransceiverMenu(1, endpoint);
        helper.assertTrue(menu.getTarget(visitor, pos) == endpoint, "无归属设备应保留公开访问权限");
        endpoint.setPlacerId(owner.getUUID(), "owner");
        helper.assertTrue(menu.getTarget(owner, pos) == endpoint && menu.getTarget(visitor, pos) == null,
                "仅有归属权限的玩家可使用私有设备菜单");
        helper.assertTrue(menu.getTarget(owner, pos.above()) == null, "菜单不得提交到其他位置");

        owner.setPos(pos.getX() + 20, pos.getY(), pos.getZ());
        helper.assertTrue(!menu.stillValid(owner), "超出菜单交互距离时菜单应失效");
        owner.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        helper.setBlock(FIRST, Blocks.AIR);
        placeEndpoint(helper, FIRST);
        helper.assertTrue(!menu.stillValid(owner), "原位置换入新方块实体后旧菜单应失效");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, batch = BATCH)
    public static void frequencyEditRequiresSingleUseWrenchAuthorization(GameTestHelper helper) {
        helper.setBlock(FIRST, ModBlocks.WIRELESS_TRANSCEIVER.get());
        var endpoint = (WirelessTransceiverBlockEntity) helper.getBlockEntity(FIRST);
        var pos = endpoint.getBlockPos();
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "wrench-test"),
                ClientInformation.createDefault());
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 1.5);
        player.setItemInHand(InteractionHand.MAIN_HAND, AEItems.CERTUS_QUARTZ_WRENCH.stack());
        player.setShiftKeyDown(true);
        endpoint.setPlacerId(player.getUUID());
        helper.assertTrue(WrenchHook.takeFrequencyEditTarget(player, pos) == null, "未交互时应拒绝频率修改");
        WrenchHook.onPlayerLeftClickBlock(new LeftClickBlock(player, pos, Direction.SOUTH, LeftClickBlock.Action.START));
        helper.assertTrue(WrenchHook.takeFrequencyEditTarget(player, pos) == endpoint, "扳手应授权当前设备");
        helper.assertTrue(WrenchHook.takeFrequencyEditTarget(player, pos) == null, "同一次交互仅允许提交一次");
        WrenchHook.onPlayerLeftClickBlock(new LeftClickBlock(player, pos, Direction.SOUTH, LeftClickBlock.Action.START));
        helper.assertTrue(WrenchHook.takeFrequencyEditTarget(player, pos.above()) == null, "不得提交到其他位置");
        WrenchHook.onPlayerLeftClickBlock(new LeftClickBlock(player, pos, Direction.SOUTH, LeftClickBlock.Action.START));
        endpoint.setPlacerId(UUID.randomUUID());
        helper.assertTrue(WrenchHook.takeFrequencyEditTarget(player, pos) == null, "提交时应重新验证归属权限");
        endpoint.setPlacerId(player.getUUID());
        WrenchHook.onPlayerLeftClickBlock(new LeftClickBlock(player, pos, Direction.SOUTH, LeftClickBlock.Action.START));
        helper.setBlock(FIRST, Blocks.AIR);
        helper.setBlock(FIRST, ModBlocks.WIRELESS_TRANSCEIVER.get());
        helper.assertTrue(WrenchHook.takeFrequencyEditTarget(player, pos) == null, "替换设备后旧授权应失效");
        helper.succeed();
    }

    private static LabeledWirelessTransceiverBlockEntity placeEndpoint(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, ModBlocks.LABELED_WIRELESS_TRANSCEIVER.get());
        return (LabeledWirelessTransceiverBlockEntity) helper.getBlockEntity(pos);
    }
}
