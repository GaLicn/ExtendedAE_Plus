package com.extendedae_plus.gametest;

import appbot.ae2.ManaKey;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import vazkii.botania.common.block.block_entity.mana.ManaPoolBlockEntity;

import static com.extendedae_plus.gametest.AppliedResourceBatchGameTests.assertBatch;
import static com.extendedae_plus.gametest.AppliedResourceBatchGameTests.assertTail;
import static com.extendedae_plus.gametest.AppliedResourceBatchGameTests.network;
import static com.extendedae_plus.gametest.BatchDispatchTestNetwork.TEMPLATE;

@GameTestHolder(MachineBatchTestMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BotaniaBatchGameTests {
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void manaBatchesIntoDilutedPool(GameTestHelper helper) {
        var network = network(helper, "botania", "diluted_pool", ManaKey.KEY, 200, "appbot", "mana_storage_cell_64k");
        var pool = (ManaPoolBlockEntity) network.target();
        helper.startSequence().thenWaitUntil(network::awaitPlan).thenExecute(() -> {
            pool.receiveMana(pool.getMaxMana() - pool.getCurrentMana() - 750);
            assertBatch(helper, network, pool::getCurrentMana, 200);
            pool.receiveMana(-1_000);
            assertTail(helper, network, pool::getCurrentMana, 200, 5);
        }).thenSucceed();
    }
}
