package com.extendedae_plus;

import com.extendedae_plus.client.DollBounceRenderer;
import com.extendedae_plus.client.ModKeybindings;
import com.extendedae_plus.client.BlackHoleShaderReloadListener;
import com.extendedae_plus.init.ModBlockEntities;
import com.extendedae_plus.integration.jei.JeiClientBootstrap;
import com.extendedae_plus.util.ModCheckUtils;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value = ExtendedAEPlus.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = ExtendedAEPlus.MODID, value = Dist.CLIENT)
public class ExtendedAEPlusClient {
	public ExtendedAEPlusClient(ModContainer container, IEventBus modEventBus) {

		container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
		modEventBus.addListener(BlackHoleShaderReloadListener::onRegisterShaders);
		modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
				event.registerBlockEntityRenderer(ModBlockEntities.DOLL_BOUNCE_BE.get(), DollBounceRenderer::new));
		// 注册按键绑定
		modEventBus.addListener((RegisterKeyMappingsEvent event) -> {
			event.register(ModKeybindings.CREATE_PATTERN_KEY);
			event.register(ModKeybindings.FILL_SEARCH_KEY);
			event.register(ModKeybindings.FORCE_CRAFT_KEY);
			if (ModCheckUtils.isRealJeiLoaded() && !ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
				event.register(ModKeybindings.JEI_PULL_KEY);
				event.register(ModKeybindings.JEI_CRAFT_KEY);
			}
		});
	}

	@SubscribeEvent
	static void onClientSetup(FMLClientSetupEvent event) {
		// 真实 JEI 或 EMI 任一在场才注册输入监听。InputEvents 及其分派到的
		// CtrlQPatternKeyHandler 方法体内引用查看器实现类，条件不成立时不注册，
		// 也就不会触碰缺失模组的类。
		if (ModCheckUtils.isRealJeiLoaded() || ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
			JeiClientBootstrap.register();
		}

		// Curios 为可选前置：渲染器类自身引用了 Curios 类型，直接调用会在未安装时因链接该类
		// 而抛出 NoClassDefFoundError，故先经 isLoaded 判定，再以反射调用其注册入口。
		if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_CURIOS)) {
			try {
				Class<?> renderer = Class.forName("com.extendedae_plus.client.BlackHoleHeadRenderer");
				java.lang.reflect.Method m = renderer.getMethod("registerRenderers");
				m.invoke(null);
			} catch (Throwable t) {
				ExtendedAEPlus.LOGGER.warn("Failed to register the black-hole head renderer: {}", t.toString());
			}
		}
	}
}
