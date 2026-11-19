package com.extendedae_plus;

import appeng.api.client.StorageCellModels;
import appeng.api.storage.StorageCells;
import appeng.block.AEBaseEntityBlock;
import appeng.menu.locator.MenuLocators;
import com.extendedae_plus.api.storage.InfinityBigIntegerCellHandler;
import com.extendedae_plus.client.BlackHoleHeadRenderer;
import com.extendedae_plus.client.BlackHoleShaderReloadListener;
import com.extendedae_plus.client.ClientRegistrar;
import com.extendedae_plus.client.DollBounceRenderer;
import com.extendedae_plus.client.InputEvents;
import com.extendedae_plus.client.ModKeybindings;
import com.extendedae_plus.client.UltimateSuperAssemblerMatrixPreviewRenderer;
import com.extendedae_plus.client.event.CtrlQPatternKeyHandler;
import com.extendedae_plus.client.event.EmiCtrlQHandler;
import com.extendedae_plus.client.model.MatrixFrameModel;
import com.extendedae_plus.config.ModConfig;
import com.extendedae_plus.content.ae2.MirrorPatternProviderBlockEntity;
import com.extendedae_plus.content.matrix.CrafterCorePlusBlockEntity;
import com.extendedae_plus.content.matrix.HybridCoreBlockEntity;
import com.extendedae_plus.content.matrix.PatternCorePlusBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixCalculator;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixFrameBlockEntity;
import com.extendedae_plus.content.matrix.supermatrix.SuperAssemblerMatrixWallBlockEntity;
import com.extendedae_plus.init.ModBlockEntities;
import com.extendedae_plus.init.ModBlocks;
import com.extendedae_plus.init.ModCreativeTabs;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.init.ModMenuTypes;
import com.extendedae_plus.init.ModNetwork;
import com.extendedae_plus.init.UpgradeCards;
import com.extendedae_plus.menu.locator.CuriosItemLocator;
import com.extendedae_plus.server.JeiSyncManager;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.command.InfinityDiskGiveCommand;
import com.extendedae_plus.util.storage.InfinityStorageManager;
import com.glodblock.github.extendedae.common.tileentities.TileCircuitCutter;
import com.glodblock.github.glodium.util.GlodUtil;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.jetbrains.annotations.Nullable;

/**
 * ExtendedAE Plus 主mod类
 */
@Mod("extendedae_plus")
public class ExtendedAEPlus {

    public static final String MODID = "extendedae_plus";
    private static volatile boolean serverStopping;
    @Nullable
    public static InfinityStorageManager STORAGE_INSTANCE;
    @Nullable
    private static MinecraftServer storageManagerServer;

    // 注意：避免在静态初始化阶段访问注册对象，相关客户端注册改在 FMLClientSetupEvent 中执行。

    public ExtendedAEPlus() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        // 客户端的内置模型注册将在客户端事件阶段执行（见 ClientModEvents），不要在构造器中提前执行

        // 注册mod初始化事件
        modEventBus.addListener(this::commonSetup);

        // 注册方块与方块实体
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlockEntities.BLOCK_ENTITY_TYPES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);

        // 在注册阶段将创造模式标签页放入注册表
        ModCreativeTabs.TABS.register(modEventBus);

        ModMenuTypes.MENUS.register(modEventBus);

        // 注册到Forge事件总线
        MinecraftForge.EVENT_BUS.register(this);
        // 注册命令注册监听
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(ExtendedAEPlus::onStorageLevelLoad);
        MinecraftForge.EVENT_BUS.addListener(ExtendedAEPlus::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(ExtendedAEPlus::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(ExtendedAEPlus::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(ExtendedAEPlus::onChunkLoad);
        // 注册 JEI 网络存量同步
        MinecraftForge.EVENT_BUS.register(JeiSyncManager.class);
        // 注册通用配置
        ModConfig.init();
        MinecraftForge.EVENT_BUS.addListener(ExtendedAEPlus::worldTick);
    }

    /**
     * 通用初始化设置
     */
    private void commonSetup(final FMLCommonSetupEvent event) {
        StorageCells.addCellHandler(InfinityBigIntegerCellHandler.INSTANCE);
        StorageCellModels.registerModel(
                ModItems.INFINITY_BIGINTEGER_CELL.get(),
                id("block/drive/cells/infinity_biginteger_cell"));

        // 注册本模组网络通道与数据包
        event.enqueueWork(() -> {
            // 注册升级卡
            new UpgradeCards(event);
            ModNetwork.register();
            // 注册自定义 Curios 宿主定位器，便于将菜单宿主信息在服务端与客户端间同步
            MenuLocators.register(CuriosItemLocator.class, CuriosItemLocator::writeToPacket, CuriosItemLocator::readFromPacket);
            
            // 绑定方块实体类型，避免 blockEntityClass 为 null 的问题
            ModBlocks.ASSEMBLER_MATRIX_UPLOAD_CORE.get().setBlockEntity(
                com.extendedae_plus.content.matrix.UploadCoreBlockEntity.class,
                ModBlockEntities.UPLOAD_CORE_BE.get(),
                null,
                null
            );

            // 复用原机实体，保留流体槽、自动导出、配方和网络处理行为。
            ModBlocks.CIRCUIT_CUTTER_PLUS.get().setBlockEntity(
                    TileCircuitCutter.class,
                    GlodUtil.getTileType(TileCircuitCutter.class),
                    null,
                    null
            );

            ModBlocks.ASSEMBLER_MATRIX_SPEED_PLUS.get().setBlockEntity(
                com.extendedae_plus.content.matrix.SpeedCorePlusBlockEntity.class,
                ModBlockEntities.ASSEMBLER_MATRIX_SPEED_PLUS_BE.get(),
                null,
                null
            );

            ModBlocks.ASSEMBLER_MATRIX_CRAFTER_PLUS.get().setBlockEntity(
                    CrafterCorePlusBlockEntity.class,
                    ModBlockEntities.ASSEMBLER_MATRIX_CRAFTER_PLUS_BE.get(),
                    null,
                    null
            );

            ModBlocks.ASSEMBLER_MATRIX_PATTERN_PLUS.get().setBlockEntity(
                    PatternCorePlusBlockEntity.class,
                    ModBlockEntities.ASSEMBLER_MATRIX_PATTERN_PLUS_BE.get(),
                    null,
                    null
            );

            ModBlocks.ASSEMBLER_MATRIX_HYBRID_PLUS.get().setBlockEntity(
                    HybridCoreBlockEntity.class,
                    ModBlockEntities.ASSEMBLER_MATRIX_HYBRID_PLUS_BE.get(),
                    null,
                    null
            );

            ModBlocks.SUPER_ASSEMBLER_MATRIX_FRAME.get().setBlockEntity(
                    SuperAssemblerMatrixFrameBlockEntity.class,
                    ModBlockEntities.SUPER_ASSEMBLER_MATRIX_FRAME_BE.get(),
                    null,
                    null
            );

            ModBlocks.SUPER_ASSEMBLER_MATRIX_WALL.get().setBlockEntity(
                    SuperAssemblerMatrixWallBlockEntity.class,
                    ModBlockEntities.SUPER_ASSEMBLER_MATRIX_WALL_BE.get(),
                    null,
                    null
            );

            ((AEBaseEntityBlock) ModBlocks.MIRROR_PATTERN_PROVIDER.get()).setBlockEntity(
                    MirrorPatternProviderBlockEntity.class,
                    ModBlockEntities.MIRROR_PATTERN_PROVIDER_BE.get(),
                    null,
                    (level, pos, state, blockEntity) -> MirrorPatternProviderBlockEntity.serverTick(
                            level,
                            pos,
                            state,
                            (MirrorPatternProviderBlockEntity) blockEntity)
            );

        });
    }

    /**
     * 便捷方法：生成 ResourceLocation
     */
    public static ResourceLocation id(String path) {
        return new ResourceLocation(MODID, path);
    }

    public static boolean isServerStopping() {
        return serverStopping;
    }

    private static void onStorageLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == ServerLevel.OVERWORLD) {
            bindStorage(level.getServer());
        }
    }

    private static void bindStorage(MinecraftServer server) {
        if (storageManagerServer != server) {
            storageManagerServer = server;
            STORAGE_INSTANCE = InfinityStorageManager.getInstance(server);
        }
    }

    private static void onServerStarted(ServerStartedEvent event) {
        serverStopping = false;
        bindStorage(event.getServer());
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        serverStopping = true;
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        serverStopping = false;
        if (storageManagerServer == event.getServer()) {
            if (STORAGE_INSTANCE != null) {
                STORAGE_INSTANCE.close();
            }
            storageManagerServer = null;
            STORAGE_INSTANCE = null;
        }
        SuperAssemblerMatrixCalculator.clearScheduledRecalculations();
    }

    private static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        for (var pos : event.getChunk().getBlockEntitiesPos()) {
            // 区块事件不依赖 AE2 的 onReady，直接从方块状态恢复终极结构锚点。
            if (event.getChunk().getBlockState(pos).is(ModBlocks.ASSEMBLER_MATRIX_UPLOAD_CORE.get())) {
                SuperAssemblerMatrixCalculator.scheduleUltimateLoadRecalculate(serverLevel, pos);
            }
        }
    }

    /**
     * 客户端专用事件订阅类。
     * 完成客户端相关的延迟注册操作（如菜单界面绑定、渲染器注册、模型加载等），确保这些操作只在客户端执行，避免服务端崩溃。
     */
    @Mod.EventBusSubscriber(
            modid = ExtendedAEPlus.MODID,
            bus = Mod.EventBusSubscriber.Bus.MOD,
            value = Dist.CLIENT
    )
    public static class ClientModEvents {
        @SubscribeEvent
        public static void onRegisterEntityRenderers(final EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(ModBlockEntities.DOLL_BOUNCE_BE.get(), DollBounceRenderer::new);
        }

        @SubscribeEvent
        public static void onClientSetup(final FMLClientSetupEvent event) {
            // 显式绑定预览渲染事件，确保 Forge 客户端加载搭建器预览。
            MinecraftForge.EVENT_BUS.addListener(UltimateSuperAssemblerMatrixPreviewRenderer::onRenderLevelStage);

            // 直接在此处执行客户端一次性注册（UI/屏幕/渲染器绑定）
            // 注册客户端配置界面
//            ClientRegistrar.registerConfigScreen();

            // 将 InitScreens 的注册委托给 ClientRegistrar，便于集中管理客户端注册逻辑
            ClientRegistrar.registerInitScreens();

            // 菜单 -> 屏幕 绑定
            ClientRegistrar.registerMenuScreens();

            // Curios 为可选前置：头部黑洞渲染器实现了 Curios 的接口，未安装时链接该类会抛出
            // NoClassDefFoundError，故仅在其已加载时登记。
            if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_CURIOS)) {
                BlackHoleHeadRenderer.registerRenderers();
            }

            event.enqueueWork(() -> {
                // 世界方块强制下单不依赖任何查看器模组，须无条件注册。
                MinecraftForge.EVENT_BUS.register(com.extendedae_plus.client.event.ForceCraftKeyHandler.class);

                // EMI 在场时接管查看器交互；JEI 专用监听仅在实际 JEI 集成启用时注册。
                if (ModCheckUtils.isJeiIntegrationEnabled()) {
                    MinecraftForge.EVENT_BUS.register(InputEvents.class);
                    MinecraftForge.EVENT_BUS.register(CtrlQPatternKeyHandler.class);
                }
                if (ModCheckUtils.isLoaded(ModCheckUtils.MODID_EMI)) {
                    MinecraftForge.EVENT_BUS.register(InputEvents.class);
                    MinecraftForge.EVENT_BUS.register(EmiCtrlQHandler.class);
                }
            });
        }

        @SubscribeEvent
        public static void onRegisterGeometryLoaders(final ModelEvent.RegisterGeometryLoaders evt) {
            // 框架的每个面都需要根据四周邻接关系动态选择连接材质。
            evt.register("matrix_frame", new MatrixFrameModel.Loader());
            try {
                ClientRegistrar.initBuiltInModels();
                // 注册 AE2 部件模型（例如 entity_ticker_part_item），仿照 CrazyAddons 的做法
                ModItems.registerPartModels();
            } catch (Exception ignored) {}
        }

        @SubscribeEvent
        public static void onRegisterKeyMappings(final RegisterKeyMappingsEvent event) {
            ModKeybindings.register(event);
        }

        @SubscribeEvent
        public static void onRegisterShaders(final RegisterShadersEvent event) {
            BlackHoleShaderReloadListener.onRegisterShaders(event);
        }
    }

    public static void worldTick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.side.isServer()
                && event.level instanceof ServerLevel serverLevel) {
            SuperAssemblerMatrixCalculator.processScheduledRecalculations(serverLevel);
        }
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        InfinityDiskGiveCommand.register(event.getDispatcher());
    }
}
