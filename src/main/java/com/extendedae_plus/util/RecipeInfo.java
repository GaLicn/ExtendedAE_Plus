package com.extendedae_plus.util;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 配方完整信息（包含配方ID、输入槽位候选项、输出）
 */
public class RecipeInfo {
	private final ResourceLocation recipeId;
	private final boolean craftingRecipe;
	private final List<List<GenericStack>> inputs;
	private final List<GenericStack> outputs;

	public RecipeInfo(
		ResourceLocation recipeId,
		boolean craftingRecipe,
		List<List<GenericStack>> inputs,
		List<GenericStack> outputs
	) {
		this.recipeId = recipeId;
		this.craftingRecipe = craftingRecipe;
		this.inputs = inputs;
		this.outputs = outputs;
	}

	public ResourceLocation getRecipeId() {
		return recipeId;
	}

	public boolean isCraftingRecipe() {
		return craftingRecipe;
	}

	public List<GenericStack> getOutputs() {
		return outputs;
	}

	public List<ItemStack> selectInputs() {
		List<ItemStack> selected = new ArrayList<>();
		for (List<GenericStack> slotOptions : inputs) {
			selected.add(slotOptions.isEmpty() ? ItemStack.EMPTY : toItemStack(slotOptions.getFirst()));
		}
		return selected;
	}

	private ItemStack toItemStack(GenericStack stack) {
		if (stack.what() instanceof AEItemKey itemKey) {
			return itemKey.toStack((int) stack.amount());
		}
		if (stack.what() instanceof AEFluidKey) {
			return GenericStack.wrapInItemStack(stack);
		}
		return ItemStack.EMPTY;
	}
}

