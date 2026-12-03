package com.extendedae_plus.network;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageHelper;
import appeng.core.definitions.AEItems;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.me.helpers.PlayerSource;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.util.uploadPattern.ExtendedAEPatternUploadUtil;
import com.extendedae_plus.util.wireless.WirelessTerminalLocator;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * C2S: 合成链（EMI 配方树 / BoM）一键批量编码并上传。
 * <p>
 * 服务端只查一次网络与供应器列表，逐个样板按「装配矩阵 → 依映射匹配的供应器 → 背包」三段回退，
 * 最后只回一条汇总消息（避免 N 个节点刷 N 条聊天）。
 * <p>
 * {@code providerSearchKey} 由客户端依据自己的 {@code recipe_type_names.json} 解析后传入：
 * 映射表由客户端的映射管理界面维护，服务端那份对本流程无作用，
 * 若改为服务端解析会导致合成树上的映射标记与实际上传目标不一致。
 */
public class BatchCreateAndUploadPatternC2SPacket implements CustomPacketPayload {
	public static final Type<BatchCreateAndUploadPatternC2SPacket> TYPE = new Type<>(
		Identifier.fromNamespaceAndPath(ExtendedAEPlus.MODID, "batch_create_and_upload_pattern"));

	/** 单封包条目上限，客户端超出时自行分批发送。 */
	public static final int MAX_ENTRIES = 64;

	/**
	 * @param providerSearchKey 映射出的供应器搜索词；空串表示该配方类型没有自定义映射。
	 */
	public record Entry(
		Identifier recipeId,
		boolean isCraftingPattern,
		List<ItemStack> selectedIngredients,
		List<ItemStack> outputs,
		String providerSearchKey
	) {}

	public static final StreamCodec<RegistryFriendlyByteBuf, BatchCreateAndUploadPatternC2SPacket> STREAM_CODEC =
		StreamCodec.of(
			(buf, pkt) -> {
				buf.writeBoolean(pkt.isAllowSubstitutes);
				buf.writeBoolean(pkt.isFluidSubstitutes);
				buf.writeVarInt(pkt.entries.size());
				for (Entry entry : pkt.entries) {
					buf.writeIdentifier(entry.recipeId());
					buf.writeBoolean(entry.isCraftingPattern());
					ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(buf, entry.selectedIngredients());
					ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(buf, entry.outputs());
					buf.writeUtf(entry.providerSearchKey() == null ? "" : entry.providerSearchKey());
				}
			},
			buf -> {
				boolean isAllowSubstitutes = buf.readBoolean();
				boolean isFluidSubstitutes = buf.readBoolean();
				int count = Math.min(buf.readVarInt(), MAX_ENTRIES);
				List<Entry> entries = new ArrayList<>(count);
				for (int i = 0; i < count; i++) {
					Identifier recipeId = buf.readIdentifier();
					boolean isCraftingPattern = buf.readBoolean();
					List<ItemStack> ingredients = ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(buf);
					List<ItemStack> outputs = ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(buf);
					String searchKey = buf.readUtf();
					entries.add(new Entry(recipeId, isCraftingPattern, ingredients, outputs, searchKey));
				}
				return new BatchCreateAndUploadPatternC2SPacket(entries, isAllowSubstitutes, isFluidSubstitutes);
			}
		);

	private final List<Entry> entries;
	private final boolean isAllowSubstitutes;
	private final boolean isFluidSubstitutes;

	public BatchCreateAndUploadPatternC2SPacket(List<Entry> entries,
	                                            boolean isAllowSubstitutes,
	                                            boolean isFluidSubstitutes) {
		this.entries = entries;
		this.isAllowSubstitutes = isAllowSubstitutes;
		this.isFluidSubstitutes = isFluidSubstitutes;
	}

	public static void handle(final BatchCreateAndUploadPatternC2SPacket msg, final IPayloadContext ctx) {
		ctx.enqueueWork(() -> {
			if (!(ctx.player() instanceof ServerPlayer player)) {
				return;
			}
			if (msg.entries.isEmpty()) {
				return;
			}

			var terminal = WirelessTerminalLocator.find(player);
			IGrid grid = WirelessTerminalLocator.getConnectedGrid(player, terminal);
			if (grid == null) {
				player.sendSystemMessage(Component.translatable("message.extendedae_plus.no_network"), false);
				return;
			}

			// 供应器列表整批复用一次快照：逐个查会在大树上重复遍历整个网络的机器类。
			List<PatternContainer> providers = ExtendedAEPatternUploadUtil.listAvailableProvidersFromGrid(grid);
			// 已存在样板集合同样只建一次：逐个样板扫全网是 O(样板数 × 供应器数 × 槽位数)。
			Set<ItemStack> existingPatterns = ExtendedAEPatternUploadUtil.collectExistingPatterns(grid, providers);

			int toMatrix = 0;
			int toProvider = 0;
			int toInventory = 0;
			int noRecipe = 0;
			int duplicate = 0;
			int failed = 0;
			boolean outOfBlankPatterns = false;

			for (Entry entry : msg.entries) {
				var recipeOpt = ((RecipeManager) player.level().recipeAccess()).byKey(ResourceKey.create(Registries.RECIPE, entry.recipeId()));
				if (recipeOpt.isEmpty()) {
					noRecipe++;
					continue;
				}

				// 先编码再扣空白样板：编码本身不消耗材料，这样重复项与编码失败都不会白扣。
				ItemStack pattern = encodePattern(
					recipeOpt.get(),
					entry.isCraftingPattern(),
					entry.selectedIngredients(),
					entry.outputs(),
					msg.isAllowSubstitutes,
					msg.isFluidSubstitutes,
					player
				);
				if (pattern.isEmpty()) {
					failed++;
					continue;
				}

				// 反复按一键编码时不该在网络里堆一摞重复样板：装配矩阵与供应器都算已存在。
				if (ExtendedAEPatternUploadUtil.containsPattern(existingPatterns, pattern)) {
					duplicate++;
					continue;
				}

				if (!consumeBlankPattern(player, grid)) {
					outOfBlankPatterns = true;
					break;
				}

				// 装配矩阵只收合成/锻造/切石样板，处理样板必然落到下一段。
				if (ExtendedAEPatternUploadUtil.uploadPatternToMatrix(player, pattern, grid, true)) {
					ExtendedAEPatternUploadUtil.rememberPattern(existingPatterns, pattern);
					toMatrix++;
					continue;
				}

				if (ExtendedAEPatternUploadUtil.uploadPatternToMatchingProvider(
						player, pattern, providers, entry.providerSearchKey())) {
					ExtendedAEPatternUploadUtil.rememberPattern(existingPatterns, pattern);
					toProvider++;
					continue;
				}

				// 落背包的也登记：服务端不能依赖客户端已按配方去重，
				// 否则一个塞满同一条目的封包会白扣掉整叠空白样板。
				ExtendedAEPatternUploadUtil.rememberPattern(existingPatterns, pattern);
				if (!player.getInventory().add(pattern)) {
					player.drop(pattern.copy(), false);
				}
				toInventory++;
			}

			player.sendSystemMessage(Component.translatable(
				"message.extendedae_plus.bom_encode.summary",
				toMatrix, toProvider, toInventory), false);

			if (duplicate > 0) {
				player.sendSystemMessage(Component.translatable(
					"message.extendedae_plus.bom_encode.skipped_duplicate", duplicate), false);
			}
			if (noRecipe > 0) {
				player.sendSystemMessage(Component.translatable(
					"message.extendedae_plus.bom_encode.skipped_no_recipe", noRecipe), false);
			}
			if (failed > 0) {
				player.sendSystemMessage(Component.translatable(
					"message.extendedae_plus.bom_encode.failed", failed), false);
			}
			if (outOfBlankPatterns) {
				player.sendSystemMessage(Component.translatable("message.extendedae_plus.no_blank_pattern"), false);
			}
		});
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	private static boolean consumeBlankPattern(ServerPlayer player, IGrid grid) {
		AEItemKey blankPatternKey = AEItemKey.of(AEItems.BLANK_PATTERN.stack());
		IEnergyService energy = grid.getEnergyService();
		MEStorage storage = grid.getStorageService().getInventory();

		long extracted = StorageHelper.poweredExtraction(
			energy,
			storage,
			blankPatternKey,
			1,
			new PlayerSource(player)
		);
		return extracted > 0;
	}

	private static ItemStack encodePattern(
		RecipeHolder<?> recipeHolder,
		boolean isCrafting,
		List<ItemStack> selectedIngredients,
		List<ItemStack> selectedOutputs,
		boolean isAllowSubstitutes,
		boolean isFluidSubstitutes,
		ServerPlayer player
	) {
		try {
			if (isCrafting && recipeHolder.value() instanceof CraftingRecipe) {
				@SuppressWarnings("unchecked")
				RecipeHolder<CraftingRecipe> craftingHolder = (RecipeHolder<CraftingRecipe>) (RecipeHolder<?>) recipeHolder;

				ItemStack[] inputs = new ItemStack[9];
				for (int i = 0; i < 9; i++) {
					if (i < selectedIngredients.size()) {
						inputs[i] = selectedIngredients.get(i).copy();
					} else {
						inputs[i] = ItemStack.EMPTY;
					}
				}

				ItemStack output = ItemStack.EMPTY;
				if (!selectedOutputs.isEmpty()) {
					output = selectedOutputs.get(0).copy();
				}
				if (output.isEmpty()) {
					output = recipeHolder.value().display().stream().findFirst().orElseThrow().result().resolveForFirstStack(ContextMap.EMPTY);
				}

				ItemStack encodedPattern = PatternDetailsHelper.encodeCraftingPattern(
					craftingHolder,
					inputs,
					output,
					isAllowSubstitutes,
					isFluidSubstitutes
				);
				CustomData.update(DataComponents.CUSTOM_DATA, encodedPattern, tag -> tag.putString("encodePlayer", player.getGameProfile().name()));
				return encodedPattern;
			}

			List<GenericStack> inputs = new ArrayList<>();
			List<GenericStack> outputs = new ArrayList<>();

			for (ItemStack item : selectedIngredients) {
				if (!item.isEmpty()) {
					GenericStack stack = GenericStack.unwrapItemStack(item);
					if (stack == null) {
						stack = GenericStack.fromItemStack(item);
					}
					if (stack != null) {
						inputs.add(stack);
					}
				}
			}

			for (ItemStack item : selectedOutputs) {
				if (!item.isEmpty()) {
					GenericStack stack = GenericStack.unwrapItemStack(item);
					if (stack == null) {
						stack = GenericStack.fromItemStack(item);
					}
					if (stack != null) {
						outputs.add(stack);
					}
				}
			}

			ItemStack encodedPattern = PatternDetailsHelper.encodeProcessingPattern(inputs, outputs);
			CustomData.update(DataComponents.CUSTOM_DATA, encodedPattern, tag -> tag.putString("encodePlayer", player.getGameProfile().name()));
			return encodedPattern;
		} catch (RuntimeException exception) {
			ExtendedAEPlus.LOGGER.debug("Failed to encode EMI batch pattern {}", recipeHolder.id(), exception);
			return ItemStack.EMPTY;
		}
	}
}
