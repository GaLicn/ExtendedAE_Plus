package com.extendedae_plus.client.event;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.extendedae_plus.client.ModKeybindings;
import com.extendedae_plus.compat.emi.EmiHelper;
import com.extendedae_plus.compat.emi.EmiRecipeCompat;
import com.extendedae_plus.network.CreateAndUploadPatternC2SPacket;
import com.extendedae_plus.network.CreateCtrlQPatternC2SPacket;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.extendedae_plus.util.ExtendedAELogger.LOGGER;

/**
 * Ctrl+Q 快速创建样板（EMI 路径）。
 * 与 {@link CtrlQPatternKeyHandler}（JEI 路径）互斥分发：EMI 在场时由本类接管。
 * 本类只引用 EMI/原版类，可在未装 JEI 的环境安全加载。
 */
public final class EmiCtrlQHandler {
	private EmiCtrlQHandler() {}

	@SubscribeEvent
	public static void onScreenKeyPressed(ScreenEvent.KeyPressed.Pre event) {
		Screen screen = event.getScreen();
		if (screen == null) {
			return;
		}
		// isActiveAndMatches 才会校验修饰键（Ctrl）与冲突上下文；KeyMapping.matches 对裸键也会命中
		if (!ModKeybindings.CREATE_PATTERN_KEY.isActiveAndMatches(
				InputConstants.Type.KEYSYM.getOrCreate(event.getKeyCode()))) {
			return;
		}
		// 双查看器仲裁：EMI 在场时本类接管，JEI 分支让位（与 InputEvents 的分派优先级一致）。
		if (!ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
			return;
		}

		boolean isAllowSubstitutes = Screen.hasShiftDown();
		boolean isFluidSubstitutes = Screen.hasAltDown();

		// 合成链（配方树/BoM）界面内禁用快捷键编码：批量编码由界面上的 A 按钮承担
		if (screen instanceof BoMScreen) {
			return;
		}

		EmiRecipe bookmark = EmiHelper.getRecipeBookmarkUnderMouse();
		if (bookmark != null) {
			event.setCanceled(true);
			try {
				handleRecipeBookmark(bookmark, isAllowSubstitutes, isFluidSubstitutes);
			} catch (RuntimeException e) {
				LOGGER.warn("无法根据 EMI 配方书签创建样板", e);
				displayMessage("message.extendedae_plus.pattern_creation_failed");
			}
			return;
		}

		// 严格模式：仅 EMI 自有区域，避免对背包等标准槽位的物品也触发全局快捷键
		ItemStack hovered = EmiHelper.getSidebarItemStackUnderMouse();
		if (hovered.isEmpty()) {
			displayMessage("message.extendedae_plus.hover_item_first");
			return;
		}

		List<RecipeInfo> recipes = EmiRecipeCompat.findRecipesByOutput(hovered);
		if (recipes.isEmpty()) {
			displayMessage("message.extendedae_plus.no_recipes_found");
			return;
		}

		RecipeInfo selected = RecipeFinderUtil.selectBestRecipe(recipes);
		if (selected == null || selected.getRecipeId() == null) {
			return;
		}

		sendCreatePattern(selected, false, isAllowSubstitutes, isFluidSubstitutes);
		event.setCanceled(true);
	}

	private static void handleRecipeBookmark(EmiRecipe bookmark, boolean isAllowSubstitutes, boolean isFluidSubstitutes) {
		RecipeHolder<?> backingRecipe = EmiRecipeCompat.findBackingRecipe(bookmark);
		if (backingRecipe == null) {
			displayMessage("message.extendedae_plus.recipe_not_found");
			return;
		}
		RecipeInfo selected = EmiRecipeCompat.fromEmiRecipe(bookmark, backingRecipe);
		if (selected == null) {
			displayMessage("message.extendedae_plus.pattern_creation_failed");
			return;
		}

		if (selected.isCraftingRecipe()) {
			sendCreateAndUploadPattern(selected, isAllowSubstitutes, isFluidSubstitutes);
			return;
		}

		RecipeTypeNameConfig.setLastProcessingName(RecipeTypeNameConfig.mapRecipeTypeToSearchKey(backingRecipe.value()));
		sendCreatePattern(selected, true, isAllowSubstitutes, isFluidSubstitutes);
	}

	private static void displayMessage(String key) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			mc.player.displayClientMessage(Component.translatable(key), true);
		}
	}

	private static void sendCreatePattern(
			RecipeInfo selected, boolean openProviderSelector, boolean isAllowSubstitutes, boolean isFluidSubstitutes
	) {
		PacketDistributor.sendToServer(new CreateCtrlQPatternC2SPacket(
			selected.getRecipeId(),
			selected.isCraftingRecipe(),
			selected.selectBestInputs(Map.of()),
			convertOutputsToItemStacks(selected),
			openProviderSelector,
			isAllowSubstitutes,
			isFluidSubstitutes
		));
	}

	private static void sendCreateAndUploadPattern(RecipeInfo selected, boolean isAllowSubstitutes, boolean isFluidSubstitutes) {
		PacketDistributor.sendToServer(new CreateAndUploadPatternC2SPacket(
				selected.getRecipeId(),
				selected.isCraftingRecipe(),
				selected.selectBestInputs(Map.of()),
				convertOutputsToItemStacks(selected),
				isAllowSubstitutes,
				isFluidSubstitutes
		));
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
			if (info == null || info.getRecipeId() == null || !seen.add(info.getRecipeId())) {
				continue;
			}
			sendCreateAndUploadPattern(info, isAllowSubstitutes, isFluidSubstitutes);
			sent++;
		}

		if (mc.player != null) {
			mc.player.displayClientMessage(
				sent > 0
					? Component.literal("[EAP] 已发送 " + sent + " 个样板编码请求")
					: Component.literal("[EAP] 合成链中没有可编码的配方"),
				true
			);
		}
		return sent;
	}
}
