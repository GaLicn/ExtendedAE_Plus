package com.extendedae_plus.compat.emi;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.extendedae_plus.network.CreateAndUploadPatternC2SPacket;
import com.extendedae_plus.util.RecipeInfo;
import dev.emi.emi.bom.BoM;
import dev.emi.emi.bom.MaterialNode;
import dev.emi.emi.bom.MaterialTree;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class EmiBoMPatternEncoder {
	private EmiBoMPatternEncoder() {}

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
			PacketDistributor.sendToServer(new CreateAndUploadPatternC2SPacket(
				info.getRecipeId(),
				info.isCraftingRecipe(),
				info.selectInputs(),
				convertOutputsToItemStacks(info),
				isAllowSubstitutes,
				isFluidSubstitutes
			));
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
