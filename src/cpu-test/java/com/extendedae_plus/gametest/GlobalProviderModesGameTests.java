package com.extendedae_plus.gametest;

import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.server.testworld.Plot;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import com.extendedae_plus.content.controller.NetworkPatternControllerBlockEntity;
import com.extendedae_plus.init.ModBlocks;
import com.extendedae_plus.network.GlobalToggleProviderModesC2SPacket;
import com.extendedae_plus.network.GlobalToggleProviderModesC2SPacket.Operation;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class GlobalProviderModesGameTests {
    private static final String TEMPLATE = "machine_batch_test";

    @GameTest(template = TEMPLATE)
    public static void togglesAutoAndManualWithoutEnablingOffProviders(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = FakePlayerFactory.getMinecraft(level);
        var origin = helper.absolutePos(new BlockPos(1, 1, 1));
        var autoPos = new BlockPos(1, 0, 2);
        var manualPos = new BlockPos(2, 0, 2);
        var offPos = new BlockPos(3, 0, 2);
        var controllerPos = new BlockPos(4, 0, 1);
        var plot = new Plot(ResourceLocation.fromNamespaceAndPath("extendedae_plus", TEMPLATE));
        plot.cable("[1,3] 0 1");
        plot.creativeEnergyCell("1 0 0");
        plot.block(autoPos, AEBlocks.PATTERN_PROVIDER);
        plot.block(manualPos, AEBlocks.PATTERN_PROVIDER);
        plot.block(offPos, AEBlocks.PATTERN_PROVIDER);
        plot.block(controllerPos, ModBlocks.NETWORK_PATTERN_CONTROLLER.get());
        plot.build(level, player, origin);

        var auto = ((PatternProviderBlockEntity) level.getBlockEntity(origin.offset(autoPos))).getLogic();
        var manual = ((PatternProviderBlockEntity) level.getBlockEntity(origin.offset(manualPos))).getLogic();
        var off = ((PatternProviderBlockEntity) level.getBlockEntity(origin.offset(offPos))).getLogic();
        var controller = (NetworkPatternControllerBlockEntity) level.getBlockEntity(origin.offset(controllerPos));
        var autoSettings = auto.getConfigManager();
        var manualSettings = manual.getConfigManager();
        var offSettings = off.getConfigManager();
        SmartDoublingMode.set(autoSettings, SmartDoublingMode.MACHINE_AWARE);
        SmartDoublingMode.set(manualSettings, SmartDoublingMode.LEGACY);
        SmartDoublingMode.set(offSettings, SmartDoublingMode.OFF);
        autoSettings.putSetting(Settings.BLOCKING_MODE, YesNo.YES);
        var limits = (ISmartDoublingHolder) manual;
        limits.eap$setProviderSmartDoublingLimit(42);

        var packet = new GlobalToggleProviderModesC2SPacket(
                Operation.NOOP, Operation.NOOP, Operation.TOGGLE_DOUBLING_MODE, controller.getBlockPos());
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        GlobalToggleProviderModesC2SPacket decoded;
        try {
            GlobalToggleProviderModesC2SPacket.STREAM_CODEC.encode(buffer, packet);
            decoded = GlobalToggleProviderModesC2SPacket.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }

        helper.startSequence().thenWaitUntil(() -> {
            var node = controller.getGridNode(null);
            helper.assertTrue(node != null && node.getGrid().getMachines(PatternProviderBlockEntity.class).size() == 3,
                    "控制器应连接到三台样板供应器");
        }).thenExecute(() -> {
            decoded.handleOnServer(player);
            helper.assertTrue(SmartDoublingMode.get(autoSettings) == SmartDoublingMode.LEGACY, "自动模式应切换到手动模式");
            helper.assertTrue(SmartDoublingMode.get(manualSettings) == SmartDoublingMode.MACHINE_AWARE, "手动模式应切换到自动模式");
            helper.assertTrue(SmartDoublingMode.get(offSettings) == SmartDoublingMode.OFF, "关闭的供应器应保持关闭");

            decoded.handleOnServer(player);
            helper.assertTrue(SmartDoublingMode.get(autoSettings) == SmartDoublingMode.MACHINE_AWARE, "再次切换应恢复自动模式");
            helper.assertTrue(SmartDoublingMode.get(manualSettings) == SmartDoublingMode.LEGACY, "再次切换应恢复手动模式");
            helper.assertTrue(SmartDoublingMode.get(offSettings) == SmartDoublingMode.OFF, "再次切换时关闭的供应器应保持关闭");
            helper.assertTrue(autoSettings.getSetting(Settings.BLOCKING_MODE) == YesNo.YES, "切换模式应保留阻挡设置");
            helper.assertTrue(limits.eap$getProviderSmartDoublingLimit() == 42, "切换模式应保留供应器材料上限");
        }).thenSucceed();
    }
}
