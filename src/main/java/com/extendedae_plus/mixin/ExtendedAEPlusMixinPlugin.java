package com.extendedae_plus.mixin;

import com.extendedae_plus.util.ModCheckUtils;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ExtendedAEPlusMixinPlugin implements IMixinConfigPlugin {
	private static final Logger LOGGER = LoggerFactory.getLogger("extendedae_plus/mixin");
	private static final String MIXIN_PACKAGE = "com.extendedae_plus.mixin.";
	private static final String ECO_API = "cn.dancingsnow.neoecoae.api.me.";
	private static final Set<String> LEGACY_ECO_VERSIONS = Set.of("21.2.0-beta1", "21.2.0-beta2", "21.2.0-beta3");

	private static final String CRAFT_CONFIRM_MENU_GO_BACK_MIXIN =
			MIXIN_PACKAGE + "ae2.menu.CraftConfirmMenuGoBackMixin";
	private static final String CRAFTING_CPU_CLUSTER_MIXIN =
			MIXIN_PACKAGE + "ae2.CraftingCPUClusterMixin";
	private static final String PATTERN_PROVIDER_LOGIC_CONTAINS_REDIRECT_MIXIN =
			MIXIN_PACKAGE + "ae2.autopattern.PatternProviderLogicContainsRedirectMixin";
	private static final String ADV_PATTERN_PROVIDER_LOGIC_CONTAINS_REDIRECT_MIXIN =
			MIXIN_PACKAGE + "ae2.autopattern.AdvPatternProviderLogicContainsRedirectMixin";

	/**
	 * 类探测结果缓存。shouldApplyMixin 对每个 mixin 条目都会调用，NeoForge 上还可能并行；
	 * Class.forName 失败要构造异常并填充栈，代价不低，同一类名只应探测一次。
	 */
	private static final Map<String, Boolean> CLASS_PRESENCE = new ConcurrentHashMap<>();

	private static boolean isClassPresent(String className) {
		return CLASS_PRESENCE.computeIfAbsent(className, name -> {
			try {
				ClassLoader cl = Thread.currentThread().getContextClassLoader();
				Class.forName(name, false, cl);
				return true;
			} catch (ClassNotFoundException | LinkageError ignored) {
				// 类不存在，或类存在但依赖缺失（NoClassDefFoundError）；initialize=false 不会执行静态初始化。
				return false;
			}
		});
	}

	private static boolean isAdvancedAePresent() {
		return isClassPresent("net.pedroksl.advanced_ae.AdvancedAE");
	}

	private static boolean isUfoPresent() {
		return isClassPresent("com.raishxn.ufo.UfoMod");
	}

	private static boolean isBiggerAePresent() {
		return isClassPresent("cn.dancingsnow.bigger_ae2.BiggerAE2Mod");
	}

	private static boolean isExpandedAePresent() {
		return isClassPresent("lu.kolja.expandedae.ExpandedAE");
	}

	private static boolean isAppfluxPresent() {
		return isClassPresent("com.glodblock.github.appflux.AppFlux");
	}

	private static final class LegacyEcoMixinSupport {
		private static final boolean AVAILABLE = check();

		private static boolean check() {
			var modList = LoadingModList.get();
			if (modList == null) return false;
			String version = modList.getMods().stream()
					.filter(mod -> ModCheckUtils.MODID_ECO.equals(mod.getModId()))
					.map(mod -> mod.getVersion().toString())
					.findFirst().orElse("");
			if (!LEGACY_ECO_VERSIONS.contains(version)) return false;
			try {
				var provider = MixinService.getService().getBytecodeProvider();
				ClassNode cpu = provider.getClassNode(ECO_API + "ECOCraftingCPU");
				ClassNode logic = provider.getClassNode(ECO_API + "ECOCraftingCPULogic");
				ClassNode job = provider.getClassNode(ECO_API + "ExecutingCraftingJob");
				ClassNode progress = provider.getClassNode(ECO_API + "ExecutingCraftingJob$TaskProgress");
				boolean compatible = isConcrete(cpu) && isConcrete(logic) && isConcrete(job)
						&& hasMethod(cpu, "getLogic", "()Lcn/dancingsnow/neoecoae/api/me/ECOCraftingCPULogic;", true)
						&& hasField(logic, "job", "Lcn/dancingsnow/neoecoae/api/me/ExecutingCraftingJob;")
						&& hasMethod(logic, "finishJob", "(Z)V", false)
						&& hasField(job, "tasks", "Ljava/util/Map;")
						&& hasField(progress, "value", "J");
				if (!compatible) LOGGER.warn("NeoECOAE {} 的旧版虚拟合成结构不兼容，已停用相关 Mixin", version);
				return compatible;
			} catch (Exception | LinkageError failure) {
				LOGGER.warn("无法检查 NeoECOAE {} 的旧版虚拟合成结构，已停用相关 Mixin", version, failure);
				return false;
			}
		}

		private static boolean isConcrete(ClassNode node) {
			return (node.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0;
		}

		private static boolean hasField(ClassNode node, String name, String descriptor) {
			return node.fields.stream().anyMatch(field -> field.name.equals(name) && field.desc.equals(descriptor)
					&& (field.access & Opcodes.ACC_STATIC) == 0);
		}

		private static boolean hasMethod(ClassNode node, String name, String descriptor, boolean requirePublic) {
			return node.methods.stream().anyMatch(method -> method.name.equals(name) && method.desc.equals(descriptor)
					&& (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) == 0
					&& (!requirePublic || (method.access & Opcodes.ACC_PUBLIC) != 0));
		}
	}

	private static boolean isAe2WtLibPresent() {
		return isClassPresent("de.mari_023.ae2wtlib.api.registration.WTDefinition");
	}

	@Override
	public void onLoad(String mixinPackage) { }

	@Override
	public String getRefMapperConfig() { return null; }

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		// 先按包前缀短路，命中才做类探测：本配置有上百条 mixin，
		// 把探测放在前缀判断之前会让每条 entry 都跑一遍无关的类查找。
		if (mixinClassName.startsWith(MIXIN_PACKAGE + "ae2WTlib.") && !isAe2WtLibPresent()) {
			return false;
		}
		if (mixinClassName.startsWith(MIXIN_PACKAGE + "appflux.") && !isAppfluxPresent()) {
			return false;
		}
		if ((mixinClassName.startsWith(MIXIN_PACKAGE + "jei.") || mixinClassName.equals(CRAFT_CONFIRM_MENU_GO_BACK_MIXIN))
				&& !ModCheckUtils.isJeiIntegrationEnabled()) {
			return false;
		}
		if (mixinClassName.startsWith(MIXIN_PACKAGE + "emi.")
				&& !ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
			return false;
		}
		if (mixinClassName.startsWith(MIXIN_PACKAGE + "advancedae.") && !isAdvancedAePresent()) {
			return false;
		}
		if (mixinClassName.startsWith(MIXIN_PACKAGE + "neoecoae.")) {
			// 旧兼容逻辑仅适用于已核实的具体实现，并须检查全部访问器目标的字节码结构。
			return LegacyEcoMixinSupport.AVAILABLE;
		}
		if (mixinClassName.equals(CRAFTING_CPU_CLUSTER_MIXIN) && (isUfoPresent() || isBiggerAePresent())) {
			return false;
		}
		if ((mixinClassName.equals(PATTERN_PROVIDER_LOGIC_CONTAINS_REDIRECT_MIXIN)
				|| mixinClassName.equals(ADV_PATTERN_PROVIDER_LOGIC_CONTAINS_REDIRECT_MIXIN))
				&& isExpandedAePresent()) {
			return false;
		}
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

	@Override
	public List<String> getMixins() {return null;}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
