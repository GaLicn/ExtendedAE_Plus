package com.extendedae_plus.client;

import appeng.api.stacks.GenericStack;
import appeng.client.gui.me.common.MEStorageScreen;
import com.extendedae_plus.client.jei.JeiNetworkOverlayButton;
import com.extendedae_plus.compat.emi.EmiHelper;
import com.extendedae_plus.compat.jei.JeiRuntimeCompat;
import com.extendedae_plus.mixin.ae2.accessor.MEStorageScreenAccessor;
import com.extendedae_plus.mixin.extendedae.accessor.GuiExPatternTerminalAccessor;
import com.extendedae_plus.network.OpenCraftFromJeiC2SPacket;
import com.extendedae_plus.network.PullFromJeiOrCraftC2SPacket;
import com.extendedae_plus.util.ModCheckUtils;
import com.glodblock.github.extendedae.client.gui.GuiExPatternTerminal;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class InputEvents {
	private InputEvents() {}

	/** EMI 路径：按下阶段已处理过动作键时，跳过松开阶段的重复发送。 */
	private static boolean emiActionPressHandled;

	@SubscribeEvent
	public static void onMouseButtonPre(ScreenEvent.MouseButtonPressed.Pre event) {
		// 书签栏上的网络库存开关按钮与查看器来源无关：EMI + JEI 共存时 JEI 书签照常显示，
		// 所以先于分派处理。类加载守卫：未安装 JEI 时不能触碰 JeiNetworkOverlayButton（它引用 JEI 的类）。
		if (ModCheckUtils.isRealJeiLoaded()
				&& JeiNetworkOverlayButton.handleClick(event.getMouseX(), event.getMouseY(), event.getButton())) {
			event.setCanceled(true);
			return;
		}

		// 按查看器来源分派：对应模组的代码只在已安装该模组时执行，
		// 避免另一模组的类在缺失时被加载/校验而触发 NoClassDefFoundError。
		if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
			onMouseEmi(event);
		} else if (ModCheckUtils.isRealJeiLoaded() && handleJeiInput(event.getScreen(),
				InputConstants.Type.MOUSE.getOrCreate(event.getButton()), event.getMouseX(), event.getMouseY())) {
			event.setCanceled(true);
		}
	}

	@SubscribeEvent
	public static void onKeyPressedPre(ScreenEvent.KeyPressed.Pre event) {
		Screen screen = event.getScreen();
		if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
			if (supportsSearch(screen) && ModKeybindings.FILL_SEARCH_KEY.matches(event.getKeyCode(), event.getScanCode())) {
				onKeyEmi(event, screen);
			}
		} else if (ModCheckUtils.isRealJeiLoaded()) {
			var minecraft = Minecraft.getInstance();
			var window = minecraft.getWindow();
			double mouseX = minecraft.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth();
			double mouseY = minecraft.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight();
			if (handleJeiInput(screen, InputConstants.getKey(event.getKeyCode(), event.getScanCode()), mouseX, mouseY)) {
				event.setCanceled(true);
			}
		}
	}

	public static boolean supportsSearch(Screen screen) {
		return screen instanceof MEStorageScreen<?> || screen instanceof GuiExPatternTerminal<?>;
	}

	// ---- EMI 路径（仅在 emi 已加载时调用） ----

	private static void onMouseEmi(ScreenEvent.MouseButtonPressed.Pre event) {
		// Shift + 左键：拉取或下单。
		// 不做作弊模式检查：EMI 的给予/合成只作用于它自己的侧边栏栈（那里事件到不了这里）；
		// 对终端网格等屏幕槽位 EMI 零介入，且默认 cheatMode=CREATIVE 会让创造模式误判跳过。
		// 使用严格查找（仅 EMI 侧边栏/provider 区域），避免劫持背包等普通槽位的点击。
		if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && Screen.hasShiftDown()) {
			GenericStack stack = EmiHelper.getSidebarGenericStackUnderMouse(event.getMouseX(), event.getMouseY());
			if (stack != null) {
				emiActionPressHandled = true;
				PacketDistributor.sendToServer(new PullFromJeiOrCraftC2SPacket(stack));
				event.setCanceled(true);
				return;
			}
		}

		// 中键：打开 AE 下单界面。
		// 不做作弊模式检查：EMI 全部点击行为均由可配置按键驱动，源码中不存在中键绑定，
		// 接管中键与 EMI 原生交互零冲突；且默认 cheatMode=CREATIVE 会让创造模式下误判跳过。
		// 同样使用严格查找，仅对 EMI 自有区域的条目生效。
		if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
			GenericStack stack = EmiHelper.getSidebarGenericStackUnderMouse(event.getMouseX(), event.getMouseY());
			if (stack == null) return;
			emiActionPressHandled = true;
			sendViewerAction(true, stack);
			event.setCanceled(true);
		}
	}

	@SubscribeEvent
	public static void onMouseButtonReleasedPre(ScreenEvent.MouseButtonReleased.Pre event) {
		if (!ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) return;

		// EMI 对侧边栏栈的"按下"会在 GLFW 层消费掉（本监听器收不到），
		// 但无绑定的按键会放行"松开"；因此中键下单 / Shift+左键拉取在此补一次处理。
		// 按下阶段若已发送（非 EMI 区域），由标志位跳过。
		boolean isMiddle = event.getButton() == GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
		boolean isShiftLeft = event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && Screen.hasShiftDown();
		if (!isMiddle && !isShiftLeft) return;
		if (emiActionPressHandled) {
			emiActionPressHandled = false;
			return;
		}
		GenericStack stack = EmiHelper.getSidebarGenericStackUnderMouse(event.getMouseX(), event.getMouseY());
		if (stack == null) return;
		sendViewerAction(isMiddle, stack);
		event.setCanceled(true);
	}

	private static void sendViewerAction(boolean openCraft, GenericStack stack) {
		if (openCraft) {
			PacketDistributor.sendToServer(new OpenCraftFromJeiC2SPacket(stack));
		} else {
			PacketDistributor.sendToServer(new PullFromJeiOrCraftC2SPacket(stack));
		}
	}

	private static void onKeyEmi(ScreenEvent.KeyPressed.Pre event, Screen screen) {
		ItemStack hovered = EmiHelper.getIngredientUnderMouse();
		if (hovered.isEmpty()) return;
		if (fillSearch(screen, buildSearchText(hovered))) {
			event.setCanceled(true);
		}
	}

	// ---- JEI 路径（仅在 jei 已加载时调用） ----

	private static boolean handleJeiInput(Screen screen, InputConstants.Key input, double mouseX, double mouseY) {
		boolean pull = ModKeybindings.JEI_PULL_KEY.isActiveAndMatches(input);
		boolean craft = ModKeybindings.JEI_CRAFT_KEY.isActiveAndMatches(input);
		boolean search = supportsSearch(screen) && matchesJeiSearch(input);
		if (!pull && !craft && !search) return false;

		var hovered = JeiRuntimeCompat.getIngredientUnderMouse(mouseX, mouseY)
			.or(JeiRuntimeCompat::getIngredientUnderMouse);
		if (hovered.isEmpty()) return false;

		var ingredient = hovered.get();
		if ((pull || craft) && !JeiRuntimeCompat.isCheatModeEnabled()) {
			GenericStack stack = JeiRuntimeCompat.toGenericStack(ingredient);
			if (stack != null) {
				sendViewerAction(!pull, stack);
				return true;
			}
		}
		if (!search) return false;

		String name = ingredient.getIngredient() instanceof ItemStack stack
			? buildSearchText(stack) : JeiRuntimeCompat.getTypedIngredientDisplayName(ingredient);
		return name != null && !name.isEmpty() && fillSearch(screen, name);
	}

	private static boolean matchesJeiSearch(InputConstants.Key input) {
		var binding = ModKeybindings.FILL_SEARCH_KEY;
		return !binding.isUnbound() && binding.getKey().equals(input) && binding.getKeyConflictContext().isActive()
			&& (binding.getKeyModifier() == KeyModifier.NONE || binding.isActiveAndMatches(input));
	}

	// ---- 共享逻辑 ----

	/**
	 * 按住 Alt 时使用 AE2 的 @modid 语法按模组筛选，否则使用物品显示名。
	 */
	private static String buildSearchText(ItemStack stack) {
		if (Screen.hasAltDown()) {
			ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
			return "@" + id.getNamespace();
		}
		return stack.getHoverName().getString();
	}

	private static boolean fillSearch(Screen screen, String name) {
		if (screen instanceof MEStorageScreen<?> me) {
			try {
				MEStorageScreenAccessor acc = (MEStorageScreenAccessor) (Object) me;
				acc.eap$getSearchField().setValue(name);
				acc.eap$setSearchText(name);
				return true;
			} catch (Throwable ignored) {
			}
		} else if (screen instanceof GuiExPatternTerminal<?> gpt) {
			try {
				GuiExPatternTerminalAccessor acc = (GuiExPatternTerminalAccessor) gpt;
				acc.getSearchField().setValue(name);
				return true;
			} catch (Throwable ignored) {
			}
		}
		return false;
	}
}
