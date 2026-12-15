package com.extendedae_plus.client.event;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.extendedae_plus.client.ModKeybindings;
import com.extendedae_plus.compat.emi.EmiHelper;
import com.extendedae_plus.compat.emi.EmiRecipeCompat;
import com.extendedae_plus.init.ModNetwork;
import com.extendedae_plus.network.pattern.CreateAndUploadPatternC2SPacket;
import com.extendedae_plus.network.pattern.CreateCtrlQPatternC2SPacket;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.RecipeFinderUtil;
import com.extendedae_plus.util.RecipeInfo;
import com.extendedae_plus.util.uploadPattern.RecipeTypeNameConfig;
import com.mojang.blaze3d.platform.InputConstants;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.bom.BoM;
import dev.emi.emi.bom.MaterialNode;
import dev.emi.emi.bom.MaterialTree;
import dev.emi.emi.screen.BoMScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.extendedae_plus.util.Logger.EAP$LOGGER;

/**
 * Ctrl+Q 快速创建样板（EMI 路径）。
 * 与 {@link CtrlQPatternKeyHandler}（JEI 路径）互斥分发：EMI 在场时由本类接管。
 * 本类只引用 EMI/原版类，可在未装 JEI 的环境安全加载。
 */
public final class EmiCtrlQHandler {
	private static int handledMouseButton = -1;
	private EmiCtrlQHandler() {}

	@SubscribeEvent(priority = EventPriority.HIGHEST)
	public static void onScreenKeyPressed(ScreenEvent.KeyPressed.Pre event) {
		var minecraft = Minecraft.getInstance();
		var window = minecraft.getWindow();
		double mouseX = minecraft.mouseHandler.xpos() * window.getGuiScaledWidth() / window.getScreenWidth();
		double mouseY = minecraft.mouseHandler.ypos() * window.getGuiScaledHeight() / window.getScreenHeight();
		if (tryCreatePattern(event.getScreen(), InputConstants.getKey(event.getKeyCode(), event.getScanCode()), mouseX, mouseY)) {
			event.setCanceled(true);
		}
	}

	@SubscribeEvent(priority = EventPriority.HIGHEST)
	public static void onScreenMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
		if (handleMousePress(event.getScreen(), event.getButton(), event.getMouseX(), event.getMouseY())) event.setCanceled(true);
	}

	public static boolean handleMousePress(Screen screen, int button, double mouseX, double mouseY) {
		if (handledMouseButton == button) handledMouseButton = -1;
		if (!tryCreatePattern(screen, InputConstants.Type.MOUSE.getOrCreate(button), mouseX, mouseY)) return false;
		handledMouseButton = button;
		return true;
	}

	@SubscribeEvent(priority = EventPriority.HIGHEST)
	public static void onScreenMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
		if (handledMouseButton == event.getButton()) {
			handledMouseButton = -1;
			event.setCanceled(true);
			return;
		}
		if (tryCreatePattern(event.getScreen(), InputConstants.Type.MOUSE.getOrCreate(event.getButton()),
				event.getMouseX(), event.getMouseY())) {
			event.setCanceled(true);
		}
	}

	private static boolean tryCreatePattern(Screen screen, InputConstants.Key input, double mouseX, double mouseY) {
		// 完整匹配同时校验主键、修饰键与界面冲突上下文。
		if (screen == null || !ModKeybindings.CREATE_PATTERN_KEY.isActiveAndMatches(input)) return false;
		// 双查看器仲裁：EMI 在场时本类接管，JEI 分支让位（与 InputEvents 的分派优先级一致）。
		if (!ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
			return false;
		}

		boolean isAllowSubstitutes = Screen.hasShiftDown();
		boolean isFluidSubstitutes = Screen.hasAltDown();

		// 合成链（配方树/BoM）界面内禁用快捷键编码：批量编码由界面上的 A 按钮承担
		if (screen instanceof BoMScreen) {
			return false;
		}

		EmiRecipe bookmark = EmiHelper.getRecipeBookmarkUnderMouse(mouseX, mouseY);
		if (bookmark != null) {
			try {
				handleRecipeBookmark(bookmark, isAllowSubstitutes, isFluidSubstitutes);
			} catch (RuntimeException error) {
				EAP$LOGGER.warn("根据 EMI 配方书签创建样板失败", error);
				displayMessage("message.extendedae_plus.pattern_creation_failed");
			}
			return true;
		}

		ItemStack hovered = EmiHelper.getSidebarItemStackUnderMouse(mouseX, mouseY);
		if (hovered.isEmpty()) {
			return false;
		}

		List<RecipeInfo> recipes = EmiRecipeCompat.findRecipesByOutput(hovered);
		if (recipes.isEmpty()) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.player != null) {
				mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.no_recipes_found"), true);
			}
			return false;
		}

		RecipeInfo selected = RecipeFinderUtil.selectBestRecipe(recipes);
		if (selected == null || selected.getRecipe().getId() == null) {
			return false;
		}

		List<ItemStack> selectedIngredients = selected.selectBestInputs(Map.of());
		List<ItemStack> selectedOutputs = convertOutputsToItemStacks(selected);

		ModNetwork.CHANNEL.sendToServer(new CreateCtrlQPatternC2SPacket(
			selected.getRecipe().getId(),
			selected.isCraftingRecipe(),
			selectedIngredients,
			selectedOutputs,
			isAllowSubstitutes,
			isFluidSubstitutes
		));
		return true;
	}

	private static void handleRecipeBookmark(EmiRecipe bookmark, boolean allowSubstitutes, boolean fluidSubstitutes) {
		Recipe<?> backing = EmiRecipeCompat.findBackingRecipe(bookmark);
		if (backing == null) {
			displayMessage("message.extendedae_plus.recipe_not_found");
			return;
		}
		RecipeInfo selected = EmiRecipeCompat.fromEmiRecipe(bookmark, backing);
		if (selected == null) {
			displayMessage("message.extendedae_plus.pattern_creation_failed");
			return;
		}
		if (selected.isCraftingRecipe()) {
			RecipeTypeNameConfig.presetCraftingProviderSearchKey();
			ModNetwork.CHANNEL.sendToServer(new CreateAndUploadPatternC2SPacket(backing.getId(), true,
					selected.selectBestInputs(Map.of()), convertOutputsToItemStacks(selected), allowSubstitutes, fluidSubstitutes));
		} else {
			RecipeTypeNameConfig.setLastProcessingName(RecipeTypeNameConfig.mapRecipeTypeToSearchKey(backing));
			ModNetwork.CHANNEL.sendToServer(new CreateCtrlQPatternC2SPacket(backing.getId(), false,
					selected.selectBestInputs(Map.of()), convertOutputsToItemStacks(selected), true, allowSubstitutes, fluidSubstitutes));
		}
	}

	private static void displayMessage(String key) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) mc.player.displayClientMessage(Component.translatable(key), true);
	}

	private static List<ItemStack> convertOutputsToItemStacks(RecipeInfo recipeInfo) {
		return recipeInfo.getOutputs().stream()
			.map(genericStack -> {
				if (genericStack.what() instanceof AEItemKey itemKey) {
					return itemKey.toStack((int) genericStack.amount());
				}
				return GenericStack.wrapInItemStack(genericStack);
			})
			.toList();
	}

	/**
	 * 合成链（BoM 树）一键批量编码：遍历整棵树，收集所有涉及配方的样板并批量发送
	 * （直传装配矩阵，无矩阵时服务端自动落背包）。同一配方只编码一次。
	 *
	 * @return 成功发送的样板数
	 */
	public static int encodeBoMTreeAll(boolean isAllowSubstitutes, boolean isFluidSubstitutes) {
		Minecraft mc = Minecraft.getInstance();
		MaterialTree tree = BoM.tree;
		if (tree == null || tree.goal == null) {
			if (mc.player != null) {
				mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.no_recipes_found"), true);
			}
			return 0;
		}

		Set<ResourceLocation> seen = new HashSet<>();
		int sent = 0;
		Deque<MaterialNode> stack = new ArrayDeque<>();
		stack.push(tree.goal);
		while (!stack.isEmpty()) {
			MaterialNode node = stack.pop();
			if (node.children != null) {
				for (MaterialNode child : node.children) {
					stack.push(child);
				}
			}
			if (node.recipe == null) {
				continue;
			}
			RecipeInfo info = EmiRecipeCompat.fromEmiRecipe(node.recipe);
			if (info == null) {
				continue;
			}
			ResourceLocation recipeId = info.getRecipe().getId();
			if (recipeId == null || !seen.add(recipeId)) {
				continue;
			}
			ModNetwork.CHANNEL.sendToServer(new CreateAndUploadPatternC2SPacket(
				recipeId,
				info.isCraftingRecipe(),
				info.selectBestInputs(Map.of()),
				convertOutputsToItemStacks(info),
				isAllowSubstitutes,
				isFluidSubstitutes
			));
			sent++;
		}

		if (mc.player != null) {
			mc.player.displayClientMessage(
				sent > 0
					? Component.literal("[EAP] 已发送 " + sent + " 个样板编码请求").withStyle(ChatFormatting.GREEN)
					: Component.literal("[EAP] 合成链中没有可编码的配方").withStyle(ChatFormatting.RED),
				true
			);
		}
		return sent;
	}
}
