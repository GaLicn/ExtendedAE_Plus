package com.extendedae_plus.gametest;

import appeng.api.behaviors.GenericInternalInventory;
import appeng.capabilities.Capabilities;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.GameTestTicker;
import net.minecraft.gametest.framework.GlobalTestReporter;
import net.minecraft.gametest.framework.JUnitLikeTestReporter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.JigsawBlockEntity;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Type;

import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

@Mod(MachineBatchTestMod.MOD_ID)
public final class MachineBatchTestMod {
    static final String MOD_ID = "eap_machine_batch_test";
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);
    static final RegistryObject<Item> VARIABLE_DURABILITY_ITEM = ITEMS.register("variable_durability", () -> new Item(new Item.Properties().durability(100)) {
        @Override
        public int getMaxDamage(ItemStack stack) {
            var tag = stack.getTag();
            return tag != null && "AaAa".equals(tag.getString("probe")) ? 100 : 0;
        }
    });
    private static final Map<BlockEntity, InputCapabilities> INPUTS = new WeakHashMap<>();

    public MachineBatchTestMod() throws ParserConfigurationException {
        ITEMS.register(FMLJavaModLoadingContext.get().getModEventBus());
        if (FMLLoader.isProduction() && Boolean.getBoolean("forge.gameTestServer")) {
            registerProductionTests();
            MinecraftForge.EVENT_BUS.addListener(MachineBatchTestMod::tickProductionTests);

        }
        GlobalTestReporter.replaceWith(new JUnitLikeTestReporter(new File("machine-batch-results.xml")));
        MinecraftForge.EVENT_BUS.addGenericListener(BlockEntity.class, MachineBatchTestMod::registerInputs);
    }

    private static void registerProductionTests() {
        // Forge 仅在开发环境自动发现 GameTest，因此正式测试包显式注册自身用例。
        var modFile = ModList.get().getModFileById(MOD_ID).getFile();
        var holderType = Type.getType(GameTestHolder.class);
        var namespaces = Set.of(MOD_ID);
        for (var annotation : modFile.getScanResult().getAnnotations()) {
            if (!holderType.equals(annotation.annotationType())) continue;
            try {
                var testClass = Class.forName(annotation.clazz().getClassName(), false,
                        MachineBatchTestMod.class.getClassLoader());
                for (var method : testClass.getDeclaredMethods()) {
                    GameTestRegistry.register(method, namespaces);
                }
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("无法加载正式包的 GameTest 类 " + annotation.clazz(), e);
            }
        }
    }

    private static void tickProductionTests(TickEvent.ServerTickEvent event) {
        // 正式环境跳过 Forge 的 GameTest 轮询，由测试模组推进测试时钟。
        if (event.phase == TickEvent.Phase.END && event.getServer() instanceof GameTestServer) {
            GameTestTicker.SINGLETON.tick();
        }
    }

    private static void registerInputs(AttachCapabilitiesEvent<BlockEntity> event) {
        var target = event.getObject();
        if (target instanceof JigsawBlockEntity || target instanceof StructureBlockEntity) {
            var inputs = new InputCapabilities();
            INPUTS.put(target, inputs);
            event.addCapability(new ResourceLocation(MOD_ID, "inputs"), inputs);
            event.addListener(inputs::invalidate);
        }
    }

    static void attachInputs(BlockEntity target, @Nullable IItemHandler items, @Nullable IFluidHandler fluids,
            @Nullable GenericInternalInventory shared) {
        var inputs = INPUTS.get(target);
        if (inputs == null) {
            throw new IllegalStateException("测试目标缺少输入能力容器 " + target);
        }
        inputs.invalidate();
        inputs.items = items == null ? LazyOptional.empty() : LazyOptional.of(() -> items);
        inputs.fluids = fluids == null ? LazyOptional.empty() : LazyOptional.of(() -> fluids);
        inputs.shared = shared == null ? LazyOptional.empty() : LazyOptional.of(() -> shared);
    }

    private static final class InputCapabilities implements ICapabilityProvider {
        private LazyOptional<IItemHandler> items = LazyOptional.empty();
        private LazyOptional<IFluidHandler> fluids = LazyOptional.empty();
        private LazyOptional<GenericInternalInventory> shared = LazyOptional.empty();

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> capability, @Nullable Direction side) {
            if (capability == ForgeCapabilities.ITEM_HANDLER) {
                return items.cast();
            }
            if (capability == ForgeCapabilities.FLUID_HANDLER) {
                return fluids.cast();
            }
            if (capability == Capabilities.GENERIC_INTERNAL_INV) {
                return shared.cast();
            }
            return LazyOptional.empty();
        }

        private void invalidate() {
            items.invalidate();
            fluids.invalidate();
            shared.invalidate();
        }
    }
}
