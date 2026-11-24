package com.extendedae_plus.client.event;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.extendedae_plus.client.ModKeybindings;
import com.extendedae_plus.compat.jei.JeiRuntimeCompat;
import com.extendedae_plus.mixin.jei.accessor.RecipeBookmarkAccessor;
import com.extendedae_plus.network.CreateAndUploadPatternC2SPacket;
import com.extendedae_plus.network.CreateCtrlQPatternC2SPacket;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.RecipeFinderUtil;
import com.extendedae_plus.util.RecipeInfo;
import com.extendedae_plus.util.uploadPattern.RecipeTypeNameConfig;
import com.mojang.blaze3d.platform.InputConstants;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.gui.bookmarks.RecipeBookmark;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.extendedae_plus.util.ExtendedAELogger.LOGGER;

/**
 * Ctrl+Q 快速创建样板事件监听器
 */
public final class CtrlQPatternKeyHandler {
	private CtrlQPatternKeyHandler() {
	}

	@SubscribeEvent
	public static void onScreenKeyPressed(ScreenEvent.KeyPressed.Pre event) {
		if (tryCreatePattern(InputConstants.getKey(event.getKeyCode(), event.getScanCode()))) {
			event.setCanceled(true);
		}
	}

	public static void onScreenMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
		if (tryCreatePattern(InputConstants.Type.MOUSE.getOrCreate(event.getButton()))) {
			event.setCanceled(true);
		}
	}

	private static boolean tryCreatePattern(InputConstants.Key input) {
		if (!ModKeybindings.CREATE_PATTERN_KEY.isActiveAndMatches(input)
				|| ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI) || JeiRuntimeCompat.getRuntime() == null) {
			return false;
		}

		boolean isAllowSubstitutes = Screen.hasShiftDown();
		boolean isFluidSubstitutes = Screen.hasAltDown();
		Optional<RecipeBookmark<?, ?>> recipeBookmark = JeiRuntimeCompat.getRecipeBookmarkUnderMouse();
		if (recipeBookmark.isPresent()) {
			handleRecipeBookmark(recipeBookmark.get(), isAllowSubstitutes, isFluidSubstitutes);
			return true;
		}

		var hoveredLayout = JeiRuntimeCompat.getRecipeLayoutForHoveredOutput();
		RecipeInfo selected;
		if (hoveredLayout.isPresent()) {
			selected = RecipeFinderUtil.extractRecipeInfo(hoveredLayout.get());
		} else {
			Optional<ITypedIngredient<?>> ingredient = JeiRuntimeCompat.getIngredientUnderMouse();
			if (ingredient.isEmpty()) {
				Minecraft mc = Minecraft.getInstance();
				if (mc.player != null) {
					mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.hover_item_first"), true);
				}
				return false;
			}

			List<RecipeInfo> recipes = RecipeFinderUtil.findRecipesByIngredient(ingredient.get());
			selected = RecipeFinderUtil.selectBestRecipe(recipes);
		}

		if (selected == null || selected.getRecipeId() == null) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.player != null) {
				mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.no_recipes_found"), true);
			}
			return false;
		}

		List<ItemStack> selectedIngredients = selectIngredientsWithJeiPriority(selected);
		List<ItemStack> selectedOutputs = convertOutputsToItemStacks(selected);

		PacketDistributor.sendToServer(new CreateCtrlQPatternC2SPacket(
			selected.getRecipeId(),
			selected.isCraftingRecipe(),
			selectedIngredients,
			selectedOutputs,
			isAllowSubstitutes,
			isFluidSubstitutes
		));
		return true;
	}

	private static void handleRecipeBookmark(RecipeBookmark<?, ?> recipeBookmark, boolean isAllowSubstitutes, boolean isFluidSubstitutes) {
		if (isCraftingRecipe(recipeBookmark)) {
			handleCraftingRecipeBookmark(recipeBookmark, isAllowSubstitutes, isFluidSubstitutes);
		} else {
			handleProcessingRecipeBookmark(recipeBookmark, isAllowSubstitutes, isFluidSubstitutes);
		}
	}

	private static boolean isCraftingRecipe(RecipeBookmark<?, ?> recipeBookmark) {
		Object recipeType = recipeBookmark.getRecipeCategory().getRecipeType();
		return RecipeTypes.CRAFTING.equals(recipeType)
			|| RecipeTypes.STONECUTTING.equals(recipeType)
			|| RecipeTypes.SMITHING.equals(recipeType);
	}

	private static void handleCraftingRecipeBookmark(RecipeBookmark<?, ?> recipeBookmark, boolean isAllowSubstitutes, boolean isFluidSubstitutes) {
		try {
			ResourceLocation recipeId = getRecipeId(recipeBookmark);
			if (recipeId == null) {
				Minecraft mc = Minecraft.getInstance();
				if (mc.player != null) {
					mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.recipe_not_found"), true);
				}
				return;
			}

			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null) {
				return;
			}
			var recipeOpt = mc.level.getRecipeManager().byKey(recipeId);
			if (recipeOpt.isEmpty()) {
				if (mc.player != null) {
					mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.recipe_not_found"), true);
				}
				return;
			}

			List<RecipeInfo> recipeInfos = findRecipeInfosForBookmark(recipeBookmark);
			if (recipeInfos.isEmpty()) {
				if (mc.player != null) {
					mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.no_recipes_found"), true);
				}
				return;
			}

			RecipeInfo matching = matchById(recipeInfos, recipeId);
			List<ItemStack> selectedIngredients = selectIngredientsWithJeiPriority(matching);
			List<ItemStack> selectedOutputs = convertOutputsToItemStacks(matching);
			RecipeTypeNameConfig.presetCraftingProviderSearchKey();

			PacketDistributor.sendToServer(new CreateAndUploadPatternC2SPacket(
				recipeId,
				matching.isCraftingRecipe(),
				selectedIngredients,
				selectedOutputs,
				isAllowSubstitutes,
				isFluidSubstitutes
			));
		} catch (RuntimeException e) {
			LOGGER.warn("[CtrlQ] 处理合成书签失败", e);
		}
	}

	private static void handleProcessingRecipeBookmark(RecipeBookmark<?, ?> recipeBookmark, boolean isAllowSubstitutes, boolean isFluidSubstitutes) {
		try {
			ResourceLocation recipeId = getRecipeId(recipeBookmark);
			if (recipeId == null) {
				Minecraft mc = Minecraft.getInstance();
				if (mc.player != null) {
					mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.recipe_not_found"), true);
				}
				return;
			}

			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null) {
				return;
			}
			var recipeOpt = mc.level.getRecipeManager().byKey(recipeId);
			if (recipeOpt.isEmpty()) {
				if (mc.player != null) {
					mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.recipe_not_found"), true);
				}
				return;
			}

			setLastProcessingNameFromRecipe(recipeBookmark.getRecipe());

			List<RecipeInfo> recipeInfos = findRecipeInfosForBookmark(recipeBookmark);
			if (recipeInfos.isEmpty()) {
				if (mc.player != null) {
					mc.player.displayClientMessage(Component.translatable("message.extendedae_plus.no_recipes_found"), true);
				}
				return;
			}

			RecipeInfo matching = matchById(recipeInfos, recipeId);
			List<ItemStack> selectedIngredients = selectIngredientsWithJeiPriority(matching);
			List<ItemStack> selectedOutputs = convertOutputsToItemStacks(matching);

			PacketDistributor.sendToServer(new CreateCtrlQPatternC2SPacket(
				recipeId,
				matching.isCraftingRecipe(),
				selectedIngredients,
				selectedOutputs,
				true,
				isAllowSubstitutes,
				isFluidSubstitutes
			));
		} catch (RuntimeException e) {
			LOGGER.warn("[CtrlQ] 处理加工书签失败", e);
		}
	}

	private static List<RecipeInfo> findRecipeInfosForBookmark(RecipeBookmark<?, ?> recipeBookmark) {
		Optional<ITypedIngredient<?>> hovered = castTypedIngredient(JeiRuntimeCompat.getIngredientUnderMouse());
		if (hovered.isPresent()) {
			List<RecipeInfo> infos = RecipeFinderUtil.findRecipesByIngredient(hovered.get());
			if (!infos.isEmpty()) {
				return infos;
			}
		}

		// 书签创建时已确定展示用材料（优先产出槽，其次输入槽），直接用它反查配方。
		ITypedIngredient<?> displayIngredient = recipeBookmark.getDisplayIngredient();
		if (displayIngredient != null) {
			return RecipeFinderUtil.findRecipesByIngredient(displayIngredient);
		}
		return List.of();
	}

	private static RecipeInfo matchById(List<RecipeInfo> recipeInfos, ResourceLocation recipeId) {
		for (RecipeInfo info : recipeInfos) {
			if (recipeId.equals(info.getRecipeId())) {
				return info;
			}
		}
		return recipeInfos.get(0);
	}

	private static ResourceLocation getRecipeId(RecipeBookmark<?, ?> recipeBookmark) {
		return ((RecipeBookmarkAccessor) recipeBookmark).eap$getRecipeUid();
	}

	@SuppressWarnings("unchecked")
	private static Optional<ITypedIngredient<?>> castTypedIngredient(Optional<?> opt) {
		if (opt == null || opt.isEmpty()) {
			return Optional.empty();
		}
		Object value = opt.get();
		if (value instanceof ITypedIngredient<?>) {
			return (Optional<ITypedIngredient<?>>) (Optional<?>) Optional.of(value);
		}
		return Optional.empty();
	}

	private static void setLastProcessingNameFromRecipe(Object recipeBase) {
		String name = null;

		if (recipeBase instanceof RecipeHolder<?> holder) {
			recipeBase = holder.value();
		}

		if (recipeBase instanceof Recipe<?> recipe) {
			name = RecipeTypeNameConfig.mapRecipeTypeToSearchKey(recipe);
			if (name == null || name.isBlank()) {
				// 注册表反查失败时按配方类名保底，保证供应器搜索词不会为空。
				name = RecipeTypeNameConfig.deriveSearchKeyFromUnknownRecipe(recipe);
			}
		}

		if (name == null || name.isBlank()) {
			name = RecipeTypeNameConfig.deriveSearchKeyFromUnknownRecipe(recipeBase);
		}
		if (name != null && !name.isBlank()) {
			RecipeTypeNameConfig.setLastProcessingName(name);
		}
	}

	private static List<ItemStack> selectIngredientsWithJeiPriority(RecipeInfo recipeInfo) {
		List<?> bookmarks = JeiRuntimeCompat.getBookmarkList();
		Map<Item, Integer> priorities = new HashMap<>();
		AtomicInteger index = new AtomicInteger(Integer.MAX_VALUE);

		for (Object obj : bookmarks) {
			if (obj instanceof ITypedIngredient<?> ingredient) {
				ingredient.getIngredient(VanillaTypes.ITEM_STACK).ifPresent(itemStack ->
					priorities.put(itemStack.getItem(), index.getAndDecrement())
				);
			}
		}

		return recipeInfo.selectBestInputs(priorities);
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
}
