package com.extendedae_plus.gametest;

import com.extendedae_plus.ae.wireless.LabelNetworkRegistry;
import com.extendedae_plus.config.ModConfig;
import com.extendedae_plus.content.wireless.LabeledWirelessTransceiverBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import com.extendedae_plus.menu.LabeledWirelessTransceiverMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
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
            var saved = second.saveWithoutMetadata();
            helper.setBlock(SECOND, Blocks.AIR);
            helper.assertTrue(original.connectedEndpointCount() == 1, "另一端点移除后应仅保留一个连接");

            helper.assertTrue(registry.removeNetwork(helper.getLevel(), label, null), "应删除标签网络");
            helper.assertTrue(first.getFrequency() == 0 && first.getLabelForDisplay() == null,
                    "删除网络应同步清除已加载端点的绑定");
            helper.assertTrue(first.getGridNode().getConnections().isEmpty(), "删除网络应立即断开无线连接");

            first.applyLabel(label);
            helper.assertTrue(first.getFrequency() != deletedChannel, "同名网络重新创建时应分配新频道");
            var restored = placeEndpoint(helper, SECOND);
            restored.load(saved);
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

            boolean crossDimension = ModConfig.INSTANCE.wirelessCrossDimEnable;
            try {
                ModConfig.INSTANCE.wirelessCrossDimEnable = !crossDimension;
                registry.refreshLoadedEndpoints();
                var scoped = registry.getNetwork(helper.getLevel(), label, owner);
                helper.assertTrue(scoped.channel() == endpoint.getFrequency() && scoped.channel() != owned.channel()
                        && owned.connectedEndpointCount() == 0 && owned.saveEndpoints().isEmpty()
                        && scoped.connectedEndpointCount() == 1 && scoped.saveEndpoints().size() == 1,
                        "跨维设置切换时应迁移连接和持久化成员");
            } finally {
                ModConfig.INSTANCE.wirelessCrossDimEnable = crossDimension;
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
        var owner = helper.makeMockPlayer();
        var visitor = helper.makeMockPlayer();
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

    private static LabeledWirelessTransceiverBlockEntity placeEndpoint(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, ModBlocks.LABELED_WIRELESS_TRANSCEIVER.get());
        return (LabeledWirelessTransceiverBlockEntity) helper.getBlockEntity(pos);
    }
}
