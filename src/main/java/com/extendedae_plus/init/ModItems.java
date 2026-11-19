package com.extendedae_plus.init;

import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.items.BasicCoreItem;
import com.extendedae_plus.items.EnergyStorageCoreItem;
import com.extendedae_plus.items.InfinityBigIntegerCellItem;
import com.extendedae_plus.items.InfinityCoreItem;
import com.extendedae_plus.items.QuantumStorageCoreItem;
import com.extendedae_plus.items.SpatialCoreItem;
import com.extendedae_plus.items.StorageCoreItem;
import com.extendedae_plus.items.materials.ChannelCardItem;
import com.extendedae_plus.items.materials.ExtendedPatternProviderExpansionCardItem;
import com.extendedae_plus.items.materials.VirtualCraftingCardItem;
import com.extendedae_plus.items.tools.MirrorPatternBindingToolItem;
import com.extendedae_plus.items.tools.UltimateSuperAssemblerMatrixBuilderItem;
import com.extendedae_plus.util.ModCheckUtils;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ExtendedAEPlus.MODID);
    public static final DeferredItem<Item> WIRELESS_TRANSCEIVER = ITEMS.register(
            "wireless_transceiver",
            () -> new BlockItem(ModBlocks.WIRELESS_TRANSCEIVER.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LABELED_WIRELESS_TRANSCEIVER = ITEMS.register(
            "labeled_wireless_transceiver",
            () -> new BlockItem(ModBlocks.LABELED_WIRELESS_TRANSCEIVER.get(), new Item.Properties())
    );
    // Crafting Accelerators
    public static final DeferredItem<Item> ACCELERATOR_4x = ITEMS.register(
            "4x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.ACCELERATOR_4x.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> ACCELERATOR_16x = ITEMS.register(
            "16x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.ACCELERATOR_16x.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> ACCELERATOR_64x = ITEMS.register(
            "64x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.ACCELERATOR_64x.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> ACCELERATOR_256x = ITEMS.register(
            "256x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.ACCELERATOR_256x.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> ACCELERATOR_1024x = ITEMS.register(
            "1024x_crafting_accelerator",
            () -> new BlockItem(ModBlocks.ACCELERATOR_1024x.get(), new Item.Properties())
    );
    // 频道卡：用于AE机器的无线频道连接
    public static final DeferredItem<ChannelCardItem> CHANNEL_CARD = ITEMS.register(
            "channel_card",
            () -> new ChannelCardItem(new Item.Properties())
    );
    public static final DeferredItem<VirtualCraftingCardItem> VIRTUAL_CRAFTING_CARD = ITEMS.register(
            "virtual_crafting_card",
            () -> new VirtualCraftingCardItem(new Item.Properties())
    );
    public static final DeferredItem<ExtendedPatternProviderExpansionCardItem> EXTENDED_PATTERN_PROVIDER_EXPANSION_CARD_PLUS = ITEMS.register(
            "extended_pattern_provider_expansion_card_plus",
            () -> new ExtendedPatternProviderExpansionCardItem(new Item.Properties())
    );
    // 装配矩阵上传核心物品
    public static final DeferredItem<Item> ASSEMBLER_MATRIX_UPLOAD_CORE = ITEMS.register(
            "assembler_matrix_upload_core",
            () -> new BlockItem(ModBlocks.ASSEMBLER_MATRIX_UPLOAD_CORE.get(), new Item.Properties())
    );
    //超级装配矩阵速度核心
    public static final DeferredItem<Item> ASSEMBLER_MATRIX_SPEED_PLUS = ITEMS.register(
            "assembler_matrix_speed_plus",
            ()->new BlockItem(ModBlocks.ASSEMBLER_MATRIX_SPEED_PLUS.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> ASSEMBLER_MATRIX_CRAFTER_PLUS = ITEMS.register(
            "assembler_matrix_crafter_plus",
            ()->new BlockItem(ModBlocks.ASSEMBLER_MATRIX_CRAFTER_PLUS.get(),  new Item.Properties())
    );
    public static final DeferredItem<Item> ASSEMBLER_MATRIX_PATTERN_PLUS = ITEMS.register(
            "assembler_matrix_pattern_plus",
            () -> new BlockItem(ModBlocks.ASSEMBLER_MATRIX_PATTERN_PLUS.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> ASSEMBLER_MATRIX_HYBRID_PLUS = ITEMS.register(
            "assembler_matrix_hybrid_plus",
            () -> new BlockItem(ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> SUPER_ASSEMBLER_MATRIX_FRAME = ITEMS.register(
            "super_assembler_matrix_frame",
            () -> new BlockItem(ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> SUPER_ASSEMBLER_MATRIX_WALL = ITEMS.register(
            "super_assembler_matrix_wall",
            () -> new BlockItem(ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> MIRROR_PATTERN_PROVIDER = ITEMS.register(
            "mirror_pattern_provider",
            () -> new BlockItem(ModBlocks.MIRROR_PATTERN_PROVIDER_BLOCK.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> TAG_INVENTORY_ME_INTERFACE = ITEMS.register(
            "tag_inventory_me_interface",
            () -> new BlockItem(ModBlocks.TAG_INVENTORY_ME_INTERFACE.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> CRYSTAL_ASSEMBLER_PLUS = ITEMS.register(
            "crystal_assembler_plus",
            () -> new BlockItem(ModBlocks.CRYSTAL_ASSEMBLER_PLUS.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> CIRCUIT_CUTTER_PLUS = ITEMS.register(
            "circuit_cutter_plus",
            () -> new BlockItem(ModBlocks.CIRCUIT_CUTTER_PLUS.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> DISGUISED_BLOCK = ITEMS.register(
            "disguised_block",
            () -> new BlockItem(ModBlocks.DISGUISED_BLOCK.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> C_H716 = ITEMS.register(
            "c-h716",
            () -> new BlockItem(ModBlocks.C_H716.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> FISH_DAN = ITEMS.register(
            "fish_dan_",
            () -> new BlockItem(ModBlocks.FISH_DAN.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> _LENG = ITEMS.register(
            "_leng",
            () -> new BlockItem(ModBlocks._LENG.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> XBAI = ITEMS.register(
            "xbai",
            () -> new BlockItem(ModBlocks.XBAI.get(), new Item.Properties())
    );
    public static final DeferredItem<MirrorPatternBindingToolItem> MIRROR_PATTERN_BINDING_TOOL = ITEMS.register(
            "mirror_pattern_binding_tool",
            () -> new MirrorPatternBindingToolItem(new Item.Properties())
    );
    public static final DeferredItem<UltimateSuperAssemblerMatrixBuilderItem> ULTIMATE_SUPER_ASSEMBLER_MATRIX_BUILDER = ITEMS.register(
            "ultimate_super_assembler_matrix_builder",
            () -> new UltimateSuperAssemblerMatrixBuilderItem(new Item.Properties().rarity(Rarity.EPIC))
    );
    static final DeferredItem<Item> NETWORK_PATTERN_CONTROLLER = ITEMS.register(
            "network_pattern_controller",
            () -> new BlockItem(ModBlocks.NETWORK_PATTERN_CONTROLLER.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> INFINITY_BIGINTEGER_CELL_ITEM = ITEMS.register(
            "infinity_biginteger_cell", InfinityBigIntegerCellItem::new
    );

    // ==================== 基础核心及相关物品 ====================
    // 基础核心 - 各类独立阶段核心的起始材料。
    public static final DeferredItem<BasicCoreItem> BASIC_CORE = ITEMS.register(
            "basic_core",
            () -> new BasicCoreItem(new Item.Properties())
    );
    // 存储核心阶段独立注册，配方直接通过物品区分。
    public static final DeferredItem<StorageCoreItem> STORAGE_CORE_1 = ITEMS.register("storage_core_1",
            () -> new StorageCoreItem(new Item.Properties().rarity(Rarity.COMMON), 1));
    public static final DeferredItem<StorageCoreItem> STORAGE_CORE_2 = ITEMS.register("storage_core_2",
            () -> new StorageCoreItem(new Item.Properties().rarity(Rarity.UNCOMMON), 2));
    public static final DeferredItem<StorageCoreItem> STORAGE_CORE_3 = ITEMS.register("storage_core_3",
            () -> new StorageCoreItem(new Item.Properties().rarity(Rarity.RARE), 3));
    public static final DeferredItem<StorageCoreItem> STORAGE_CORE_4 = ITEMS.register("storage_core_4",
            () -> new StorageCoreItem(new Item.Properties().rarity(Rarity.EPIC), 4));
    // 完整存储核心
    public static final DeferredItem<Item> STORAGE_CORE = ITEMS.register(
            "storage_core",
            () -> new Item(new Item.Properties().fireResistant().rarity(Rarity.EPIC))
    );
    // 空间核心阶段独立注册，配方不再依赖组件数据。
    public static final DeferredItem<SpatialCoreItem> SPATIAL_CORE_1 = ITEMS.register("spatial_core_1",
            () -> new SpatialCoreItem(new Item.Properties().rarity(Rarity.COMMON), 1));
    public static final DeferredItem<SpatialCoreItem> SPATIAL_CORE_2 = ITEMS.register("spatial_core_2",
            () -> new SpatialCoreItem(new Item.Properties().rarity(Rarity.UNCOMMON), 2));
    public static final DeferredItem<SpatialCoreItem> SPATIAL_CORE_3 = ITEMS.register("spatial_core_3",
            () -> new SpatialCoreItem(new Item.Properties().rarity(Rarity.RARE), 3));
    public static final DeferredItem<SpatialCoreItem> SPATIAL_CORE_4 = ITEMS.register("spatial_core_4",
            () -> new SpatialCoreItem(new Item.Properties().rarity(Rarity.EPIC), 4));
    // 完整空间核心
    public static final DeferredItem<Item> SPATIAL_CORE = ITEMS.register(
            "spatial_core",
            () -> new Item(new Item.Properties().fireResistant().rarity(Rarity.EPIC))
    );
    // 吞噬核心。实现 Equipable 以支持右键装备到头部槽位，装备后由客户端渲染器绘制黑洞。
    public static final DeferredItem<InfinityCoreItem> INFINITY_CORE = ITEMS.register(
            "infinity_core",
            () -> new InfinityCoreItem(new Item.Properties().fireResistant().rarity(Rarity.EPIC))
    );
    // 湮灭奇点
    public static final DeferredItem<Item> OBLIVION_SINGULARITY = ITEMS.register(
            "oblivion_singularity",
            () -> new Item(new Item.Properties().fireResistant().rarity(Rarity.RARE))
    );
    // 莱卓罗水晶暂作为基础材料注册，工具和其余衍生物留待后续实现。
    public static final DeferredItem<Item> LATTRA_CRYSTAL = ITEMS.register(
            "lattra_crystal",
            () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON))
    );
    public static final DeferredItem<Item> LATTRA_CRYSTAL_BLOCK = ITEMS.register(
            "lattra_crystal_block",
            () -> new BlockItem(ModBlocks.LATTRA_CRYSTAL_BLOCK.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_DUST = ITEMS.register(
            "lattra_dust",
            () -> new Item(new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_BUDDING_HARDLY = ITEMS.register(
            "lattra_budding_hardly",
            () -> new BlockItem(ModBlocks.LATTRA_BUDDING_HARDLY.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_BUDDING_HALF = ITEMS.register(
            "lattra_budding_half",
            () -> new BlockItem(ModBlocks.LATTRA_BUDDING_HALF.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_BUDDING_MOSTLY = ITEMS.register(
            "lattra_budding_mostly",
            () -> new BlockItem(ModBlocks.LATTRA_BUDDING_MOSTLY.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_BUDDING_FULLY = ITEMS.register(
            "lattra_budding_fully",
            () -> new BlockItem(ModBlocks.LATTRA_BUDDING_FULLY.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_CRYSTAL_BUD_SMALL = ITEMS.register(
            "lattra_crystal_bud_small",
            () -> new BlockItem(ModBlocks.LATTRA_CRYSTAL_BUD_SMALL.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_CRYSTAL_BUD_MEDIUM = ITEMS.register(
            "lattra_crystal_bud_medium",
            () -> new BlockItem(ModBlocks.LATTRA_CRYSTAL_BUD_MEDIUM.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_CRYSTAL_BUD_LARGE = ITEMS.register(
            "lattra_crystal_bud_large",
            () -> new BlockItem(ModBlocks.LATTRA_CRYSTAL_BUD_LARGE.get(), new Item.Properties())
    );
    public static final DeferredItem<Item> LATTRA_CRYSTAL_CLUSTER = ITEMS.register(
            "lattra_crystal_cluster",
            () -> new BlockItem(ModBlocks.LATTRA_CRYSTAL_CLUSTER.get(), new Item.Properties())
    );
    public static final DeferredItem<EnergyStorageCoreItem> ENERGY_STORAGE_CORE_1;
    public static final DeferredItem<EnergyStorageCoreItem> ENERGY_STORAGE_CORE_2;
    public static final DeferredItem<EnergyStorageCoreItem> ENERGY_STORAGE_CORE_3;
    public static final DeferredItem<EnergyStorageCoreItem> ENERGY_STORAGE_CORE_4;
    public static final DeferredItem<Item> ENERGY_STORAGE_CORE;
    public static final DeferredItem<QuantumStorageCoreItem> QUANTUM_STORAGE_CORE_1;
    public static final DeferredItem<QuantumStorageCoreItem> QUANTUM_STORAGE_CORE_2;
    public static final DeferredItem<QuantumStorageCoreItem> QUANTUM_STORAGE_CORE_3;
    public static final DeferredItem<QuantumStorageCoreItem> QUANTUM_STORAGE_CORE_4;
    public static final DeferredItem<Item> QUANTUM_STORAGE_CORE;

    static {
        // 能源存储核心 - 需要AppFlux模组
        if (ModCheckUtils.isAppfluxLoading()) {
            // 中间阶段使用独立注册项，便于配方查询和自动合成区分。
            ENERGY_STORAGE_CORE_1 = ITEMS.register("energy_storage_core_1",
                    () -> new EnergyStorageCoreItem(new Item.Properties().rarity(Rarity.COMMON), 1));
            ENERGY_STORAGE_CORE_2 = ITEMS.register("energy_storage_core_2",
                    () -> new EnergyStorageCoreItem(new Item.Properties().rarity(Rarity.UNCOMMON), 2));
            ENERGY_STORAGE_CORE_3 = ITEMS.register("energy_storage_core_3",
                    () -> new EnergyStorageCoreItem(new Item.Properties().rarity(Rarity.RARE), 3));
            ENERGY_STORAGE_CORE_4 = ITEMS.register("energy_storage_core_4",
                    () -> new EnergyStorageCoreItem(new Item.Properties().rarity(Rarity.EPIC), 4));
            ENERGY_STORAGE_CORE = ITEMS.register(
                    "energy_storage_core",
                    () -> new Item(new Item.Properties().fireResistant().rarity(Rarity.EPIC))
            );
        } else {
            ENERGY_STORAGE_CORE_1 = null;
            ENERGY_STORAGE_CORE_2 = null;
            ENERGY_STORAGE_CORE_3 = null;
            ENERGY_STORAGE_CORE_4 = null;
            ENERGY_STORAGE_CORE = null;
        }

        // 量子存储核心 - 需要AdvancedAE模组
        if (ModCheckUtils.isAAELoading()) {
            // 中间阶段使用独立物品，配方不再依赖基础核心的组件数据。
            QUANTUM_STORAGE_CORE_1 = ITEMS.register("quantum_storage_core_1",
                    () -> new QuantumStorageCoreItem(new Item.Properties().rarity(Rarity.COMMON), 1));
            QUANTUM_STORAGE_CORE_2 = ITEMS.register("quantum_storage_core_2",
                    () -> new QuantumStorageCoreItem(new Item.Properties().rarity(Rarity.UNCOMMON), 2));
            QUANTUM_STORAGE_CORE_3 = ITEMS.register("quantum_storage_core_3",
                    () -> new QuantumStorageCoreItem(new Item.Properties().rarity(Rarity.RARE), 3));
            QUANTUM_STORAGE_CORE_4 = ITEMS.register("quantum_storage_core_4",
                    () -> new QuantumStorageCoreItem(new Item.Properties().rarity(Rarity.EPIC), 4));
            QUANTUM_STORAGE_CORE = ITEMS.register(
                    "quantum_storage_core",
                    () -> new Item(new Item.Properties().fireResistant().rarity(Rarity.EPIC))
            );
        } else {
            QUANTUM_STORAGE_CORE_1 = null;
            QUANTUM_STORAGE_CORE_2 = null;
            QUANTUM_STORAGE_CORE_3 = null;
            QUANTUM_STORAGE_CORE_4 = null;
            QUANTUM_STORAGE_CORE = null;
        }
    }

    private ModItems() {}
}
