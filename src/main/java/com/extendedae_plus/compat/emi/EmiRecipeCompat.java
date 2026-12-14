package com.extendedae_plus.compat.emi;

import appeng.api.stacks.GenericStack;
import com.extendedae_plus.util.RecipeInfo;
import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;

import javax.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * EMI 配方查询与 {@link RecipeInfo} 构建工厂（对应 JEI 路径的 {@code RecipeFinderUtil}）。
 * 仅在 ModList 确认 emi 已加载时调用；类内 EMI 引用随方法调用惰性解析，
 * 未装 EMI 时加载本类不会触发 dev.emi 类解析。
 */
public final class EmiRecipeCompat {
	private EmiRecipeCompat() {}

	/**
	 * 悬浮产物 → 产出它的配方列表。
	 * 对齐 JEI 路径的 OUTPUT focus 语义（findRecipesByIngredient 实为按输出反查）。
	 */
	public static List<RecipeInfo> findRecipesByOutput(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return List.of();
		}
		try {
			List<EmiRecipe> recipes = EmiApi.getRecipeManager().getRecipesByOutput(EmiStack.of(stack));
			List<RecipeInfo> results = new ArrayList<>();
			for (EmiRecipe recipe : recipes) {
				RecipeInfo info = fromEmiRecipe(recipe);
				if (info != null) {
					results.add(info);
				}
			}
			return results;
		} catch (Throwable ignored) {
			return List.of();
		}
	}

	/**
	 * EmiRecipe → RecipeInfo。
	 * 合成配方：材料布局取自客户端同步的原版注册表（行主序、含空槽），保证 3x3 槽位保真；
	 * 处理配方：材料/产物取自 EMI 栈，键类型覆盖由 {@link EmiStackCompat} 决定，
	 * 因此物品、流体与已注册转换器的自定义键（如 Mekanism 化学品）均可参与。
	 */
	public static RecipeInfo fromEmiRecipe(EmiRecipe recipe) {
		Recipe<?> vanilla = findBackingRecipe(recipe);
		return vanilla == null ? null : fromEmiRecipe(recipe, vanilla);
	}

	@Nullable
	public static Recipe<?> findBackingRecipe(@Nullable EmiRecipe recipe) {
		var level = Minecraft.getInstance().level;
		if (recipe == null || level == null) return null;
		Recipe<?> backing = recipe.getBackingRecipe();
		if (backing != null) return backing;
		return recipe.getId() == null ? null : level.getRecipeManager().byKey(recipe.getId()).orElse(null);
	}

	@Nullable
	public static RecipeInfo fromEmiRecipe(EmiRecipe recipe, Recipe<?> vanilla) {
		boolean crafting = vanilla instanceof CraftingRecipe;

		List<GenericStack> outputs = new ArrayList<>();
		for (EmiStack output : recipe.getOutputs()) {
			GenericStack converted = EmiStackCompat.toGenericStack(output);
			if (converted != null) outputs.add(converted);
		}
		if (outputs.isEmpty()) {
			return null;
		}

		List<List<GenericStack>> inputs;
		if (crafting && vanilla instanceof ShapedRecipe shaped) {
			// 有序配方：getIngredients() 是宽×高的紧凑行主序，必须按宽度还原到 3x3 的真实槽位
			// （如 1x3 竖条形的材料应位于槽位 0,3,6），否则 AE2 解码时 matches() 复验失败 → 无效样板。
			var ingredients = shaped.getIngredients();
			int width = Math.max(1, shaped.getWidth());
			List<List<GenericStack>> grid = new ArrayList<>(9);
			for (int i = 0; i < 9; i++) {
				grid.add(new ArrayList<>());
			}
			for (int i = 0; i < ingredients.size() && i < 9; i++) {
				int slot = (i / width) * 3 + (i % width);
				ItemStack[] items = ingredients.get(i).getItems();
				if (items.length > 0 && !items[0].isEmpty()) {
					GenericStack gs = GenericStack.fromItemStack(items[0].copy());
					if (gs != null) {
						grid.get(slot).add(gs);
					}
				}
			}
			inputs = grid;
		} else if (crafting) {
			// 无序合成：顺序无关，紧凑填充即可
			inputs = new ArrayList<>();
			for (var ingredient : ((CraftingRecipe) vanilla).getIngredients()) {
				List<GenericStack> candidates = new ArrayList<>();
				ItemStack[] items = ingredient.getItems();
				if (items.length > 0 && !items[0].isEmpty()) {
					GenericStack gs = GenericStack.fromItemStack(items[0].copy());
					if (gs != null) {
						candidates.add(gs);
					}
				}
				inputs.add(candidates);
			}
		} else {
			inputs = new ArrayList<>();
			for (EmiIngredient slot : recipe.getInputs()) {
				List<GenericStack> candidates = new ArrayList<>();
				for (EmiStack option : slot.getEmiStacks()) {
					GenericStack gs = EmiStackCompat.toGenericStack(option);
					if (gs != null) {
						candidates.add(new GenericStack(gs.what(), slot.getAmount()));
					}
				}
				inputs.add(candidates);
			}
		}

		return new RecipeInfo(vanilla, crafting, inputs, outputs);
	}
}
