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
import com.extendedae_plus.util.crafting.CraftableKeyResolver;
import com.extendedae_plus.util.wireless.WirelessTerminalLocator;
import com.extendedae_plus.util.wireless.WirelessTerminalLocator.LocatedTerminal;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

import static com.extendedae_plus.util.Logger.EAP$LOGGER;

public class PullFromJeiOrCraftC2SPacket {
    private static final AEItemKey EMPTY_BUCKET = AEItemKey.of(Items.BUCKET);
    private final GenericStack stack;

    public PullFromJeiOrCraftC2SPacket(GenericStack stack) {
        this.stack = stack;
    }

    public static void encode(PullFromJeiOrCraftC2SPacket msg, FriendlyByteBuf buf) {
        GenericStack.writeBuffer(msg.stack, buf);
    }

    public static PullFromJeiOrCraftC2SPacket decode(FriendlyByteBuf buf) {
        var gs = GenericStack.readBuffer(buf);
        return new PullFromJeiOrCraftC2SPacket(gs);
    }

    public static void handle(PullFromJeiOrCraftC2SPacket msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null || msg.stack == null) return;

            AEKey what = msg.stack.what();

            // 定位玩家持有/Curios 的无线终端
            LocatedTerminal located = WirelessTerminalLocator.find(player);
            ItemStack terminal = located.stack;
            if (terminal.isEmpty()) return;

            // WTLib 和原生终端均由各自的 API 完成连接检查。
            IGrid grid = WirelessTerminalLocator.getConnectedGrid(player, located);
            if (grid == null) return;

            if (what instanceof AEFluidKey fluidKey) {
                pullFluidOrCraft(player, located, grid, fluidKey);
                return;
            }

            if (what instanceof AEItemKey itemKey) {
                var inv = player.getInventory();
                int free = inv.getFreeSlot();
                if (free == -1) return; // 背包已满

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
        context.setPacketHandled(true);
    }

    public static void pullFluidOrCraft(ServerPlayer player, LocatedTerminal located, IGrid grid, AEFluidKey fluidKey) {
        int amount = AEFluidKey.AMOUNT_BUCKET;
        var fluid = fluidKey.toStack(amount);
        ItemStack filledBucket = FluidUtil.getFilledBucket(fluid);
        MEStorage storage = grid.getStorageService().getInventory();
        var source = new PlayerSource(player);

        if (filledBucket.getCount() != 1 || filledBucket.is(Items.BUCKET)
                || (fluidKey.hasTag() && FluidUtil.getFluidContained(filledBucket).filter(fluidKey::matches).isEmpty())
                || storage.extract(fluidKey, amount, Actionable.SIMULATE, source) != amount) {
            openCraftMenu(player, located, grid, fluidKey);
            return;
        }

        var inventory = player.getInventory();
        int freeSlot = inventory.getFreeSlot();
        if (freeSlot == -1) return;

        if (storage.extract(EMPTY_BUCKET, 1, Actionable.SIMULATE, source) == 0) {
            openCraftMenu(player, located, grid, EMPTY_BUCKET);
            return;
        }

        IEnergyService energy = grid.getEnergyService();
        if (StorageHelper.poweredExtraction(energy, storage, EMPTY_BUCKET, 1, source) != 1) return;

        long extracted = 0;
        if (StorageHelper.poweredExtraction(energy, storage, fluidKey, amount, source, Actionable.SIMULATE) == amount) {
            extracted = StorageHelper.poweredExtraction(energy, storage, fluidKey, amount, source);
        }
        if (extracted != amount) {
            if (extracted > 0) {
                long restored = storage.insert(fluidKey, extracted, Actionable.MODULATE, source);
                if (restored != extracted) {
                    EAP$LOGGER.warn("Could not restore {} mB of {} after a partial JEI fluid extraction",
                            extracted - restored, fluidKey);
                }
            }
            if (storage.insert(EMPTY_BUCKET, 1, Actionable.MODULATE, source) == 0) {
                inventory.setItem(freeSlot, EMPTY_BUCKET.toStack(1));
                player.containerMenu.broadcastChanges();
            }
            return;
        }

        inventory.setItem(freeSlot, filledBucket);
        WirelessTerminalLocator.useTerminalPower(player, located, 0.5);
        located.commit();
        player.containerMenu.broadcastChanges();
    }

    private static void openCraftMenu(ServerPlayer player, LocatedTerminal located, IGrid grid, AEKey what) {
        AEKey craftable = CraftableKeyResolver.resolve(grid.getCraftingService(), what);
        if (craftable == null) return;

        var locator = located.createMenuLocator(player);
        if (locator != null) {
            CraftAmountMenu.open(player, locator, craftable, 1);
        }
    }

}
