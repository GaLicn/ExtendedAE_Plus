package com.extendedae_plus.mixin;

import com.extendedae_plus.util.ModCheckUtils;
import com.google.common.base.Suppliers;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.io.IOException;
import java.lang.reflect.ClassFileFormatVersion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public class ExtendedAEPlusMixinPlugin implements IMixinConfigPlugin {
	private static final String MIXIN_PACKAGE = "com.extendedae_plus.mixin.";
	private static final String NEOECOAE_STORAGE_API = "cn/dancingsnow/neoecoae/grid/storage/listing/";
	private static final String NEOECOAE_LEGACY_STORAGE_API = "cn/dancingsnow/neoecoae/storage/";
	private static final String NEOECOAE_STORAGE_MIXINS = MIXIN_PACKAGE + "neoecoae.storage.";
	private static final Set<String> LISTING_VERSION_METHODS = Set.of(
			"neoecoae$listingIdentity()Ljava/lang/Object;", "neoecoae$listingVersion()J");
	private static final Set<String> LISTING_DELTA_METHODS = Set.of(
			"neoecoae$listedAmount(Lappeng/api/stacks/AEKey;)J",
			"neoecoae$visitListingChanges(JJLjava/util/function/Consumer;)Z",
			"neoecoae$visitListingChanges(JJLjava/util/function/ObjLongConsumer;)Z");
	private static final Supplier<Boolean> NEOECOAE_LISTING_SUPPORTED =
			Suppliers.memoize(() -> supportsNeoECOAEListing(NEOECOAE_STORAGE_API));
	private static final Supplier<Boolean> NEOECOAE_LEGACY_LISTING_SUPPORTED =
			Suppliers.memoize(() -> supportsNeoECOAEListing(NEOECOAE_LEGACY_STORAGE_API));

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

	private static boolean isNeoECOAEPresent() {
		return isClassPresent("cn.dancingsnow.neoecoae.NeoECOAE");
	}

	public static boolean usesModernNeoECOAEListing() {
		return NEOECOAE_LISTING_SUPPORTED.get();
	}

	private static boolean supportsNeoECOAEListing(String apiPackage) {
		String versionInterface = apiPackage + "StorageListingVersion";
		String deltaInterface = apiPackage + "StorageListingDelta";
		try {
			var modFile = LoadingModList.get().getModFileById(ModCheckUtils.MODID_ECO).getFile();
			var version = readListingInterface(modFile.findResource(versionInterface + ".class"));
			int constantFlags = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;
			boolean hasUnknownVersion = version.fields.stream().anyMatch(field -> field.name.equals("UNKNOWN")
					&& field.desc.equals("J") && (field.access & constantFlags) == constantFlags
					&& Long.valueOf(Long.MIN_VALUE).equals(field.value));
			if (!hasUnknownVersion || !matchesListingInterface(version, versionInterface, List.of(),
					LISTING_VERSION_METHODS, Set.of())) {
				return false;
			}
			var delta = readListingInterface(modFile.findResource(deltaInterface + ".class"));
			return matchesListingInterface(delta, deltaInterface, List.of(versionInterface),
					LISTING_DELTA_METHODS, LISTING_VERSION_METHODS);
		} catch (IOException | RuntimeException | LinkageError ignored) {
			return false;
		}
	}

	private static ClassNode readListingInterface(Path path) throws IOException {
		try (var input = Files.newInputStream(path)) {
			var reader = new ClassReader(input);
			if (reader.readInt(0) != 0xCAFEBABE
					|| Integer.compareUnsigned(reader.readInt(4), ClassFileFormatVersion.latest().major()) > 0) {
				throw new IOException("Unsupported ECO listing class file: " + path);
			}
			var api = new ClassNode();
			reader.accept(api, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return api;
		}
	}

	private static boolean matchesListingInterface(ClassNode api, String name, List<String> parents,
	                                               Set<String> requiredMethods, Set<String> inheritedMethods) {
		int interfaceFlags = Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT;
		int typeMask = interfaceFlags | Opcodes.ACC_ANNOTATION | Opcodes.ACC_FINAL | Opcodes.ACC_ENUM;
		if (!name.equals(api.name) || !"java/lang/Object".equals(api.superName) || !parents.equals(api.interfaces)
				|| (api.access & typeMask) != interfaceFlags || api.permittedSubclasses != null) {
			return false;
		}
		var missing = new HashSet<>(requiredMethods);
		for (var method : api.methods) {
			String signature = method.name + method.desc;
			if (requiredMethods.contains(signature) || inheritedMethods.contains(signature)) {
				if ((method.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) != Opcodes.ACC_PUBLIC) {
					return false;
				}
				missing.remove(signature);
			} else if ((method.access & Opcodes.ACC_ABSTRACT) != 0) {
				return false;
			}
		}
		return missing.isEmpty();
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
		if (mixinClassName.startsWith(NEOECOAE_STORAGE_MIXINS)) {
			if (!ModCheckUtils.isECOLoading()) return false;
			boolean modern = usesModernNeoECOAEListing();
			return switch (mixinClassName.substring(NEOECOAE_STORAGE_MIXINS.length())) {
				case "InfinityCellListingApiMixin" -> modern;
				case "LegacyInfinityCellListingApiMixin" -> !modern && NEOECOAE_LEGACY_LISTING_SUPPORTED.get();
				default -> modern || NEOECOAE_LEGACY_LISTING_SUPPORTED.get();
			};
		}
		if (mixinClassName.startsWith(MIXIN_PACKAGE + "neoecoae.")) {
			// 新版 ECO 在自己的投料事务中处理虚拟卡记账，旧 api.me 实现类和 getLogic 已迁移。
			// 检测到新版兼容入口时停用旧访问器和完成回调；旧版 ECO 继续使用原兼容逻辑。
			if (!isNeoECOAEPresent() || isClassPresent(
					"cn.dancingsnow.neoecoae.compat.extendedaeplus.ECOExtendedAEPlusVirtualCrafting")
					|| isClassPresent("cn.dancingsnow.neoecoae.integration.extendedaeplus.ECOExtendedAEPlusVirtualCrafting")) {
				return false;
			}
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
