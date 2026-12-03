package com.extendedae_plus.integration.jei;

import com.extendedae_plus.client.InputEvents;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;

public final class JeiClientBootstrap {
	private JeiClientBootstrap() {}

	public static void register() {
		NeoForge.EVENT_BUS.addListener(InputEvents::onMouseButtonPre);
		// EMI 26.1.2 发布后恢复松开事件监听。
		NeoForge.EVENT_BUS.addListener(InputEvents::onKeyPressedPre);
		if (ModList.get().isLoaded("jei")) {
			NeoForge.EVENT_BUS.addListener(ExtendedAEJeiPlugin::onRecipesReceived);
			NeoForge.EVENT_BUS.addListener(ExtendedAEJeiPlugin::onLogout);
		}
	}
} 
