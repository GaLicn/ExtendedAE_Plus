package com.extendedae_plus.init;

import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.content.ae2.MirrorPatternProviderBlockEntity;
import com.extendedae_plus.content.ae2.TagInventoryMEInterfaceBlockEntity;
import com.extendedae_plus.content.matrix.CrafterCorePlusBlockEntity;
import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.content.matrix.PatternCorePlusBlockEntity;
import com.extendedae_plus.content.matrix.SpeedCorePlusBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixFrameBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixWallBlockEntity;
import com.extendedae_plus.content.wireless.WirelessTransceiverBlockEntity;
import com.extendedae_plus.content.wireless.LabeledWirelessTransceiverBlockEntity;
import com.extendedae_plus.content.controller.NetworkPatternControllerBlockEntity;
import com.extendedae_plus.content.matrix.UploadCoreBlockEntity;
import com.extendedae_plus.content.crystal.SuperCrystalAssemblerBlockEntity;
import com.extendedae_plus.content.cutter.SuperCircuitCutterBlockEntity;
import com.extendedae_plus.content.decor.DollBlockEntity;
import appeng.blockentity.crafting.CraftingBlockEntity;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    private ModBlockEntities() {}

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ExtendedAEPlus.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DollBlockEntity>> DOLL_BOUNCE_BE =
            BLOCK_ENTITY_TYPES.register("doll_bounce",
                    () -> BlockEntityType.Builder.of(DollBlockEntity::new,
                            ModBlocks.C_H716.get(), ModBlocks.FISH_DAN.get(), ModBlocks._LENG.get(), ModBlocks.XBAI.get())
                            .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WirelessTransceiverBlockEntity>> WIRELESS_TRANSCEIVER_BE =
            BLOCK_ENTITY_TYPES.register("wireless_transceiver",
                    () -> BlockEntityType.Builder.of(WirelessTransceiverBlockEntity::new,
                            ModBlocks.WIRELESS_TRANSCEIVER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LabeledWirelessTransceiverBlockEntity>> LABELED_WIRELESS_TRANSCEIVER_BE =
            BLOCK_ENTITY_TYPES.register("labeled_wireless_transceiver",
                    () -> BlockEntityType.Builder.of(LabeledWirelessTransceiverBlockEntity::new,
                            ModBlocks.LABELED_WIRELESS_TRANSCEIVER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NetworkPatternControllerBlockEntity>> NETWORK_PATTERN_CONTROLLER_BE =
            BLOCK_ENTITY_TYPES.register("network_pattern_controller",
                    () -> BlockEntityType.Builder.of(NetworkPatternControllerBlockEntity::new,
                            ModBlocks.NETWORK_PATTERN_CONTROLLER.get()).build(null));

    // 提供一个 CraftingBlockEntity 的类型，允许附着在本模组自定义加速器方块上，绕过 AE2 默认类型的“有效方块列表”校验
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CraftingBlockEntity>> EPLUS_CRAFTING_UNIT_BE =
            BLOCK_ENTITY_TYPES.register("eplus_crafting_unit",
                    () -> {
                        AtomicReference<BlockEntityType<CraftingBlockEntity>> ref = new AtomicReference<>();
                        BlockEntityType.BlockEntitySupplier<CraftingBlockEntity> supplier = (pos, state) -> new CraftingBlockEntity(ref.get(), pos, state);
                        BlockEntityType<CraftingBlockEntity> type = BlockEntityType.Builder.of(
                                supplier,
                                ModBlocks.ACCELERATOR_4x.get(),
                                ModBlocks.ACCELERATOR_16x.get(),
                                ModBlocks.ACCELERATOR_64x.get(),
                                ModBlocks.ACCELERATOR_256x.get(),
                                ModBlocks.ACCELERATOR_1024x.get()
                        ).build(null);
                        ref.set(type);
                        return type;
                    });

    // 装配矩阵上传核心方块实体
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<UploadCoreBlockEntity>> UPLOAD_CORE_BE =
            BLOCK_ENTITY_TYPES.register("upload_core",
                    () -> BlockEntityType.Builder.of(UploadCoreBlockEntity::new,
                            ModBlocks.ASSEMBLER_MATRIX_UPLOAD_CORE.get()).build(null));

    //超级装配矩阵速度核心
    public static final DeferredHolder<BlockEntityType<?>,BlockEntityType<SpeedCorePlusBlockEntity>> ASSEMBLER_MATRIX_SPEED_PLUS_BE=
            BLOCK_ENTITY_TYPES.register("assembler_matrix_speed_plus",
                    ()->BlockEntityType.Builder.of(SpeedCorePlusBlockEntity::new,
                            ModBlocks.ASSEMBLER_MATRIX_SPEED_PLUS.get()).build(null));

    //超级装配矩阵合成核心
    public static final DeferredHolder<BlockEntityType<?>,BlockEntityType<CrafterCorePlusBlockEntity>> ASSEMBLER_MATRIX_CRAFTER_PLUS_BE=
            BLOCK_ENTITY_TYPES.register("assembler_matrix_crafter_plus",
                    ()-> BlockEntityType.Builder.of(CrafterCorePlusBlockEntity::new,
                            ModBlocks.ASSEMBLER_MATRIX_CRAFTER_PLUS.get()).build(null));

    //超级装配矩阵样板核心
    public static final DeferredHolder<BlockEntityType<?>,BlockEntityType<PatternCorePlusBlockEntity>> ASSEMBLER_MATRIX_PATTERN_PLUS_BE=
            BLOCK_ENTITY_TYPES.register("assembler_matrix_pattern_plus",
                    ()-> BlockEntityType.Builder.of(PatternCorePlusBlockEntity::new,
                            ModBlocks.ASSEMBLER_MATRIX_PATTERN_PLUS.get()).build(null));

    // 超级装配矩阵混合核心
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HybridCoreBlockEntity>> ASSEMBLER_MATRIX_HYBRID_PLUS_BE =
            BLOCK_ENTITY_TYPES.register("assembler_matrix_hybrid_plus",
                    () -> BlockEntityType.Builder.of(HybridCoreBlockEntity::new,
                            ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SuperAssemblerMatrixFrameBlockEntity>> SUPER_ASSEMBLER_MATRIX_FRAME_BE =
            BLOCK_ENTITY_TYPES.register("super_assembler_matrix_frame",
                    () -> BlockEntityType.Builder.of(SuperAssemblerMatrixFrameBlockEntity::new,
                            ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SuperAssemblerMatrixWallBlockEntity>> SUPER_ASSEMBLER_MATRIX_WALL_BE =
            BLOCK_ENTITY_TYPES.register("super_assembler_matrix_wall",
                    () -> BlockEntityType.Builder.of(SuperAssemblerMatrixWallBlockEntity::new,
                            ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get()).build(null));

    //镜像样板供应器
    public static final DeferredHolder<BlockEntityType<?>,BlockEntityType<MirrorPatternProviderBlockEntity>> MIRROR_PATTERN_PROVIDER_BE=
            BLOCK_ENTITY_TYPES.register("mirror_pattern_provider",
                    ()-> BlockEntityType.Builder.of(MirrorPatternProviderBlockEntity::new,
                            ModBlocks.MIRROR_PATTERN_PROVIDER_BLOCK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TagInventoryMEInterfaceBlockEntity>> TAG_INVENTORY_ME_INTERFACE_BE =
            BLOCK_ENTITY_TYPES.register("tag_inventory_me_interface",
                    () -> BlockEntityType.Builder.of(TagInventoryMEInterfaceBlockEntity::new,
                            ModBlocks.TAG_INVENTORY_ME_INTERFACE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SuperCrystalAssemblerBlockEntity>> CRYSTAL_ASSEMBLER_PLUS_BE =
            BLOCK_ENTITY_TYPES.register("crystal_assembler_plus",
                    () -> BlockEntityType.Builder.of(SuperCrystalAssemblerBlockEntity::new,
                            ModBlocks.CRYSTAL_ASSEMBLER_PLUS.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SuperCircuitCutterBlockEntity>> CIRCUIT_CUTTER_PLUS_BE =
            BLOCK_ENTITY_TYPES.register("circuit_cutter_plus",
                    () -> BlockEntityType.Builder.of(SuperCircuitCutterBlockEntity::new,
                            ModBlocks.CIRCUIT_CUTTER_PLUS.get()).build(null));
}
