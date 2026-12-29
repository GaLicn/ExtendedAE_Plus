package com.extendedae_plus.gametest;

import com.extendedae_plus.compat.NeoECOAECompat;
import com.extendedae_plus.mixin.ExtendedAEPlusMixinPlugin;
import com.extendedae_plus.util.ModCheckUtils;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.Map;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class NeoEcoPresenceGameTests {
    @GameTest(template = "machine_batch_test")
    public static void optionalCompatibilityMatchesInstalledVersion(GameTestHelper helper) throws ClassNotFoundException {
        String profile = System.getProperty("extendedaeplus.test.ecoProfile");
        helper.assertTrue(ModCheckUtils.isECOLoading() == !"absent".equals(profile), "NeoECOAE 加载状态不符合测试配置");
        helper.assertTrue(NeoECOAECompat.isAvailable() == ("api".equals(profile) || "disk".equals(profile)), "上报式上传接口检测结果不正确");
        boolean legacy = new ExtendedAEPlusMixinPlugin().shouldApplyMixin("unused",
                "com.extendedae_plus.mixin.neoecoae.accessor.ECOCraftingCPULogicAccessor");
        helper.assertTrue(legacy == Boolean.getBoolean("extendedaeplus.test.ecoLegacyMixin"), "旧版 Mixin 守卫结果不正确");
        if (legacy) {
            var targets = Map.of(
                    "cn.dancingsnow.neoecoae.api.me.ECOCraftingCPULogic",
                    "com.extendedae_plus.mixin.neoecoae.accessor.ECOCraftingCPULogicAccessor",
                    "cn.dancingsnow.neoecoae.api.me.ExecutingCraftingJob",
                    "com.extendedae_plus.mixin.neoecoae.accessor.ECOExecutingCraftingJobAccessor",
                    "cn.dancingsnow.neoecoae.api.me.ExecutingCraftingJob$TaskProgress",
                    "com.extendedae_plus.mixin.neoecoae.accessor.ECOTaskProgressAccessor");
            for (var target : targets.entrySet()) {
                Class<?> actual = Class.forName(target.getKey(), false, NeoEcoPresenceGameTests.class.getClassLoader());
                helper.assertTrue(Arrays.stream(actual.getInterfaces()).anyMatch(type -> type.getName().equals(target.getValue())),
                        "旧版 ECO 访问器未应用到目标类：" + target.getKey());
            }
            Class<?> provider = Class.forName("appeng.helpers.patternprovider.PatternProviderLogic",
                    false, NeoEcoPresenceGameTests.class.getClassLoader());
            helper.assertTrue(Arrays.stream(provider.getDeclaredMethods())
                    .anyMatch(method -> method.getName().contains("neoecoaeVirtualCompletion")),
                    "旧版 ECO 虚拟合成 Mixin 未应用");
        }
        helper.succeed();
    }
}
