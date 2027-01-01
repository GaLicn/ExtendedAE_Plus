package com.extendedae_plus.menu;

import com.extendedae_plus.content.wireless.LabeledWirelessTransceiverBlockEntity;
import com.extendedae_plus.init.ModMenuTypes;
import com.extendedae_plus.util.wireless.WirelessTeamUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** 标签无线收发器的配置菜单。 */
public class LabeledWirelessTransceiverMenu extends AbstractContainerMenu {
    private final BlockPos bePos;
    @Nullable
    private final LabeledWirelessTransceiverBlockEntity endpoint;

    public LabeledWirelessTransceiverMenu(int id, LabeledWirelessTransceiverBlockEntity endpoint) {
        this(id, endpoint.getBlockPos(), endpoint);
    }

    private LabeledWirelessTransceiverMenu(int id, BlockPos bePos, @Nullable LabeledWirelessTransceiverBlockEntity endpoint) {
        super(ModMenuTypes.LABELED_WIRELESS_TRANSCEIVER.get(), id);
        this.bePos = bePos;
        this.endpoint = endpoint;
    }

    public LabeledWirelessTransceiverMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        this(id, buf.readBlockPos(), null);
    }

    public BlockPos getBlockEntityPos() {
        return bePos;
    }

    @Override
    public boolean stillValid(Player player) {
        if (endpoint == null) return player.level().isClientSide;
        if (!(player.level() instanceof ServerLevel level) || endpoint.getServerLevel() != level) return false;
        return !endpoint.isEndpointRemoved() && level.hasChunkAt(bePos)
                && player.distanceToSqr(bePos.getX() + 0.5, bePos.getY() + 0.5, bePos.getZ() + 0.5) <= 64
                && level.getBlockEntity(bePos) == endpoint
                && WirelessTeamUtil.canConfigure(level, bePos, player, endpoint.getPlacerId());
    }

    public @Nullable LabeledWirelessTransceiverBlockEntity getTarget(Player player, BlockPos pos) {
        return bePos.equals(pos) && stillValid(player) ? endpoint : null;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
