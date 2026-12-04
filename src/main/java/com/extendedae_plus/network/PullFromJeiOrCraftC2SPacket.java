package com.extendedae_plus.network;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageHelper;
import appeng.me.helpers.PlayerSource;
import appeng.menu.me.crafting.CraftAmountMenu;
import appeng.util.fluid.FluidSoundHelper;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.util.crafting.CraftableKeyResolver;
import com.extendedae_plus.util.wireless.WirelessTerminalLocator;
import com.extendedae_plus.util.wireless.WirelessTerminalLocator.LocatedTerminal;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public class PullFromJeiOrCraftC2SPacket implements CustomPacketPayload {
    private static final AEItemKey EMPTY_BUCKET = AEItemKey.of(Items.BUCKET);

    public static final Type<PullFromJeiOrCraftC2SPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ExtendedAEPlus.MODID, "pull_from_jei_or_craft"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PullFromJeiOrCraftC2SPacket> STREAM_CODEC = StreamCodec.of(
            (buf, pkt) -> GenericStack.writeBuffer(pkt.stack, buf),
            buf -> new PullFromJeiOrCraftC2SPacket(GenericStack.readBuffer(buf))
    );

    private final GenericStack stack;

    public PullFromJeiOrCraftC2SPacket(GenericStack stack) {
        this.stack = stack;
    }

    public static void handle(final PullFromJeiOrCraftC2SPacket msg, final IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (msg.stack == null) return;

            AEKey what = msg.stack.what();

            LocatedTerminal located = WirelessTerminalLocator.find(player);
            ItemStack terminal = located.stack;
            if (terminal.isEmpty()) return;

            // WTLib 终端由其菜单主机校验无线接入点与量子桥状态。
            IGrid grid = WirelessTerminalLocator.getConnectedGrid(player, located);
            if (grid == null) return;

            if (what instanceof AEFluidKey fluidKey) {
                pullFluidOrCraft(player, located, grid, fluidKey);
                return;
            }

            if (what instanceof AEItemKey itemKey) {
                var inv = player.getInventory();
                int free = inv.getFreeSlot();
                if (free == -1) return;

                int targetMax = itemKey.toStack(1).getMaxStackSize();
                IEnergyService energy = grid.getEnergyService();
                MEStorage storage = grid.getStorageService().getInventory();

                long extracted = StorageHelper.poweredExtraction(energy, storage, itemKey, targetMax, new PlayerSource(player));
                if (extracted > 0) {
                    inv.setItem(free, itemKey.toStack((int) extracted));
                    WirelessTerminalLocator.useTerminalPower(player, located, Math.max(0.5, extracted * 0.05));
                    located.commit();
                    player.containerMenu.broadcastChanges();
                    return;
                }
            }

            openCraftMenu(player, located, grid, what);
        });
    }

    private static void pullFluidOrCraft(ServerPlayer player, LocatedTerminal located, IGrid grid, AEFluidKey fluidKey) {
        int amount = AEFluidKey.AMOUNT_BUCKET;
        var fluid = fluidKey.toStack(amount);
        ItemStack filledBucket = FluidUtil.getFilledBucket(fluid);
        MEStorage storage = grid.getStorageService().getInventory();
        var source = new PlayerSource(player);

        if (filledBucket.getCount() != 1 || filledBucket.is(Items.BUCKET)
                || (!fluid.getComponents().isEmpty()
                        && FluidUtil.getFluidContained(filledBucket).filter(fluidKey::matches).isEmpty())
                || storage.extract(fluidKey, amount, Actionable.SIMULATE, source) != amount) {
            openCraftMenu(player, located, grid, fluidKey);
            return;
        }

        var inventory = player.getInventory();
        if (inventory.getFreeSlot() == -1 && inventory.getSlotWithRemainingSpace(filledBucket) == -1) return;

        if (storage.extract(EMPTY_BUCKET, 1, Actionable.SIMULATE, source) == 0) {
            // 下单使用与提取相同的空桶键。
            if (grid.getCraftingService().isCraftable(EMPTY_BUCKET)) {
                openCraftAmount(player, located, EMPTY_BUCKET);
            }
            return;
        }

        IEnergyService energy = grid.getEnergyService();
        if (StorageHelper.poweredExtraction(energy, storage, fluidKey, amount, source, Actionable.SIMULATE) != amount) {
            return;
        }
        if (StorageHelper.poweredExtraction(energy, storage, EMPTY_BUCKET, 1, source) != 1) return;

        // 空桶消耗能量后再次确认能装满，提取失败时退回空桶和已取出的流体。
        long extracted = 0;
        if (StorageHelper.poweredExtraction(energy, storage, fluidKey, amount, source, Actionable.SIMULATE) == amount) {
            extracted = StorageHelper.poweredExtraction(energy, storage, fluidKey, amount, source);
        }
        if (extracted != amount) {
            if (extracted > 0) {
                long restored = storage.insert(fluidKey, extracted, Actionable.MODULATE, source);
                if (restored != extracted) {
                    ExtendedAEPlus.LOGGER.warn("Could not restore {} mB of {} after a partial JEI fluid extraction",
                            extracted - restored, fluidKey);
                }
            }
            if (storage.insert(EMPTY_BUCKET, 1, Actionable.MODULATE, source) == 0) {
                inventory.placeItemBackInInventory(EMPTY_BUCKET.toStack(1));
                player.containerMenu.broadcastChanges();
            }
            return;
        }

        inventory.placeItemBackInInventory(filledBucket);
        FluidSoundHelper.playFillSound(player, fluidKey);
        WirelessTerminalLocator.useTerminalPower(player, located, 0.5);
        located.commit();
        player.containerMenu.broadcastChanges();
    }

    private static void openCraftMenu(ServerPlayer player, LocatedTerminal located, IGrid grid, AEKey what) {
        AEKey craftable = CraftableKeyResolver.resolve(grid.getCraftingService(), what);
        if (craftable != null) {
            openCraftAmount(player, located, craftable);
        }
    }

    private static void openCraftAmount(ServerPlayer player, LocatedTerminal located, AEKey craftable) {
        var locator = located.createMenuLocator(player);
        if (locator != null) {
            CraftAmountMenu.open(player, locator, craftable, 1);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
