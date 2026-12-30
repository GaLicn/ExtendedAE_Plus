package com.extendedae_plus.compat;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.orientation.BlockOrientation;
import appeng.api.util.AEColor;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.PatternEncodingTerminalPart;
import cn.dancingsnow.neoecoae.blocks.entity.crafting.ECOCraftingPatternBusBlockEntity;
import com.extendedae_plus.compat.NeoECOAECompat.UploadOutcome;
import com.extendedae_plus.mixin.ae2.accessor.PatternEncodingTermMenuAccessor;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.UUID;

@GameTestHolder("extendedae_plus")
@PrefixGameTestTemplate(false)
public final class NeoEcoDiskGameTests {
    @GameTest(template = "machine_batch_test", timeoutTicks = 600)
    public static void actualStorageAcceptsPatternAndRefundsDuplicate(GameTestHelper helper) {
        var scenario = new Scenario(helper, "disk".equals(System.getProperty("extendedaeplus.test.ecoProfile")));
        helper.startSequence().thenWaitUntil(scenario::awaitNetwork)
                .thenExecute(scenario::uploadAndCheck)
                .thenExecute(scenario::duplicateAndCheck)
                .thenSucceed();
    }

    private static final class Scenario {
        private final GameTestHelper helper;
        private final boolean withDisk;
        private final ECOCraftingPatternBusBlockEntity bus;
        private final ECOCraftingPatternBusBlockEntity otherBus;
        private final DriveBlockEntity drive;
        private final ServerPlayer player;
        private final PatternEncodingTermMenu menu;
        private final PatternEncodingTerminalPart terminal;
        private final Slot encoded;
        private final Slot blank;
        private final ItemStack pattern;

        private Scenario(GameTestHelper helper, boolean withDisk) {
            this.helper = helper;
            this.withDisk = withDisk;
            var controller = new BlockPos(5, 2, 5);
            var casing = block("neoecoae:crafting_casing");
            for (var pos : BlockPos.betweenClosed(controller.offset(-1, -1, 0), controller.offset(3, 1, 1))) {
                helper.setBlock(pos, casing);
            }
            helper.setBlock(controller.offset(-1, 0, 1), block("neoecoae:crafting_interface"));
            helper.setBlock(controller.offset(-1, 1, 1), block("neoecoae:input_hatch"));
            helper.setBlock(controller.offset(-1, -1, 1), block("neoecoae:output_hatch"));
            facing(helper, controller.offset(2, 0, 0), "neoecoae:crafting_worker", Direction.NORTH);
            facing(helper, controller.offset(2, 0, 1), "neoecoae:crafting_vent", Direction.SOUTH);
            for (int height : new int[] {-1, 1}) {
                facing(helper, controller.offset(2, height, 0), "neoecoae:crafting_parallel_core_l4", Direction.NORTH);
                facing(helper, controller.offset(2, height, 1), "neoecoae:crafting_pattern_bus", Direction.SOUTH);
            }
            var busPos = controller.offset(2, 1, 1);
            this.bus = (ECOCraftingPatternBusBlockEntity) helper.getBlockEntity(busPos);
            this.otherBus = (ECOCraftingPatternBusBlockEntity) helper.getBlockEntity(busPos.below(2));
            if (withDisk) {
                var disk = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("ae2_pattern_disk:pattern_disk_1k"))
                        .orElseThrow();
                this.bus.getPatternSlotInventory().setItemDirect(0, new ItemStack(disk));
            }
            var drivePos = busPos.south();
            helper.setBlock(drivePos, AEBlocks.DRIVE.block());
            BlockOrientation.get(Direction.EAST).setOn(helper.getLevel(), helper.absolutePos(drivePos));
            this.drive = (DriveBlockEntity) helper.getBlockEntity(drivePos);
            helper.setBlock(drivePos.south(), AEBlocks.CONTROLLER.block());
            helper.setBlock(drivePos.south().east(), AEBlocks.CREATIVE_ENERGY_CELL.block());
            var cablePos = drivePos.east();
            helper.setBlock(cablePos, AEBlocks.CABLE_BUS.block());
            var cable = (CableBusBlockEntity) helper.getBlockEntity(cablePos);
            if (cable.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, null) == null) {
                throw new IllegalStateException("无法放置测试电缆");
            }
            this.terminal = cable.addPart(AEParts.PATTERN_ENCODING_TERMINAL.asItem(), Direction.EAST, null);
            if (this.terminal == null) throw new IllegalStateException("无法放置测试编码终端");
            facing(helper, controller, "neoecoae:crafting_system_l4", Direction.NORTH);

            var level = helper.getLevel();
            var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "eco-disk-test"), false);
            this.player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
            new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, cookie) {
                @Override
                public void send(Packet<?> packet, PacketSendListener listener) {}
            };
            var recipe = level.getRecipeManager().byKey(ResourceLocation.parse("minecraft:coal_block")).orElseThrow();
            ItemStack[] inputs = new ItemStack[9];
            Arrays.setAll(inputs, ignored -> new ItemStack(Items.COAL));
            this.pattern = PatternDetailsHelper.encodeCraftingPattern(
                    new RecipeHolder<>(recipe.id(), (CraftingRecipe) recipe.value()), inputs,
                    new ItemStack(Items.COAL_BLOCK), true, false);
            this.menu = new PatternEncodingTermMenu(1, this.player.getInventory(), this.terminal);
            var accessor = (PatternEncodingTermMenuAccessor) (Object) this.menu;
            this.encoded = accessor.eap$getEncodedPatternSlot();
            this.blank = accessor.eap$getBlankPatternSlot();
            this.encoded.set(this.pattern.copy());
        }

        private void awaitNetwork() {
            this.helper.assertTrue(this.bus.isFormed(), "等待 ECO 合成系统形成");
            var grid = this.drive.getMainNode().getGrid();
            this.helper.assertTrue(grid != null && this.drive.getMainNode().isActive()
                    && this.bus.getMainNode().isActive() && this.bus.getMainNode().getGrid() == grid
                    && this.terminal.getActionableNode() != null && this.terminal.getActionableNode().getGrid() == grid,
                    "等待总线和驱动器连接网络：driveReady=" + this.drive.getMainNode().isReady()
                            + ", driveActive=" + this.drive.getMainNode().isActive()
                            + ", busReady=" + this.bus.getMainNode().isReady()
                            + ", busActive=" + this.bus.getMainNode().isActive()
                            + ", sameGrid=" + (grid != null && this.bus.getMainNode().getGrid() == grid));
            if (this.withDisk) {
                this.helper.assertTrue(this.bus.hasPatternDisks(), "ECO 总线未识别样板磁盘");
                this.helper.assertTrue(this.bus.canAcceptIntoAuxiliary(this.pattern), "样板磁盘未接受测试样板");
            }
        }

        private void uploadAndCheck() {
            var outcome = NeoECOAECompat.tryUploadFromEncodingMenu(this.player, this.menu);
            this.helper.assertTrue(outcome == UploadOutcome.INSERTED, "ECO 存储未接受样板");
            if (this.withDisk) {
                this.helper.assertTrue(this.bus.getAuxiliaryEncodedPatterns().stream()
                        .anyMatch(stored -> ItemStack.isSameItemSameComponents(stored, this.pattern)), "磁盘内未保存样板");
            } else {
                this.helper.assertTrue(containsPattern(this.bus) || containsPattern(this.otherBus), "旧版总线未保存实物样板");
            }
            this.helper.assertTrue(this.encoded.getItem().isEmpty() && this.blank.getItem().getCount() == (this.withDisk ? 1 : 0),
                    "磁盘吸收应返还一张空白样板，实物转移应仅清空编码槽");
        }

        private void duplicateAndCheck() {
            this.encoded.set(this.pattern.copy());
            var outcome = NeoECOAECompat.tryUploadFromEncodingMenu(this.player, this.menu);
            this.helper.assertTrue(outcome == UploadOutcome.ALREADY_PRESENT, "重复上传应命中 ECO 去重");
            this.helper.assertTrue(this.encoded.getItem().isEmpty() && this.blank.getItem().getCount() == (this.withDisk ? 2 : 1),
                    "重复样板应返还空白样板");
        }

        private boolean containsPattern(ECOCraftingPatternBusBlockEntity storage) {
            for (ItemStack stored : storage.getTerminalPatternInventory()) {
                if (ItemStack.matches(stored, this.pattern)) return true;
            }
            return false;
        }
    }

    private static void facing(GameTestHelper helper, BlockPos pos, String id, Direction direction) {
        helper.setBlock(pos, block(id).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, direction));
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow();
    }
}
