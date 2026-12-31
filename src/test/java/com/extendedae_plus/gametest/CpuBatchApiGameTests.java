package com.extendedae_plus.gametest;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.api.smartDoubling.CpuBatchApi;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingHolder;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CpuBatchApiGameTests {
    @GameTest(template = "machine_batch_test", timeoutTicks = 600)
    public static void quoteRejectsInvalidInputsAndCannotBeReplayed(GameTestHelper helper) {
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var network = new BatchDispatchTestNetwork(helper, Blocks.BARREL, List.of(new GenericStack(iron, 2)),
                new GenericStack(AEItemKey.of(Items.COMPASS), 1), 6);
        var receiver = network.inputCapability(ForgeCapabilities.ITEM_HANDLER);
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            var provider = network.providerLogic();
            var pattern = provider.getAvailablePatterns().get(0);
            ((ISmartDoublingHolder) provider).eap$setPatternSmartDoublingLimit(pattern.getDefinition(), 2);
            var invalid = new KeyCounter();
            invalid.add(iron, 1);
            var refused = CpuBatchApi.quote(provider, pattern, 6);
            helper.assertTrue(refused != null && refused.copies() == 2, "报价应符合样板上限");
            helper.assertTrue(!refused.push(new KeyCounter[]{invalid}, 2)
                    && BatchDispatchTestNetwork.countItems(receiver, iron) == 0, "不完整输入不得写入目标");

            var single = new KeyCounter();
            single.add(iron, 2);
            helper.assertTrue(CpuBatchApi.quote(provider, pattern, 0) == null, "零份请求应回退到调用方");
            var limited = CpuBatchApi.quote(provider, pattern, 1);
            helper.assertTrue(limited != null && limited.copies() == 1, "报价不得超过 CPU 本轮允许的执行次数");
            helper.assertTrue(!limited.push(new KeyCounter[]{single}, 2)
                    && !limited.push(new KeyCounter[]{single}, 1)
                    && BatchDispatchTestNetwork.countItems(receiver, iron) == 0, "超额提交应失效且不得重放");

            var quote = CpuBatchApi.quote(provider, pattern, 6);
            helper.assertTrue(quote != null && quote.push(new KeyCounter[]{single}, 2), "有效报价应提交两份输入");
            helper.assertTrue(!quote.push(new KeyCounter[]{single}, 2) && single.get(iron) == 2
                    && BatchDispatchTestNetwork.countItems(receiver, iron) == 4, "重复提交不得写入或修改调用方的单份计数");

            SmartDoublingMode.set(provider.getConfigManager(), SmartDoublingMode.OFF);
            helper.assertTrue(CpuBatchApi.quote(provider, pattern, 6) == null, "关闭自动模式时应采用 CPU 的原生派发");
        }).thenSucceed();
    }
}
