package com.extendedae_plus.gametest;

import appeng.api.config.Actionable;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.api.stacks.AEItemKey;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.util.AEColor;
import appeng.block.crafting.PatternProviderBlock;
import appeng.block.crafting.PushDirection;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.grid.AENetworkBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import appeng.helpers.InterfaceLogicHost;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.me.GridNode;
import appeng.parts.AEBasePart;
import com.extendedae_plus.ae.wireless.LabelNetworkRegistry;
import com.extendedae_plus.ae.wireless.WirelessMasterRegistry;
import com.extendedae_plus.api.bridge.CompatUpgradeProvider;
import com.extendedae_plus.api.bridge.IInterfaceWirelessLinkBridge;
import com.extendedae_plus.config.ModConfig;
import com.extendedae_plus.content.ae2.TagInventoryMEInterfaceBlockEntity;
import com.extendedae_plus.content.wireless.LabeledWirelessTransceiverBlockEntity;
import com.extendedae_plus.content.wireless.WirelessTransceiverBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.items.materials.ChannelCardItem;
import com.glodblock.github.extendedae.common.EPPItemAndBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;

import java.util.List;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WirelessGameTests {
    private static final String TEMPLATE = "machine_batch_test";
    private static final BlockPos MASTER = new BlockPos(1, 2, 1);
    private static final BlockPos SLAVE = new BlockPos(4, 2, 1);
    private static final BlockPos INTERFACE = new BlockPos(1, 2, 3);
    private static final BlockPos PROVIDER = new BlockPos(4, 2, 3);

    @GameTest(template = TEMPLATE)
    public static void masterReloadReconnectsSleepingHosts(GameTestHelper helper) {
        long frequency = helper.absolutePos(MASTER).asLong();
        helper.setBlock(SLAVE, ModBlocks.WIRELESS_TRANSCEIVER.get());
        var slave = (WirelessTransceiverBlockEntity) helper.getBlockEntity(SLAVE);
        slave.setFrequency(frequency);
        helper.setBlock(INTERFACE, AEBlocks.INTERFACE.block());
        helper.setBlock(PROVIDER, EPPItemAndBlock.EX_PATTERN_PROVIDER);
        var device = (InterfaceLogicHost) helper.getBlockEntity(INTERFACE);
        var provider = (PatternProviderLogicHost) helper.getBlockEntity(PROVIDER);
        var interfaceNode = (AENetworkBlockEntity) device;
        var providerNode = (AENetworkBlockEntity) provider;

        helper.startSequence().thenWaitUntil(() -> {
            helper.assertTrue(slave.getGridNode() != null && interfaceNode.getMainNode().isReady()
                    && providerNode.getMainNode().isReady(), "从端节点应先于主端就绪");
        }).thenExecute(() -> {
            installCard(helper, device.getUpgrades(), frequency);
            installCard(helper, ((CompatUpgradeProvider) provider.getLogic()).eap$getEffectiveUpgrades(), frequency);
            sleep(interfaceNode.getMainNode().getNode());
            sleep(providerNode.getMainNode().getNode());
            placeMaster(helper, frequency);
        }).thenWaitUntil(() -> {
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            checkLink(helper, slave.getGridNode(), master.getGridNode());
            checkLink(helper, interfaceNode.getMainNode().getNode(), master.getGridNode());
            checkLink(helper, providerNode.getMainNode().getNode(), master.getGridNode());
        }).thenExecute(() -> {
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            var oldNode = master.getGridNode();
            master.onChunkUnloaded();
            master.setRemoved();
            helper.assertTrue(master.getGridNode() == null && oldNode.getConnections().isEmpty(),
                    "主端卸载应清空旧节点");
            helper.assertTrue(slave.getGridNode().getConnections().isEmpty()
                    && interfaceNode.getMainNode().getNode().getConnections().isEmpty()
                    && providerNode.getMainNode().getNode().getConnections().isEmpty(), "从端应同步断开");
            sleep(interfaceNode.getMainNode().getNode());
            sleep(providerNode.getMainNode().getNode());
            master.clearRemoved();
            master.onLoad();
        }).thenWaitUntil(() -> {
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            checkLink(helper, slave.getGridNode(), master.getGridNode());
            checkLink(helper, interfaceNode.getMainNode().getNode(), master.getGridNode());
            checkLink(helper, providerNode.getMainNode().getNode(), master.getGridNode());
        }).thenExecute(() -> {
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            var saved = master.saveWithoutMetadata();
            var nodeData = saved.getCompound("wireless_node");
            nodeData.putBoolean("testReload", true);
            saved.put("wireless_node", nodeData);
            master.loadTag(saved);
            checkLink(helper, slave.getGridNode(), master.getGridNode());
            checkLink(helper, interfaceNode.getMainNode().getNode(), master.getGridNode());
            checkLink(helper, providerNode.getMainNode().getNode(), master.getGridNode());

            var invalidatedNode = (GridNode) master.getGridNode();
            invalidatedNode.destroy();
            helper.setBlock(MASTER, Blocks.AIR);
            try {
                invalidatedNode.getGrid();
            } catch (IllegalStateException expected) {
                return;
            }
            helper.fail("清理失效的无线连接时不应为已销毁节点创建网格");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void extendedPartsConnectAndReleaseTheirChannel(GameTestHelper helper) {
        long frequency = helper.absolutePos(MASTER).asLong();
        placeMaster(helper, frequency);
        BlockPos cable = new BlockPos(4, 2, 4);
        helper.setBlock(cable, AEBlocks.CABLE_BUS.block());
        var host = (IPartHost) helper.getBlockEntity(cable);
        host.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, null);
        List<AEBasePart> parts = List.of(
                addPart(host, EPPItemAndBlock.EX_INTERFACE_PART, Direction.DOWN),
                addPart(host, EPPItemAndBlock.OVERSIZE_INTERFACE_PART, Direction.UP),
                addPart(host, EPPItemAndBlock.EX_PATTERN_PROVIDER_PART, Direction.NORTH),
                addPart(host, EPPItemAndBlock.TAG_STORAGE_BUS, Direction.SOUTH),
                addPart(host, EPPItemAndBlock.MOD_STORAGE_BUS, Direction.WEST),
                addPart(host, EPPItemAndBlock.PRECISE_STORAGE_BUS, Direction.EAST));
        for (var part : parts) {
            installCard(helper, upgrades(part), frequency);
        }

        helper.startSequence().thenWaitUntil(() -> {
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            for (var part : parts) {
                checkLink(helper, part.getActionableNode(), master.getGridNode());
            }
        }).thenExecute(() -> {
            var cableBe = helper.getBlockEntity(cable);
            var saved = cableBe.saveWithoutMetadata();
            helper.setBlock(cable, Blocks.AIR);
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            helper.assertTrue(master.getGridNode().getConnections().isEmpty(), "拆除部件宿主应同步断开全部连接");
            helper.setBlock(cable, AEBlocks.CABLE_BUS.block());
            helper.getBlockEntity(cable).load(saved);
        }).thenWaitUntil(() -> {
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            var reloadedHost = (IPartHost) helper.getBlockEntity(cable);
            for (var side : Direction.values()) {
                var part = (AEBasePart) reloadedHost.getPart(side);
                helper.assertTrue(part != null, "重载应保留部件与升级卡");
                checkLink(helper, part.getActionableNode(), master.getGridNode());
            }
        }).thenExecute(() -> {
            var reloadedHost = (IPartHost) helper.getBlockEntity(cable);
            var part = (AEBasePart) reloadedHost.getPart(Direction.SOUTH);
            upgrades(part).clear();
            helper.assertTrue(!((IInterfaceWirelessLinkBridge) part).eap$isWirelessConnected(), "取出频道卡应立即断开");
            installCard(helper, upgrades(part), frequency);
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            checkLink(helper, part.getActionableNode(), master.getGridNode());
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void labeledTransceiverKeepsSavedEndpointOnUnload(GameTestHelper helper) {
        helper.setBlock(MASTER, ModBlocks.LABELED_WIRELESS_TRANSCEIVER.get());
        var endpoint = (LabeledWirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
        var registry = LabelNetworkRegistry.get(helper.getLevel());
        var label = "wireless_test_" + helper.absolutePos(MASTER).asLong();
        helper.startSequence().thenWaitUntil(() -> {
            helper.assertTrue(endpoint.getGridNode() != null, "标签收发器节点应就绪");
        }).thenExecute(() -> {
            endpoint.applyLabel(label);
            var network = registry.getNetwork(helper.getLevel(), label, null);
            var snapshot = registry.save(new CompoundTag());
            var channel = endpoint.getFrequency();
            registry.setDirty(false);
            endpoint.onChunkUnloaded();
            endpoint.setRemoved();
            helper.assertTrue(network.connectedEndpointCount() == 0, "卸载后在线端点数应为零");
            helper.assertTrue(!registry.isDirty() && snapshot.equals(registry.save(new CompoundTag())), "卸载应保留端点且不标脏");
            endpoint.clearRemoved();
            endpoint.onLoad();
            helper.runAfterDelay(5, () -> {
                helper.assertTrue(network.connectedEndpointCount() == 1 && endpoint.getFrequency() == channel,
                        "重载应恢复在线端点并保留原频率");
                helper.assertTrue(!registry.isDirty(), "重载持久化端点时无需重新保存");
                var tag = endpoint.saveWithoutMetadata();
                tag.putString("label", label + "_changed");
                endpoint.loadTag(tag);
                helper.assertTrue(network.connectedEndpointCount() == 0 && network.saveEndpoints().isEmpty(),
                        "运行中读取新标签时应注销旧端点");
                var current = registry.getNetwork(helper.getLevel(), label + "_changed", null);
                helper.assertTrue(current.connectedEndpointCount() == 1, "新标签应立即连接");
                registry.removeNetwork(helper.getLevel(), label + "_changed", null);
                endpoint.clearLabel();
                helper.assertTrue(endpoint.getGridNode().getConnections().isEmpty(), "删除标签后应安全清理失效连接");
                helper.succeed();
            });
        });
    }

    @GameTest(template = TEMPLATE)
    public static void advancedProviderConnectsAndReleasesItsChannel(GameTestHelper helper) {
        long frequency = helper.absolutePos(MASTER).asLong();
        placeMaster(helper, frequency);
        var block = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("advanced_ae:adv_pattern_provider"))
                .orElseThrow();
        helper.setBlock(PROVIDER, block);
        boolean neoEcoLoaded = ModList.get().isLoaded("neoecoae");
        if (neoEcoLoaded) {
            helper.setBlock(SLAVE, BuiltInRegistries.BLOCK.getOptional(new ResourceLocation("neoecoae:input_hatch"))
                    .orElseThrow());
            helper.assertTrue(helper.getBlockEntity(SLAVE) instanceof InterfaceLogicHost, "应加载 NeoEcoAE 流体输入舱");
        }
        helper.startSequence().thenWaitUntil(() -> {
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            var provider = (AENetworkBlockEntity) helper.getBlockEntity(PROVIDER);
            helper.assertTrue(master.getGridNode() != null && provider.getMainNode().isReady(), "主端与供应器应就绪");
        }).thenExecute(() -> {
            var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
            var provider = (AENetworkBlockEntity) helper.getBlockEntity(PROVIDER);
            var logic = (CompatUpgradeProvider) ((AdvPatternProviderLogicHost) provider).getLogic();
            var upgrades = logic.eap$getEffectiveUpgrades();
            installCard(helper, upgrades, frequency);
            checkLink(helper, provider.getMainNode().getNode(), master.getGridNode());
            upgrades.clear();
            helper.assertTrue(master.getGridNode().getConnections().isEmpty(), "移除高级供应器频道卡应立即断开");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void adjacentProviderSwitchesBetweenPhysicalAndWireless(GameTestHelper helper) {
        long frequency = helper.absolutePos(MASTER).asLong();
        var providerPos = MASTER.east();
        placeMaster(helper, frequency);
        helper.setBlock(providerPos, AEBlocks.PATTERN_PROVIDER.block());
        var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
        var provider = (PatternProviderBlockEntity) helper.getBlockEntity(providerPos);
        var upgrades = ((CompatUpgradeProvider) provider.getLogic()).eap$getEffectiveUpgrades();

        helper.startSequence().thenWaitUntil(() ->
                checkPhysicalLink(helper, provider.getMainNode().getNode(), master.getGridNode())
        ).thenExecute(() -> {
            installCard(helper, upgrades, frequency);
            checkPhysicalLink(helper, provider.getMainNode().getNode(), master.getGridNode());
            helper.setBlock(providerPos, provider.getBlockState().setValue(PatternProviderBlock.PUSH_DIRECTION,
                    PushDirection.WEST));
        }).thenWaitUntil(() ->
                checkLink(helper, provider.getMainNode().getNode(), master.getGridNode())
        ).thenExecute(() -> {
            helper.setBlock(providerPos, provider.getBlockState().setValue(PatternProviderBlock.PUSH_DIRECTION,
                    PushDirection.ALL));
            checkPhysicalLink(helper, provider.getMainNode().getNode(), master.getGridNode());
            upgrades.clear();
            checkPhysicalLink(helper, provider.getMainNode().getNode(), master.getGridNode());
            helper.setBlock(providerPos, provider.getBlockState().setValue(PatternProviderBlock.PUSH_DIRECTION,
                    PushDirection.WEST));
        }).thenExecuteAfter(3, () -> {
            var node = provider.getMainNode().getNode();
            helper.assertTrue(node.getConnections().stream()
                    .noneMatch(connection -> connection.getOtherSide(node) == master.getGridNode()),
                    "取出频道卡后断开有线连接应保持两端独立");
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void removingChannelCardPreservesIndependentVirtualConnection(GameTestHelper helper) {
        long frequency = helper.absolutePos(MASTER).asLong();
        placeMaster(helper, frequency);
        helper.setBlock(PROVIDER, AEBlocks.PATTERN_PROVIDER.block());
        var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
        var provider = (PatternProviderBlockEntity) helper.getBlockEntity(PROVIDER);

        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(
                provider.getMainNode().isReady() && master.getGridNode() != null, "节点应已就绪")
        ).thenExecute(() -> {
            var node = provider.getMainNode().getNode();
            var unrelated = GridHelper.createConnection(node, master.getGridNode());
            var upgrades = ((CompatUpgradeProvider) provider.getLogic()).eap$getEffectiveUpgrades();
            installCard(helper, upgrades, frequency);
            upgrades.clear();
            helper.assertTrue(node.getConnections().contains(unrelated), "频道卡只能解除自己建立的虚拟连接");
            unrelated.destroy();
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void wirelessConfigRefreshUpdatesMastersAndSlavesTogether(GameTestHelper helper) {
        long frequency = helper.absolutePos(MASTER).asLong();
        placeMaster(helper, frequency);
        helper.setBlock(SLAVE, ModBlocks.WIRELESS_TRANSCEIVER.get());
        var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
        var slave = (WirelessTransceiverBlockEntity) helper.getBlockEntity(SLAVE);
        slave.setFrequency(frequency);

        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(
                slave.getGridNode() != null && master.getGridNode() != null, "节点应已就绪")
        ).thenExecute(() -> {
            var config = ModConfig.INSTANCE;
            boolean crossDimension = config.wirelessCrossDimEnable;
            double maxRange = config.wirelessMaxRange;
            try {
                config.wirelessCrossDimEnable = true;
                WirelessMasterRegistry.refreshIfRequested();
                checkLink(helper, slave.getGridNode(), master.getGridNode());

                config.wirelessCrossDimEnable = false;
                config.wirelessMaxRange = 2;
                WirelessMasterRegistry.refreshIfRequested();
                helper.assertTrue(slave.getGridNode().getConnections().isEmpty(), "超距从端应在配置刷新时断开");

                config.wirelessMaxRange = 8;
                WirelessMasterRegistry.refreshIfRequested();
                checkLink(helper, slave.getGridNode(), master.getGridNode());
            } finally {
                config.wirelessCrossDimEnable = crossDimension;
                config.wirelessMaxRange = maxRange;
                WirelessMasterRegistry.refreshIfRequested();
            }
        }).thenSucceed();
    }

    @GameTest(template = TEMPLATE)
    public static void tagInventoryKeepsSlotsStableDuringExtraction(GameTestHelper helper) {
        helper.setBlock(MASTER, ModBlocks.TAG_INVENTORY_ME_INTERFACE.get());
        helper.setBlock(MASTER.west(), AEBlocks.CREATIVE_ENERGY_CELL.block());
        helper.setBlock(MASTER.east(), AEBlocks.DRIVE.block());
        var endpoint = (TagInventoryMEInterfaceBlockEntity) helper.getBlockEntity(MASTER);
        var drive = helper.getBlockEntity(MASTER.east()).getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH)
                .orElseThrow(() -> new IllegalStateException("驱动器应提供存储元件插槽"));
        helper.assertTrue(drive.insertItem(0, AEItems.ITEM_CELL_1K.stack(), false).isEmpty(),
                "驱动器应接受测试存储元件");
        endpoint.setTagFilters("", "c:extendedae_plus_test_excluded");
        var handler = endpoint.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH).orElseThrow(IllegalStateException::new);

        helper.startSequence().thenWaitUntil(() -> {
            helper.assertTrue(endpoint.getActionableNode() != null && endpoint.getActionableNode().isActive(),
                    "标签接口应已通电并获得频道");
        }).thenExecute(() -> {
            var inventory = endpoint.getActionableNode().getGrid().getStorageService().getInventory();
            var source = IActionSource.empty();
            for (var item : List.of(Items.STONE, Items.DIRT)) {
                inventory.insert(AEItemKey.of(item), 5, Actionable.MODULATE, source);
            }
        }).thenWaitUntil(() -> {
            helper.assertTrue(handler.getSlots() == 2, "标签接口应显示两种匹配物品");
        }).thenExecute(() -> {
            ItemStack second = handler.getStackInSlot(1);
            helper.assertTrue(handler.extractItem(0, 3, true).getCount() == 3 && handler.getStackInSlot(0).getCount() == 5,
                    "模拟提取应保持数量");
            helper.assertTrue(handler.extractItem(0, 3, false).getCount() == 3 && handler.getStackInSlot(0).getCount() == 2,
                    "实际提取应扣减同 tick 的显示数量");
            helper.assertTrue(handler.extractItem(0, 10, false).getCount() == 2 && handler.getStackInSlot(0).isEmpty(),
                    "部分提取耗尽后应保留空槽");
            var otherSide = endpoint.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.SOUTH).orElseThrow(IllegalStateException::new);
            helper.assertTrue(otherSide.getSlots() == 2 && ItemStack.matches(second, otherSide.getStackInSlot(1)),
                    "所有方向应共享槽位索引");
        }).thenExecuteAfter(2, () -> {
            helper.assertTrue(handler.getSlots() == 1, "下一 tick 应重新扫描并移除耗尽槽位");
            endpoint.setTagFilters("", "");
            helper.assertTrue(handler.getSlots() == 0, "编辑过滤条件应使当前快照失效");
        }).thenSucceed();
    }

    private static void sleep(IGridNode node) {
        node.getGrid().getTickManager().sleepDevice(node);
    }

    private static void placeMaster(GameTestHelper helper, long frequency) {
        helper.setBlock(MASTER, ModBlocks.WIRELESS_TRANSCEIVER.get());
        var master = (WirelessTransceiverBlockEntity) helper.getBlockEntity(MASTER);
        master.setFrequency(frequency);
        master.setMasterMode(true);
    }

    private static void checkLink(GameTestHelper helper, IGridNode slave, IGridNode master) {
        helper.assertTrue(slave != null && master != null, "无线节点应就绪");
        long count = slave.getConnections().stream().filter(connection -> !connection.isInWorld()
                && connection.getOtherSide(slave) == master && master.getConnections().contains(connection)).count();
        helper.assertTrue(count == 1, "从端应与主端建立且仅建立一条无线连接，实际数量 " + count);
    }

    private static void checkPhysicalLink(GameTestHelper helper, IGridNode slave, IGridNode master) {
        helper.assertTrue(slave != null && master != null, "相邻节点应已就绪");
        var links = slave.getConnections().stream().filter(connection -> connection.getOtherSide(slave) == master)
                .toList();
        helper.assertTrue(links.size() == 1 && links.get(0).isInWorld(), "相邻节点应具有唯一的实体连接");
    }

    private static AEBasePart addPart(IPartHost host, IPartItem<?> item, Direction side) {
        return (AEBasePart) host.addPart(item, side, null);
    }

    private static IUpgradeInventory upgrades(AEBasePart part) {
        if (part instanceof PatternProviderLogicHost provider) {
            return ((CompatUpgradeProvider) provider.getLogic()).eap$getEffectiveUpgrades();
        }
        return ((IUpgradeableObject) part).getUpgrades();
    }

    private static void installCard(GameTestHelper helper, IUpgradeInventory upgrades, long frequency) {
        ItemStack card = ModItems.CHANNEL_CARD.get().getDefaultInstance();
        ChannelCardItem.setChannel(card, frequency);
        helper.assertTrue(upgrades.addItems(card).isEmpty(), "宿主应允许安装频道卡");
    }
}
