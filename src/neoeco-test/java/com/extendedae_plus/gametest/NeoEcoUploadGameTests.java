package com.extendedae_plus.compat;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.PatternEncodingTerminalPart;
import cn.dancingsnow.neoecoae.api.ECOPatternInsertion;
import cn.dancingsnow.neoecoae.api.ECOPatternInsertionResult;
import cn.dancingsnow.neoecoae.api.ECOPreparedPattern;
import cn.dancingsnow.neoecoae.api.IECOPatternStorageService;
import com.extendedae_plus.compat.NeoECOAECompat.UploadOutcome;
import com.extendedae_plus.mixin.ae2.accessor.PatternEncodingTermMenuAccessor;
import com.extendedae_plus.util.uploadPattern.ProviderUploadUtil;
import com.google.common.collect.ImmutableSet;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class NeoEcoUploadGameTests {
    @GameTest(template = "machine_batch_test")
    public static void busMovesPatternWithoutRefund(GameTestHelper helper) {
        var scenario = new Scenario(helper, 1, insertion(ECOPatternInsertionResult.INSERTED, false, ItemStack.EMPTY));
        helper.assertTrue(scenario.upload() == UploadOutcome.INSERTED, "总线应接受样板");
        helper.assertTrue(scenario.encoded.getItem().isEmpty() && scenario.blank.getItem().isEmpty(), "实物转移不得返还空白样板");
        helper.assertTrue(scenario.calls == 1, "总线应收到一张样板");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void diskReturnsReportedReplacement(GameTestHelper helper) {
        var scenario = new Scenario(helper, 1, insertion(ECOPatternInsertionResult.INSERTED, true, AEItems.BLANK_PATTERN.stack()));
        helper.assertTrue(scenario.upload() == UploadOutcome.INSERTED, "磁盘应接受样板");
        helper.assertTrue(scenario.encoded.getItem().isEmpty() && scenario.blank.getItem().getCount() == 1,
                "磁盘吸收后应返还一张空白样板");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void duplicateReturnsEveryBlank(GameTestHelper helper) {
        var scenario = new Scenario(helper, 3, insertion(ECOPatternInsertionResult.ALREADY_PRESENT, false, ItemStack.EMPTY));
        helper.assertTrue(scenario.upload() == UploadOutcome.ALREADY_PRESENT, "重复样板应报告已存在");
        helper.assertTrue(scenario.encoded.getItem().isEmpty() && scenario.blank.getItem().getCount() == 3,
                "重复样板应按源栈数量返还空白样板");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void partialInsertionRetainsRemainingPatterns(GameTestHelper helper) {
        var scenario = new Scenario(helper, 3,
                insertion(ECOPatternInsertionResult.INSERTED, false, ItemStack.EMPTY),
                insertion(ECOPatternInsertionResult.NO_SPACE, false, ItemStack.EMPTY));
        helper.assertTrue(scenario.upload() == UploadOutcome.INSERTED, "部分写入后应停止回退");
        helper.assertTrue(scenario.calls == 2 && scenario.encoded.getItem().getCount() == 2,
                "部分写入后应仅扣除已接收的样板");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void replacementOverflowGoesToInventory(GameTestHelper helper) {
        var scenario = new Scenario(helper, 3, insertion(ECOPatternInsertionResult.ALREADY_PRESENT, false, ItemStack.EMPTY));
        scenario.blank.set(AEItems.BLANK_PATTERN.stack(63));
        helper.assertTrue(scenario.upload() == UploadOutcome.ALREADY_PRESENT, "重复样板应得到处理");
        helper.assertTrue(scenario.blank.getItem().getCount() == 64, "空白样板槽应先填满");
        int returned = 0;
        for (int i = 0; i < scenario.player.getInventory().getContainerSize(); i++) {
            var stack = scenario.player.getInventory().getItem(i);
            if (AEItems.BLANK_PATTERN.is(stack)) returned += stack.getCount();
        }
        helper.assertTrue(returned == 2, "超出槽位容量的空白样板应返回背包");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void fullInventoryDropsReplacement(GameTestHelper helper) {
        var scenario = new Scenario(helper, 2, insertion(ECOPatternInsertionResult.ALREADY_PRESENT, false, ItemStack.EMPTY));
        scenario.blank.set(AEItems.BLANK_PATTERN.stack(64));
        scenario.fillInventory();
        helper.assertTrue(scenario.upload() == UploadOutcome.ALREADY_PRESENT, "重复样板应得到处理");
        int dropped = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(scenario.player.blockPosition()).inflate(2))
                .stream().map(ItemEntity::getItem).filter(AEItems.BLANK_PATTERN::is).mapToInt(ItemStack::getCount).sum();
        helper.assertTrue(dropped == 2 && scenario.encoded.getItem().isEmpty(), "背包已满时应掉落全部替换物");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void cancelledTossKeepsDiskReplacementInEncodedSlot(GameTestHelper helper) {
        var scenario = new Scenario(helper, 1, insertion(ECOPatternInsertionResult.INSERTED, true, AEItems.BLANK_PATTERN.stack()));
        scenario.blank.set(AEItems.BLANK_PATTERN.stack(64));
        scenario.fillInventory();
        Consumer<ItemTossEvent> cancelToss = event -> {
            if (event.getPlayer() == scenario.player) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(cancelToss);
        try {
            helper.assertTrue(scenario.upload() == UploadOutcome.INSERTED, "磁盘写入应保持成功状态");
            helper.assertTrue(ItemStack.matches(scenario.encoded.getItem(), AEItems.BLANK_PATTERN.stack()),
                    "丢弃取消后，编码槽应保留一张空白样板");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancelToss);
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void rejectedDropRetainsOnlyUndeliveredReplacement(GameTestHelper helper) {
        var scenario = new Scenario(helper, 3, insertion(ECOPatternInsertionResult.ALREADY_PRESENT, false, ItemStack.EMPTY));
        scenario.blank.set(AEItems.BLANK_PATTERN.stack(63));
        scenario.fillInventory();
        Consumer<EntityJoinLevelEvent> rejectDrop = event -> {
            if (event.getEntity() instanceof ItemEntity item && AEItems.BLANK_PATTERN.is(item.getItem())
                    && item.blockPosition().distSqr(scenario.player.blockPosition()) <= 4) {
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(rejectDrop);
        try {
            helper.assertTrue(scenario.upload() == UploadOutcome.UNCERTAIN, "部分退款未交付时应保留剩余样板待确认");
            helper.assertTrue(scenario.blank.getItem().getCount() == 64
                            && PatternDetailsHelper.isEncodedPattern(scenario.encoded.getItem())
                            && scenario.encoded.getItem().getCount() == 2,
                    "实体加入世界失败后，编码槽应保留未完成退款的两张样板");
        } finally {
            NeoForge.EVENT_BUS.unregister(rejectDrop);
        }
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void unknownResultDoesNotConsumeSource(GameTestHelper helper) {
        var scenario = new Scenario(helper, 1, insertion(ECOPatternInsertionResult.UNCHANGED, false, ItemStack.EMPTY));
        helper.assertTrue(scenario.upload() == UploadOutcome.UNCERTAIN, "无法确认的结果应停止回退");
        helper.assertTrue(scenario.encoded.getItem().getCount() == 1 && scenario.blank.getItem().isEmpty(),
                "无法确认的结果不得修改源槽");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void missingReplacementDoesNotConsumeSource(GameTestHelper helper) {
        var scenario = new Scenario(helper, 1, insertion(ECOPatternInsertionResult.INSERTED, true, ItemStack.EMPTY));
        helper.assertTrue(scenario.upload() == UploadOutcome.UNCERTAIN, "容器未提供替换物时应停止回退");
        helper.assertTrue(scenario.encoded.getItem().getCount() == 1, "缺少替换物时应保留源样板");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void wrongReplacementCountDoesNotConsumeSource(GameTestHelper helper) {
        var disk = new Scenario(helper, 1, insertion(ECOPatternInsertionResult.INSERTED, true, AEItems.BLANK_PATTERN.stack(2)));
        helper.assertTrue(disk.upload() == UploadOutcome.UNCERTAIN && disk.encoded.getItem().getCount() == 1
                && disk.blank.getItem().isEmpty(), "容器返还数量错误时应保留源样板");
        var duplicate = new Scenario(helper, 3, insertion(ECOPatternInsertionResult.ALREADY_PRESENT, false, ItemStack.EMPTY));
        duplicate.refundCountOverride = 1;
        helper.assertTrue(duplicate.upload() == UploadOutcome.UNCERTAIN && duplicate.encoded.getItem().getCount() == 3
                && duplicate.blank.getItem().isEmpty(), "重复样板返还数量错误时应保留全部源样板");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void serviceFailureLeavesOtherNetworksAvailable(GameTestHelper helper) {
        var failed = new Scenario(helper, 1);
        helper.assertTrue(failed.upload() == UploadOutcome.UNCERTAIN && failed.encoded.getItem().getCount() == 1,
                "服务执行异常时应保留源样板待确认");
        var healthy = new Scenario(helper, 1, insertion(ECOPatternInsertionResult.INSERTED, false, ItemStack.EMPTY));
        helper.assertTrue(NeoECOAECompat.isAvailable() && healthy.upload() == UploadOutcome.INSERTED,
                "单个网络的上传异常不应停用其他网络的上传接口");
        helper.succeed();
    }

    @GameTest(template = "machine_batch_test")
    public static void uncertainMenuUploadBlocksRetryUntilSourceChanges(GameTestHelper helper) {
        var scenario = new Scenario(helper, 1,
                insertion(ECOPatternInsertionResult.UNCHANGED, false, ItemStack.EMPTY),
                insertion(ECOPatternInsertionResult.NO_TARGET, false, ItemStack.EMPTY));
        var node = (IGridNode) Proxy.newProxyInstance(NeoEcoUploadGameTests.class.getClassLoader(),
                new Class<?>[] { IGridNode.class }, (proxy, method, arguments) -> {
                    if (method.getName().equals("getGrid")) return scenario.grid;
                    if (method.getName().equals("isActive")) return false;
                    throw new AssertionError("未预期的网络节点调用：" + method.getName());
                });
        var pos = new BlockPos(2, 1, 2);
        helper.setBlock(pos, AEBlocks.CABLE_BUS.block());
        var cable = (CableBusBlockEntity) helper.getBlockEntity(pos);
        var terminal = new PatternEncodingTerminalPart(AEParts.PATTERN_ENCODING_TERMINAL.asItem()) {
            @Override
            public IGridNode getActionableNode() {
                return node;
            }
        };
        terminal.setPartHostInfo(Direction.NORTH, cable, cable);
        var menu = new PatternEncodingTermMenu(1, scenario.player.getInventory(), terminal);
        var encoded = ((PatternEncodingTermMenuAccessor) (Object) menu).eap$getEncodedPatternSlot();
        encoded.set(scenario.encoded.getItem().copy());

        helper.assertTrue(NeoECOAECompat.tryUploadFromEncodingMenu(scenario.player, menu) == UploadOutcome.UNCERTAIN,
                "结果不确定时应保留真实菜单中的源样板");
        helper.assertTrue(NeoECOAECompat.isUploadPending(menu) && scenario.calls == 1,
                "结果不确定时应记录编码槽和源栈");
        helper.assertTrue(NeoECOAECompat.tryUploadFromEncodingMenu(scenario.player, menu) == UploadOutcome.UNCERTAIN
                && !ProviderUploadUtil.uploadFromEncodingMenuByPriority(scenario.player, menu, null) && scenario.calls == 1,
                "同一源栈不得再次自动上传或回退到其他目标");

        var reopened = new PatternEncodingTermMenu(2, scenario.player.getInventory(), terminal);
        helper.assertTrue(NeoECOAECompat.isUploadPending(reopened)
                && !ProviderUploadUtil.uploadFromEncodingMenuByPriority(scenario.player, reopened, null) && scenario.calls == 1,
                "重新打开菜单后，共享编码槽中的源样板仍应处于待确认状态");
        ItemStack pending = encoded.getItem();
        reopened.encode();
        helper.assertTrue(encoded.getItem() == pending && NeoECOAECompat.isUploadPending(reopened),
                "重新编码不得覆盖待确认样板");
        var saved = new CompoundTag();
        var registries = helper.getLevel().registryAccess();
        terminal.getLogic().writeToNBT(saved, registries);
        var reloaded = new PatternEncodingTerminalPart(AEParts.PATTERN_ENCODING_TERMINAL.asItem());
        reloaded.setPartHostInfo(Direction.SOUTH, cable, cable);
        reloaded.getLogic().readFromNBT(saved, registries);
        helper.assertTrue(NeoECOAECompat.isUploadPending(reloaded.getLogic().getEncodedPatternInv()),
                "重新加载终端应恢复待确认状态");

        encoded.set(encoded.getItem().copy());
        helper.assertTrue(!NeoECOAECompat.isUploadPending(menu), "更换源栈后应解除保护");
        terminal.getLogic().writeToNBT(saved, registries);
        reloaded.getLogic().readFromNBT(saved, registries);
        helper.assertTrue(!NeoECOAECompat.isUploadPending(reloaded.getLogic().getEncodedPatternInv()),
                "更换源栈后重新保存不得恢复旧的待确认状态");
        helper.assertTrue(NeoECOAECompat.tryUploadFromEncodingMenu(scenario.player, menu) == UploadOutcome.NO_TARGET
                && scenario.calls == 2, "更换源栈后应允许再次尝试上传");
        helper.succeed();
    }

    private static ECOPatternInsertion insertion(ECOPatternInsertionResult result, boolean consumed, ItemStack replacement) {
        return new ECOPatternInsertion(result, consumed, replacement);
    }

    private static final class Scenario {
        private final ServerPlayer player;
        private final Slot encoded;
        private final Slot blank;
        private final IGrid grid;
        private final ArrayDeque<ECOPatternInsertion> results;
        private int calls;
        private int refundCountOverride = -1;

        private Scenario(GameTestHelper helper, int count, ECOPatternInsertion... results) {
            var level = helper.getLevel();
            var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "eco-test"), false);
            this.player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            new ServerGamePacketListenerImpl(level.getServer(), connection, player, cookie) {
                @Override
                public void send(Packet<?> packet, PacketSendListener listener) {}
            };
            var pos = helper.absolutePos(BlockPos.ZERO);
            this.player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
            var inventory = new SimpleContainer(2);
            this.encoded = new Slot(inventory, 0, 0, 0);
            this.blank = new Slot(inventory, 1, 0, 0);
            var pattern = PatternDetailsHelper.encodeProcessingPattern(
                    List.of(new GenericStack(AEItemKey.of(Items.IRON_INGOT), 1)),
                    List.of(new GenericStack(AEItemKey.of(Items.COMPASS), 1)));
            pattern.set(DataComponents.MAX_STACK_SIZE, 64);
            inventory.setItem(0, pattern.copyWithCount(count));
            this.results = new ArrayDeque<>(Arrays.asList(results));
            var service = (IECOPatternStorageService) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] { IECOPatternStorageService.class }, (proxy, method, arguments) -> {
                        if (method.getName().equals("insertPreparedPatternReporting")) {
                            var prepared = (ECOPreparedPattern) arguments[0];
                            helper.assertTrue(prepared.stack().getCount() == 1, "每次只能提交一张样板");
                            this.calls++;
                            return this.results.removeFirst();
                        }
                        if (method.getName().equals("blankPatternReplacementFor")) {
                            int replacementCount = this.refundCountOverride >= 0 ? this.refundCountOverride
                                    : ((ItemStack) arguments[0]).getCount();
                            return AEItems.BLANK_PATTERN.stack(replacementCount);
                        }
                        throw new AssertionError("未预期的 ECO 服务调用：" + method.getName());
                    });
            var crafting = (ICraftingService) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] { ICraftingService.class }, (proxy, method, arguments) -> {
                        if (method.getName().equals("getCpus") || method.getName().equals("getCraftables")) return ImmutableSet.of();
                        throw new AssertionError("未预期的合成服务调用：" + method.getName());
                    });
            this.grid = (IGrid) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { IGrid.class },
                    (proxy, method, arguments) -> {
                        if (method.getName().equals("getCraftingService")) return crafting;
                        if (method.getName().equals("getService") && arguments[0] == IECOPatternStorageService.class) return service;
                        throw new AssertionError("未预期的网络调用：" + method.getName());
                    });
        }

        private UploadOutcome upload() {
            return NeoECOAECompat.upload(player, encoded, blank, grid);
        }

        private void fillInventory() {
            var inventory = this.player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                inventory.setItem(i, new ItemStack(Items.STONE, 64));
            }
        }
    }
}
