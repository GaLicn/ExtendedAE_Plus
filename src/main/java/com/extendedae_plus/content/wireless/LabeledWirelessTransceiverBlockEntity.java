package com.extendedae_plus.content.wireless;

import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridNode;
import appeng.api.util.AECableType;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.ae.wireless.IWirelessEndpoint;
import com.extendedae_plus.ae.wireless.LabelLink;
import com.extendedae_plus.ae.wireless.LabelNetworkRegistry;
import com.extendedae_plus.config.ModConfigs;
import com.extendedae_plus.init.ModBlockEntities;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.menu.LabeledWirelessTransceiverMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

public class LabeledWirelessTransceiverBlockEntity extends AENetworkedBlockEntity implements IWirelessEndpoint, MenuProvider {

    private long frequency = 0L;
    @Nullable
    private String labelForDisplay;
    private boolean beingRemoved = false;

    @Nullable
    private UUID placerId;
    @Nullable
    private String placerName;

    private final LabelLink labelLink = new LabelLink(this);

    public LabeledWirelessTransceiverBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.LABELED_WIRELESS_TRANSCEIVER_BE.get(), pos, state);
        // 基类默认使用 proxy，这里沿用旧存档的节点键。
        getMainNode().setFlags(GridFlags.DENSE_CAPACITY)
                .setIdlePowerUsage(ModConfigs.WIRELESS_IDLE_POWER.get())
                .setTagName("labeled_wireless_node")
                .setVisualRepresentation(ModItems.LABELED_WIRELESS_TRANSCEIVER.get().getDefaultInstance());
    }

    @Override
    public @Nullable IGridNode getGridNode(Direction dir) {
        return getGridNode();
    }

    @Override
    public ServerLevel getServerLevel() {
        Level lvl = super.getLevel();
        return lvl instanceof ServerLevel sl ? sl : null;
    }

    @Override
    public BlockPos getBlockPos() {
        return this.worldPosition;
    }

    @Override
    public @Nullable IGridNode getGridNode() {
        return getMainNode().getNode();
    }

    @Override
    public boolean isEndpointRemoved() {
        return this.beingRemoved || this.isRemoved();
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.extendedae_plus.labeled_wireless_transceiver");
    }

    @Override
    public @Nullable AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new LabeledWirelessTransceiverMenu(id, inv, this.worldPosition);
    }

    @Override
    public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buf) {
        buf.writeBlockPos(this.worldPosition);
    }

    public void setPlacerId(@Nullable UUID placerId, @Nullable String placerName) {
        this.placerId = placerId;
        this.placerName = placerName;
        setChanged();
    }

    @Nullable
    public UUID getPlacerId() {
        return placerId;
    }

    @Nullable
    public String getPlacerName() {
        return placerName;
    }

    public void setPlacerIdFrom(ItemStack stack, @Nullable LivingEntity placer) {
        if (placer instanceof Player player) {
            this.setPlacerId(player.getUUID(), player.getName().getString());
        } else if (stack.has(DataComponents.CUSTOM_NAME)) {
            this.setPlacerId(null, stack.getHoverName().getString());
        }
    }

    public long getFrequency() {
        return frequency;
    }

    @Nullable
    public String getLabelForDisplay() {
        return labelForDisplay;
    }

    public void applyLabel(@Nullable String rawLabel) {
        ServerLevel sl = getServerLevel();
        if (sl == null) return;

        LabelNetworkRegistry.get(sl).unregister(this);

        var network = LabelNetworkRegistry.get(sl).register(sl, rawLabel, placerId, this);
        if (network == null) {
            clearLabel();
            return;
        }

        this.labelForDisplay = rawLabel;
        this.frequency = network.channel();
        this.labelLink.setTarget(network);
        updateState();
        setChanged();
    }

    public void clearLabel() {
        ServerLevel sl = getServerLevel();
        if (sl != null) {
            LabelNetworkRegistry.get(sl).unregister(this);
        }
        this.labelForDisplay = null;
        this.frequency = 0L;
        this.labelLink.clearTarget();
        updateState();
        setChanged();
    }

    public void refreshLabel(boolean ensureRegister) {
        ServerLevel sl = getServerLevel();
        if (sl == null) return;
        if (labelForDisplay == null || labelForDisplay.isEmpty()) {
            this.frequency = 0L;
            this.labelLink.clearTarget();
            updateState();
            return;
        }
        var registry = LabelNetworkRegistry.get(sl);
        // 加载时必须重新登记端点；SavedData 可能只保留了网络定义而没有当前端点。
        var network = ensureRegister
                ? registry.register(sl, labelForDisplay, placerId, this)
                : registry.getNetwork(sl, labelForDisplay, placerId);
        if (network == null) {
            this.frequency = 0L;
            this.labelLink.clearTarget();
        } else {
            network.ensureVirtualNode(sl);
            this.frequency = network.channel();
            this.labelLink.setTarget(network);
        }
        updateState();
        setChanged();
    }

    public void refreshLabel() {
        refreshLabel(false);
    }

    @Override
    public void onChunkUnloaded() {
        // NeoForge 卸载区块后还会调用 setRemoved，临时卸载保留持久化标签登记。
        disconnectWireless(false);
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        disconnectWireless(true);
        super.setRemoved();
    }

    private void disconnectWireless(boolean unregister) {
        if (this.beingRemoved) {
            return;
        }

        this.beingRemoved = true;
        this.labelLink.onUnloadOrRemove();

        ServerLevel sl = getServerLevel();
        if (unregister && sl != null) {
            LabelNetworkRegistry.get(sl).unregister(this);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, LabeledWirelessTransceiverBlockEntity be) {
        if (!(level instanceof ServerLevel) || be.isEndpointRemoved() || !be.getMainNode().isReady()) return;
        if (ExtendedAEPlus.isServerStopping()) return;
        be.labelLink.updateStatus();
        be.updateState();
    }

    private void updateState() {
        if (this.level == null || this.level.isClientSide()) return;
        if (ExtendedAEPlus.isServerStopping()) return;
        if (this.beingRemoved || this.isRemoved()) return;
        BlockState currentState = this.getBlockState();
        if (!(currentState.getBlock() instanceof LabeledWirelessTransceiverBlock)) {
            return;
        }

        IGridNode node = this.getGridNode();
        boolean online = false;
        if (node != null && node.isActive()) {
            try {
                var grid = node.getGrid();
                online = grid != null && grid.getEnergyService().isNetworkPowered();
            } catch (Throwable ignored) {
                online = false;
            }
        }

        if (currentState.getValue(LabeledWirelessTransceiverBlock.STATE) != online) {
            this.level.setBlock(this.worldPosition, currentState.setValue(LabeledWirelessTransceiverBlock.STATE, online), 3);
        }
    }

    @Override
    public AECableType getCableConnectionType(Direction dir) {
        if (this.level == null) return AECableType.GLASS;
        var adjacentPos = this.worldPosition.relative(dir);
        if (!Objects.requireNonNull(this.getLevel()).hasChunkAt(adjacentPos)) return AECableType.GLASS;
        var adjacentHost = GridHelper.getNodeHost(this.getLevel(), adjacentPos);
        if (adjacentHost != null) {
            var t = adjacentHost.getCableConnectionType(dir.getOpposite());
            if (t != null) return t;
        }
        return AECableType.GLASS;
    }

    @Override
    public void onReady() {
        super.onReady();
        this.beingRemoved = false;
        this.refreshLabel(true);
    }

    @Override
    public void saveAdditional(ValueOutput data) {
        super.saveAdditional(data);
        data.putLong("frequency", frequency);
        if (labelForDisplay != null) {
            data.putString("label", labelForDisplay);
        }
        if (placerId != null) {
            data.store("placerId", UUIDUtil.CODEC, placerId);
        }
        if (placerName != null) {
            data.putString("placerName", placerName);
        }
    }

    @Override
    public void loadTag(ValueInput data) {
        super.loadTag(data);
        this.frequency = data.getLongOr("frequency", 0L);
        this.labelForDisplay = data.getString("label").orElse(null);
        this.placerId = data.read("placerId", UUIDUtil.CODEC).orElse(null);
        this.placerName = data.getString("placerName").orElse(null);
    }
}
