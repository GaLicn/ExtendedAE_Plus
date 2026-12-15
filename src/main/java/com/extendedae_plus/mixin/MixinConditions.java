package com.extendedae_plus.mixin;

import com.extendedae_plus.util.ModCheckUtils;
import com.google.common.base.Suppliers;
import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;

/**
 * Mixin条件加载插件
 * 用于根据模组存在情况动态加载不同的Mixin
 */
public class MixinConditions implements IMixinConfigPlugin {
    private static final Supplier<Boolean> GTL_SNAPSHOT_SUPPORTED = Suppliers.memoize(MixinConditions::supportsGtlSnapshot);

    private static boolean supportsGtlSnapshot() {
        try {
            var mods = LoadingModList.get();
            if (mods == null) {
                return true;
            }
            var mod = mods.getModFileById("gtlcore");
            if (mod == null) {
                return false;
            }
            var marker = mod.getFile().findResource("org/gtlcore/gtlcore/integration/ae2/InventorySnapshotVersion.class");
            try (var ignored = Files.newInputStream(marker)) {
                return true;
            } catch (NoSuchFileException ignored) {
                return false;
            }
        } catch (IOException | RuntimeException | LinkageError ignored) {
            // 无法确认 GTL 快照能力时保留其库存接管及原生驱动器类型。
            return true;
        }
    }

    @Override
    public void onLoad(String mixinPackage) {
        // 初始化时调用
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (GTL_SNAPSHOT_SUPPORTED.get() && mixinClassName.equals("com.extendedae_plus.mixin.ae2.storage.StorageServiceListingMixin")) {
            return false;
        }
        try {
            // === MAE2 兼容 ===
            if (mixinClassName.contains("CraftingCPUClusterMixin")) {
                return !ModCheckUtils.isLoaded(ModCheckUtils.MODID_MAE2);
            }

            // === AAE 兼容 ===
            if (mixinClassName.startsWith("com.extendedae_plus.mixin.advancedae")) {
                return ModCheckUtils.isLoaded(ModCheckUtils.MODID_AAE);
            }

            // WTLib 兼容目标类只在 WTLib 存在时应用，避免伪目标解析触发硬依赖。
            if (mixinClassName.startsWith("com.extendedae_plus.mixin.ae2WTlib")) {
                return ModCheckUtils.isLoaded(ModCheckUtils.MODID_AE2WTLIB);
            }

            // === AppFlux 兼容 ===
            if (mixinClassName.startsWith("com.extendedae_plus.mixin.appflux")) {
                return ModCheckUtils.isLoaded(ModCheckUtils.MODID_APPFLUX);
            }

            if (mixinClassName.equals("com.extendedae_plus.mixin.emi.GTCEuPatternTerminalHandlerMixin")) {
                return ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)
                        && ModCheckUtils.isLoaded("gtceu");
            }

            // === EMI 兼容 ===
            if (mixinClassName.startsWith("com.extendedae_plus.mixin.emi.")) {
                return ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI);
            }

            // === JEI 兼容 ===
            if (mixinClassName.startsWith("com.extendedae_plus.mixin.jei.")) {
                return ModCheckUtils.isJeiIntegrationEnabled();
            }

            // === GuideME 版本兼容 ===
            if (mixinClassName.startsWith("com.extendedae_plus.mixin.guideme.")) {
                return ModCheckUtils.isLoadedAndLowerThan(ModCheckUtils.MODID_GUIDEME, "20.1.14");
            }

            return true;
        } catch (Exception e) {
            System.err.println("[ExtendedAE_Plus] 检查 Mixin 条件时出错: " + e.getMessage());
            return true; // 出错默认加载，避免意外禁用
        }
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        // 接受目标类
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        // 应用前调用
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        // 应用后调用
    }
}
