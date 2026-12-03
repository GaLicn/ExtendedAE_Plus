package com.extendedae_plus.integration.jei;

import com.extendedae_plus.client.InputEvents;
import net.neoforged.neoforge.common.NeoForge;

public final class JeiClientBootstrap {
	private JeiClientBootstrap() {}

	public static void register() {
		NeoForge.EVENT_BUS.addListener(InputEvents::onMouseButtonPre);
		NeoForge.EVENT_BUS.addListener(InputEvents::onMouseButtonReleasedPre);
		NeoForge.EVENT_BUS.addListener(InputEvents::onKeyPressedPre);
	}
}
