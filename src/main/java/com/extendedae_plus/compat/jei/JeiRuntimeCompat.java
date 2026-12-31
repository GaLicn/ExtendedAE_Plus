package com.extendedae_plus.compat.jei;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.GenericStack;
import com.extendedae_plus.compat.AppliedMekanisticsCompat;
import com.extendedae_plus.mixin.jei.accessor.BookmarkListAccessor;
import com.extendedae_plus.mixin.jei.accessor.BookmarkOverlayAccessor;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.uploadPattern.RecipeTypeNameConfig;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.inputs.RecipeSlotUnderMouse;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.neoforge.NeoForgeTypes;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.common.Internal;
import mezz.jei.gui.bookmarks.BookmarkList;
import mezz.jei.gui.bookmarks.RecipeBookmark;
import mezz.jei.gui.input.IClickableIngredientInternal;
import mezz.jei.gui.overlay.IngredientListOverlay;
import mezz.jei.gui.overlay.bookmarks.BookmarkOverlay;
import mezz.jei.gui.overlay.elements.IElement;
import mezz.jei.gui.recipes.IRecipeLayoutWithButtons;
import mezz.jei.gui.recipes.RecipesGui;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class JeiRuntimeCompat {
	private static volatile IJeiRuntime runtime;

	private JeiRuntimeCompat() {}

	public static void setRuntime(IJeiRuntime jeiRuntime) {
		runtime = ModCheckUtils.isJeiIntegrationEnabled() ? jeiRuntime : null;
	}

	public static IJeiRuntime getRuntime() {
		return ModCheckUtils.isJeiIntegrationEnabled() ? runtime : null;
	}

	/** 根据 JEI 实际注册的配方对象统一解析分类标题，不依赖具体模组实现。 */
	public static String getRecipeCategorySearchKey(Object recipe) {
		IJeiRuntime jeiRuntime = getRuntime();
		if (jeiRuntime == null || recipe == null) {
			return null;
		}

		try {
			IRecipeManager recipeManager = jeiRuntime.getRecipeManager();
			List<RecipeType<?>> candidates = jeiRuntime.getJeiHelpers().getAllRecipeTypes()
				.filter(type -> type.getRecipeClass().isInstance(recipe))
				.toList();
			RecipeType<?> matched = candidates.size() == 1
				? candidates.getFirst()
				: candidates.stream()
					.filter(type -> containsRecipe(recipeManager, type, recipe))
					.findFirst()
					.orElse(null);
			if (matched == null) {
				return null;
			}

			String title = getCategoryTitle(recipeManager, matched);
			return RecipeTypeNameConfig.resolveRecipeTypeSearchKey(matched.getUid(), title);
		} catch (Throwable ignored) {
			return null;
		}
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static boolean containsRecipe(IRecipeManager recipeManager, RecipeType<?> type, Object recipe) {
		return recipeManager.createRecipeLookup((RecipeType) type)
			.includeHidden()
			.get()
			.anyMatch(candidate -> candidate == recipe || Objects.equals(candidate, recipe));
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static String getCategoryTitle(IRecipeManager recipeManager, RecipeType<?> type) {
		return recipeManager.getRecipeCategory((RecipeType) type).getTitle().getString();
	}

	public static Optional<IRecipeLayoutDrawable<?>> getRecipeLayoutForHoveredOutput() {
		IJeiRuntime jeiRuntime = getRuntime();
		if (!(jeiRuntime != null && jeiRuntime.getRecipesGui() instanceof RecipesGui recipesGui)) {
			return Optional.empty();
		}

		double mouseX = getGuiMouseX();
		double mouseY = getGuiMouseY();
		return recipesGui.getRecipeLayoutUnderMouse(mouseX, mouseY)
			.filter(layout -> getOverlayIngredientUnderMouse(jeiRuntime).isEmpty())
			.<IRecipeLayoutDrawable<?>>map(IRecipeLayoutWithButtons::getRecipeLayout)
			.filter(layout -> layout.getSlotUnderMouse(mouseX, mouseY)
				.map(RecipeSlotUnderMouse::slot)
				.filter(slot -> slot.getRole() == RecipeIngredientRole.OUTPUT && slot.getDisplayedItemStack().isPresent())
				.isPresent());
	}

	public static Optional<ITypedIngredient<?>> getIngredientUnderMouse() {
		IJeiRuntime jeiRuntime = getRuntime();
		if (jeiRuntime == null) {
			return Optional.empty();
		}
		return getOverlayIngredientUnderMouse(jeiRuntime)
			.or(() -> getRecipeIngredientUnderMouse(jeiRuntime));
	}

	public static Optional<ITypedIngredient<?>> getIngredientUnderMouse(double mouseX, double mouseY) {
		IJeiRuntime jeiRuntime = getRuntime();
		if (jeiRuntime == null) {
			return Optional.empty();
		}
		Optional<ITypedIngredient<?>> ingredient = getIngredientUnderMouse(jeiRuntime.getIngredientListOverlay(), mouseX, mouseY);
		if (ingredient.isPresent()) {
			return ingredient;
		}
		ingredient = getIngredientUnderMouse(jeiRuntime.getBookmarkOverlay(), mouseX, mouseY);
		return ingredient.isPresent() ? ingredient : getRecipeIngredientUnderMouse(jeiRuntime);
	}

	public static Object getHoveredTypedIngredient(double mouseX, double mouseY) {
		return getIngredientUnderMouse(mouseX, mouseY).or(JeiRuntimeCompat::getIngredientUnderMouse).orElse(null);
	}

	private static Optional<ITypedIngredient<?>> getOverlayIngredientUnderMouse(IJeiRuntime jeiRuntime) {
		return jeiRuntime.getIngredientListOverlay().getIngredientUnderMouse()
			.or(() -> jeiRuntime.getBookmarkOverlay().getIngredientUnderMouse());
	}

	private static Optional<ITypedIngredient<?>> getRecipeIngredientUnderMouse(IJeiRuntime jeiRuntime) {
		try {
			return jeiRuntime.getRecipesGui()
				.getIngredientUnderMouse(VanillaTypes.ITEM_STACK)
				.flatMap(stack -> jeiRuntime.getIngredientManager()
					.createTypedIngredient(VanillaTypes.ITEM_STACK, stack, false)
					.map(typed -> (ITypedIngredient<?>) typed));
		} catch (Throwable ignored) {
			return Optional.empty();
		}
	}

	public static boolean isCheatModeEnabled() {
		return getRuntime() != null && Internal.getClientToggleState().isCheatItemsEnabled();
	}

	public static String getTypedIngredientDisplayName(Object typed) {
		if (getRuntime() == null || !(typed instanceof ITypedIngredient<?> typedIngredient)) {
			return "";
		}
		return getTypedIngredientDisplayName(typedIngredient);
	}

	public static Object getTypedIngredientValue(Object typed) {
		if (getRuntime() != null && typed instanceof ITypedIngredient<?> typedIngredient) {
			return typedIngredient.getIngredient();
		}
		return null;
	}

	public static GenericStack toGenericStack(ITypedIngredient<?> typed) {
		Object ingredient = typed.getIngredient();
		if (ingredient instanceof ItemStack stack && !stack.isEmpty()) {
			return GenericStack.fromItemStack(stack);
		}
		if (ingredient instanceof FluidStack stack && !stack.isEmpty()) {
			return GenericStack.fromFluidStack(stack);
		}
		if (ModList.get().isLoaded("appmek") && ModList.get().isLoaded("mekanism")) {
			return AppliedMekanisticsCompat.fromJeiIngredient(ingredient);
		}
		return null;
	}

	public static GenericStack toGenericStackFromTypedIngredient(Object typed) {
		return typed instanceof ITypedIngredient<?> ingredient ? toGenericStack(ingredient) : null;
	}

	public static String getTypedIngredientSearchText(Object typed, boolean namespaceOnly) {
		return typed instanceof ITypedIngredient<?> ingredient
			? getTypedIngredientSearchTextInternal(ingredient, namespaceOnly) : "";
	}

	private static <T> String getTypedIngredientSearchTextInternal(ITypedIngredient<T> typed, boolean namespaceOnly) {
		IJeiRuntime jeiRuntime = getRuntime();
		if (jeiRuntime == null) {
			return "";
		}
		IIngredientHelper<T> helper = jeiRuntime.getIngredientManager().getIngredientHelper(typed.getType());
		T ingredient = typed.getIngredient();
		if (namespaceOnly) {
			ResourceLocation id = helper.getResourceLocation(ingredient);
			return id == null ? "" : "@" + id.getNamespace();
		}
		if (ingredient instanceof ItemStack stack) {
			return stack.getHoverName().getString();
		}
		if (ingredient instanceof FluidStack stack) {
			AEFluidKey key = AEFluidKey.of(stack);
			if (key != null) {
				return key.getDisplayName().getString();
			}
		}
		return helper.getDisplayName(ingredient);
	}

	private static <T> String getTypedIngredientDisplayName(ITypedIngredient<T> typed) {
		IJeiRuntime jeiRuntime = getRuntime();
		if (jeiRuntime == null) {
			return "";
		}
		try {
			IIngredientHelper<T> helper = jeiRuntime.getIngredientManager().getIngredientHelper(typed.getType());
            return helper.getDisplayName(typed.getIngredient());
		} catch (Throwable ignored) {
			return "";
		}
	}

	public static List<ITypedIngredient<?>> getBookmarkList() {
		IJeiRuntime jeiRuntime = getRuntime();
		if (!(jeiRuntime != null && jeiRuntime.getBookmarkOverlay() instanceof BookmarkOverlay overlay)) {
			return Collections.emptyList();
		}
		return ((BookmarkOverlayAccessor) overlay).eap$getBookmarkList().getElements().stream()
			.<ITypedIngredient<?>>map(IElement::getTypedIngredient)
			.toList();
	}

	public static Optional<?> getBookmarkUnderMouse() {
		IJeiRuntime jeiRuntime = getRuntime();
		if (!(jeiRuntime != null && jeiRuntime.getBookmarkOverlay() instanceof BookmarkOverlay overlay)) {
			return Optional.empty();
		}
		return overlay.getIngredientUnderMouse(getGuiMouseX(), getGuiMouseY())
			.map(IClickableIngredientInternal::getElement)
			.map(IElement::getBookmark)
			.flatMap(Optional::stream)
			.findFirst();
	}

	@SuppressWarnings("unchecked")
	public static Optional<RecipeBookmark<?, ?>> getRecipeBookmarkUnderMouse() {
		if (getRuntime() == null) {
			return Optional.empty();
		}
		return getBookmarkUnderMouse()
			.filter(RecipeBookmark.class::isInstance)
			.map(bookmark -> (RecipeBookmark<?, ?>) bookmark);
	}

	public static void addBookmark(ItemStack stack) {
		if (ModCheckUtils.isJeiIntegrationEnabled() && stack != null && !stack.isEmpty()) {
			addBookmarkInternal(VanillaTypes.ITEM_STACK, stack);
		}
	}

	public static void addBookmark(FluidStack stack) {
		if (ModCheckUtils.isJeiIntegrationEnabled() && stack != null && !stack.isEmpty()) {
			addBookmarkInternal(NeoForgeTypes.FLUID_STACK, stack);
		}
	}

	public static void addBookmark(Object chemicalStack) {
		if (ModCheckUtils.isJeiIntegrationEnabled() && chemicalStack != null) {
			addBookmarkUnchecked(chemicalStack);
		}
	}

	private static <T> void addBookmarkInternal(IIngredientType<T> type, T ingredient) {
		IJeiRuntime jeiRuntime = getRuntime();
		if (jeiRuntime == null || !(jeiRuntime.getBookmarkOverlay() instanceof BookmarkOverlay overlay)) {
			return;
		}
		BookmarkList bookmarkList = ((BookmarkOverlayAccessor) overlay).eap$getBookmarkList();
		jeiRuntime.getIngredientManager().createTypedIngredient(type, ingredient, false)
			.map(((BookmarkListAccessor) bookmarkList).eap$getBookmarkFactory()::create)
                  .ifPresent(bookmarkList::add);
	}

	private static void addBookmarkUnchecked(Object ingredient) {
		IJeiRuntime jeiRuntime = getRuntime();
		if (jeiRuntime == null || !(jeiRuntime.getBookmarkOverlay() instanceof BookmarkOverlay overlay)) {
			return;
		}
		BookmarkList bookmarkList = ((BookmarkOverlayAccessor) overlay).eap$getBookmarkList();
		jeiRuntime.getIngredientManager().createTypedIngredient(ingredient, false)
			.map(((BookmarkListAccessor) bookmarkList).eap$getBookmarkFactory()::create)
			.ifPresent(bookmarkList::add);
	}

	private static Optional<ITypedIngredient<?>> getIngredientUnderMouse(Object overlay, double mouseX, double mouseY) {
		if (overlay instanceof IngredientListOverlay ingredientListOverlay) {
			return ingredientListOverlay.getIngredientUnderMouse(mouseX, mouseY)
				.<ITypedIngredient<?>>map(IClickableIngredientInternal::getTypedIngredient)
				.findFirst();
		}
		if (overlay instanceof BookmarkOverlay bookmarkOverlay) {
			return bookmarkOverlay.getIngredientUnderMouse(mouseX, mouseY)
				.<ITypedIngredient<?>>map(IClickableIngredientInternal::getTypedIngredient)
				.findFirst();
		}
		return Optional.empty();
	}

	private static double getGuiMouseX() {
		var minecraft = Minecraft.getInstance();
		return minecraft.mouseHandler.xpos() * minecraft.getWindow().getGuiScaledWidth() / minecraft.getWindow().getScreenWidth();
	}

	private static double getGuiMouseY() {
		var minecraft = Minecraft.getInstance();
		return minecraft.mouseHandler.ypos() * minecraft.getWindow().getGuiScaledHeight() / minecraft.getWindow().getScreenHeight();
	}
}
