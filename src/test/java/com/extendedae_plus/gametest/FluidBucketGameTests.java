package com.extendedae_plus.gametest;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.server.testworld.Plot;
import appeng.util.Platform;
import com.extendedae_plus.network.PullFromJeiOrCraftC2SPacket;
import com.extendedae_plus.util.wireless.WirelessTerminalLocator.LocatedTerminal;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("eap_machine_batch_test")
@PrefixGameTestTemplate(false)
public final class FluidBucketGameTests {
    private static final String TEMPLATE = "machine_batch_test";
    private static final AEItemKey BUCKET = AEItemKey.of(Items.BUCKET);
    private static final AEFluidKey WATER = AEFluidKey.of(Fluids.WATER);
    private static final AEFluidKey LAVA = AEFluidKey.of(Fluids.LAVA);

    private FluidBucketGameTests() {}

    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void filledBucketsConsumeNetworkResources(GameTestHelper helper) {
        var network = new TestNetwork(helper, 2, WATER, 2500, LAVA, 2000);
        var player = player(helper);
        helper.startSequence().thenWaitUntil(network::ready).thenExecute(() -> {
            pull(player, network.grid(), WATER);
            pull(player, network.grid(), LAVA);
            helper.assertTrue(player.getInventory().countItem(Items.WATER_BUCKET) == 1
                    && player.getInventory().countItem(Items.LAVA_BUCKET) == 1, "应将两种流体桶交付到背包");
            network.expect(BUCKET, 0);
            network.expect(WATER, 1500);
            network.expect(LAVA, 1000);
            pull(player, network.grid(), WATER);
            network.expect(WATER, 1500);
            helper.assertTrue(player.getInventory().countItem(Items.WATER_BUCKET) == 1, "空桶不足时不应提取流体");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void insufficientFluidOrFullInventoryDoNotConsumeBuckets(GameTestHelper helper) {
        var network = new TestNetwork(helper, 2, WATER, 999, LAVA, 1000);
        var player = player(helper);
        helper.startSequence().thenWaitUntil(network::ready).thenExecute(() -> {
            pull(player, network.grid(), WATER);
            network.expect(BUCKET, 2);
            network.expect(WATER, 999);
            for (int i = 0; i < player.getInventory().items.size(); i++) {
                player.getInventory().items.set(i, new ItemStack(Items.COBBLESTONE, 64));
            }
            pull(player, network.grid(), LAVA);
            network.expect(BUCKET, 2);
            network.expect(LAVA, 1000);
            helper.assertTrue(player.getInventory().countItem(Items.LAVA_BUCKET) == 0, "背包已满时不应生成流体桶");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void taggedFluidCannotBeConvertedToPlainBucket(GameTestHelper helper) {
        var tagged = WATER.toStack(1000);
        var tag = new CompoundTag();
        tag.putString("test", "retained");
        tagged.setTag(tag);
        var taggedWater = AEFluidKey.of(tagged);
        var network = new TestNetwork(helper, 1, taggedWater, 1000, LAVA, 1000);
        var player = player(helper);
        helper.startSequence().thenWaitUntil(network::ready).thenExecute(() -> {
            pull(player, network.grid(), taggedWater);
            network.expect(BUCKET, 1);
            network.expect(taggedWater, 1000);
            helper.assertTrue(player.getInventory().countItem(Items.WATER_BUCKET) == 0, "普通水桶无法保留流体标签时不得提取");
        }).thenSucceed();
    }

    private static void pull(ServerPlayer player, IGrid grid, AEFluidKey key) {
        var terminal = new LocatedTerminal(new ItemStack(Items.DIAMOND), stack -> {});
        PullFromJeiOrCraftC2SPacket.pullFluidOrCraft(player, terminal, grid, key);
    }

    private static ServerPlayer player(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "bucket-tester"));
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        return player;
    }

    private static final class TestNetwork {
        private final GameTestHelper helper;
        private final PatternProviderBlockEntity provider;
        private final AEFluidKey first;
        private final long firstAmount;

        TestNetwork(GameTestHelper helper, long buckets, AEFluidKey first, long firstAmount, AEFluidKey second, long secondAmount) {
            this.helper = helper;
            this.first = first;
            this.firstAmount = firstAmount;
            var level = helper.getLevel();
            var origin = helper.absolutePos(new BlockPos(1, 1, 1));
            var plot = new Plot(new ResourceLocation("eap_machine_batch_test", TEMPLATE));
            plot.cable("1 0 2");
            plot.creativeEnergyCell("1 0 1");
            var drive = plot.drive(new BlockPos(1, -1, 2));
            drive.addItemCell64k().add(BUCKET, buckets);
            var fluids = drive.addFluidCell64k();
            fluids.add(first, firstAmount);
            fluids.add(second, secondAmount);
            plot.block("2 0 2", AEBlocks.PATTERN_PROVIDER);
            plot.build(level, Platform.getFakePlayer(level, null), origin);
            provider = (PatternProviderBlockEntity) level.getBlockEntity(origin.offset(2, 0, 2));
        }

        IGrid grid() {
            return provider.getLogic().getGrid();
        }

        void ready() {
            helper.assertTrue(provider.getMainNode().isActive() && grid() != null, "测试网络应已供电");
            expect(first, firstAmount);
        }

        void expect(AEKey key, long amount) {
            long actual = grid().getStorageService().getInventory().getAvailableStacks().get(key);
            helper.assertTrue(actual == amount, "网络库存应为 " + amount + "，实际为 " + actual + "：" + key);
        }
    }
}
