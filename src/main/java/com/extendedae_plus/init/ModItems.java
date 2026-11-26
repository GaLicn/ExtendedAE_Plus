package com.extendedae_plus.init;

import appeng.api.parts.IPart;
import appeng.api.parts.PartModels;
import appeng.items.parts.PartModelsHelper;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.items.BasicCoreItem;
import com.extendedae_plus.items.EntitySpeedTickerPartItem;
import com.extendedae_plus.items.InfinityBigIntegerCellItem;
import com.extendedae_plus.items.InfinityCoreItem;
import com.extendedae_plus.items.materials.ChannelCardItem;
import com.extendedae_plus.items.materials.EntitySpeedCardItem;
import com.extendedae_plus.items.materials.ExtendedPatternProviderExpansionCardItem;
import com.extendedae_plus.items.materials.VirtualCraftingCardItem;
import com.extendedae_plus.items.tools.MirrorPatternBindingToolItem;
import com.extendedae_plus.items.tools.UltimateSuperAssemblerMatrixBuilderItem;
import com.extendedae_plus.util.ModCheckUtils;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ExtendedAEPlus.MODID);

    public static final RegistryObject<Item> WIRELESS_TRANSCEIVER = ITEMS.register(
            "wireless_transceiver",
            () -> new BlockItem(ModBlocks.WIRELESS_TRANSCEIVER.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> LABELED_WIRELESS_TRANSCEIVER = ITEMS.register(
            "labeled_wireless_transceiver",
            () -> new BlockItem(ModBlocks.LABELED_WIRELESS_TRANSCEIVER.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> NETWORK_PATTERN_CONTROLLER = ITEMS.register(
            "network_pattern_controller",
            () -> new BlockItem(ModBlocks.NETWORK_PATTERN_CONTROLLER.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> CIRCUIT_CUTTER_PLUS = ITEMS.register(
            "circuit_cutter_plus", () -> new BlockItem(ModBlocks.CIRCUIT_CUTTER_PLUS.get(), new Item.Properties()));

    // 装配矩阵上传核心（方块物品）
    public static final RegistryObject<Item> ASSEMBLER_MATRIX_UPLOAD_CORE = ITEMS.register(
            "assembler_matrix_upload_core",
            () -> new BlockItem(ModBlocks.ASSEMBLER_MATRIX_UPLOAD_CORE.get(), new Item.Properties())
    );

    //超级装配矩阵速度核心
    public static final RegistryObject<Item> ASSEMBLER_MATRIX_SPEED_PLUS = ITEMS.register(
            "assembler_matrix_speed_plus",
            ()-> new BlockItem(ModBlocks.ASSEMBLER_MATRIX_SPEED_PLUS.get(), new Item.Properties())
    );

    //超级装配矩阵合成核心
    public static final RegistryObject<Item> ASSEMBLER_MATRIX_CRAFTER_PLUS = ITEMS.register(
            "assembler_matrix_crafter_plus",
            ()-> new BlockItem(ModBlocks.ASSEMBLER_MATRIX_CRAFTER_PLUS.get(), new Item.Properties())
    );

    //超级装配矩阵样板核心
    public static final RegistryObject<Item> ASSEMBLER_MATRIX_PATTERN_PLUS = ITEMS.register(
            "assembler_matrix_pattern_plus",
            ()-> new BlockItem(ModBlocks.ASSEMBLER_MATRIX_PATTERN_PLUS.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> ASSEMBLER_MATRIX_HYBRID_PLUS = ITEMS.register(
            "assembler_matrix_hybrid_plus",
            () -> new BlockItem(ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> SUPER_ASSEMBLER_MATRIX_FRAME = ITEMS.register(
            "super_assembler_matrix_frame",
            () -> new BlockItem(ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> SUPER_ASSEMBLER_MATRIX_WALL = ITEMS.register(
            "super_assembler_matrix_wall",
            () -> new BlockItem(ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get(), new Item.Properties())
    );

    public static final RegistryObject<UltimateSuperAssemblerMatrixBuilderItem> ULTIMATE_SUPER_ASSEMBLER_MATRIX_BUILDER = ITEMS.register(
            "ultimate_super_assembler_matrix_builder",
            () -> new UltimateSuperAssemblerMatrixBuilderItem(new Item.Properties())
    );

    // Crafting Accelerators
    public static final RegistryObject<Item> CRAFTING_ACCELERATOR_4x = ITEMS.register(
            "4x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.CRAFTING_ACCELERATOR_4x.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> CRAFTING_ACCELERATOR_16x = ITEMS.register(
            "16x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.CRAFTING_ACCELERATOR_16x.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> CRAFTING_ACCELERATOR_64x = ITEMS.register(
            "64x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.CRAFTING_ACCELERATOR_64x.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> CRAFTING_ACCELERATOR_256x = ITEMS.register(
            "256x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.CRAFTING_ACCELERATOR_256x.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> CRAFTING_ACCELERATOR_1024x = ITEMS.register(
            "1024x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.CRAFTING_ACCELERATOR_1024x.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> MIRROR_PATTERN_PROVIDER = ITEMS.register(
            "mirror_pattern_provider",
            () -> new BlockItem(ModBlocks.MIRROR_PATTERN_PROVIDER.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> TAG_INVENTORY_ME_INTERFACE = ITEMS.register(
            "tag_inventory_me_interface",
            () -> new BlockItem(ModBlocks.TAG_INVENTORY_ME_INTERFACE.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> C_H716 = ITEMS.register(
            "c-h716",
            () -> new BlockItem(ModBlocks.C_H716.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> FISH_DAN = ITEMS.register(
            "fish_dan_",
            () -> new BlockItem(ModBlocks.FISH_DAN.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> _LENG = ITEMS.register(
            "_leng",
            () -> new BlockItem(ModBlocks._LENG.get(), new Item.Properties())
    );

    public static final RegistryObject<Item> XBAI = ITEMS.register(
            "xbai",
            () -> new BlockItem(ModBlocks.XBAI.get(), new Item.Properties())
    );

    public static final RegistryObject<MirrorPatternBindingToolItem> MIRROR_PATTERN_BINDING_TOOL = ITEMS.register(
            "mirror_pattern_binding_tool",
            () -> new MirrorPatternBindingToolItem(new Item.Properties())
    );

    public static final RegistryObject<EntitySpeedTickerPartItem> ENTITY_TICKER_PART_ITEM = ITEMS.register(
            "entity_speed_ticker",
            () -> new EntitySpeedTickerPartItem(new Item.Properties())
    );

    // AE Upgrade Cards: 实体加速卡（四个等级：x2,x4,x8,x16）
    // 单一实体加速卡 Item（不同等级由 ItemStack.nbt 存储）
    public static final RegistryObject<EntitySpeedCardItem> ENTITY_SPEED_CARD = ITEMS.register(
            "entity_speed_card",
            () -> new EntitySpeedCardItem(new Item.Properties())
    );

    public static final RegistryObject<InfinityBigIntegerCellItem> INFINITY_BIGINTEGER_CELL = ITEMS.register(
            "infinity_biginteger_cell", () -> new InfinityBigIntegerCellItem(new Item.Properties())
    );

    // 频道卡（作为 AE 升级卡使用）
    public static final RegistryObject<ChannelCardItem> CHANNEL_CARD = ITEMS.register(
            "channel_card",
            () -> new ChannelCardItem(new Item.Properties())
    );

    // 虚拟合成卡
    public static final RegistryObject<VirtualCraftingCardItem> VIRTUAL_CRAFTING_CARD = ITEMS.register(
            "virtual_crafting_card",
            () -> new VirtualCraftingCardItem(new Item.Properties())
    );

    public static final RegistryObject<ExtendedPatternProviderExpansionCardItem> EXTENDED_PATTERN_PROVIDER_EXPANSION_CARD_PLUS = ITEMS.register(
            "extended_pattern_provider_expansion_card_plus",
            () -> new ExtendedPatternProviderExpansionCardItem(new Item.Properties())
    );

    public static final RegistryObject<BasicCoreItem> BASIC_CORE = ITEMS.register(
            "basic_core",
            () -> new BasicCoreItem(new Item.Properties())
    );
    public static final RegistryObject<Item> STORAGE_CORE = ITEMS.register(
            "storage_core",
            () -> new Item(new Item.Properties())
    );
    public static final RegistryObject<Item> SPATIAL_CORE = ITEMS.register(
            "spatial_core",
            () -> new Item(new Item.Properties())
    );
    // 吞噬核心。实现 Equipable 以支持潜行右键装备到头部槽位，装备后由客户端渲染器绘制黑洞。
    public static final RegistryObject<InfinityCoreItem> INFINITY_CORE = ITEMS.register(
            "infinity_core",
            () -> new InfinityCoreItem(new Item.Properties().rarity(Rarity.EPIC))
    );
    public static final RegistryObject<Item> OBLIVION_SINGULARITY = ITEMS.register(
            "oblivion_singularity",
            () -> new Item(new Item.Properties())
    );
    public static final RegistryObject<Item> ENERGY_STORAGE_CORE;
    public static final RegistryObject<Item> QUANTUM_STORAGE_CORE;

    static {
        if (ModCheckUtils.isAppfluxLoading()) {
            ENERGY_STORAGE_CORE = ITEMS.register(
                    "energy_storage_core",
                    () -> new Item(new Item.Properties())
            );
        } else {
            ENERGY_STORAGE_CORE = null;
        }

        if (ModCheckUtils.isAAELoading()) {
            QUANTUM_STORAGE_CORE = ITEMS.register(
                    "quantum_storage_core",
                    () -> new Item(new Item.Properties())
            );
        } else {
            QUANTUM_STORAGE_CORE = null;
        }
    }

    private ModItems() {}

    /**
     * 为 PartItem 注册 AE2 部件模型。
     * 在客户端进行模型/几何体注册时调用。
     */
    public static void registerPartModels() {
        PartModels.registerModels(
                PartModelsHelper.createModels(
                        ENTITY_TICKER_PART_ITEM.get().getPartClass().asSubclass(IPart.class)
                )
        );
    }

    /**
     * 工厂：创建带 multiplier 的实体加速卡 ItemStack（2/4/8/16）
     */
    public static ItemStack createEntitySpeedCardStack(int multiplier) {
        return EntitySpeedCardItem.withMultiplier(multiplier);
    }
}
