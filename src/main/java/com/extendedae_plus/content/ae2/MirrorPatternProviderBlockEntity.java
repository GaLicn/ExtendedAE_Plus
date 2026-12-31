package com.extendedae_plus.content.ae2;

import appeng.api.config.Setting;
import appeng.api.crafting.IPatternDetails;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.util.IConfigManager;
import appeng.block.crafting.PatternProviderBlock;
import appeng.block.crafting.PushDirection;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.parts.AEBasePart;
import appeng.util.SettingsFrom;
import appeng.util.CustomNameUtil;
import appeng.util.inv.AppEngInternalInventory;
import com.extendedae_plus.api.advancedBlocking.IAdvancedBlocking;
import com.extendedae_plus.api.bridge.MirrorPatternProviderMasterBridge;
import com.extendedae_plus.api.bridge.PatternProviderPageUnlockBridge;
import com.extendedae_plus.api.bridge.PatternProviderLogicSyncBridge;
import com.extendedae_plus.compat.AdvancedAECompat;
import com.extendedae_plus.compat.AppliedFluxCompat;
import com.extendedae_plus.compat.UpgradeSlotCompat;
import com.extendedae_plus.init.ModBlockEntities;
import com.extendedae_plus.mixin.ae2.accessor.GenericStackInvAccessor;
import com.extendedae_plus.mixin.ae2.accessor.PatternProviderLogicAccessor;
import com.extendedae_plus.util.ModCheckUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

public class MirrorPatternProviderBlockEntity extends PatternProviderBlockEntity {
    private static final String TAG_MASTER = "mirrorMaster";
    private static final String TAG_MASTER_DIMENSION = "dimension";
    private static final String TAG_MASTER_POS = "pos";
    private static final String TAG_MASTER_SIDE = "side";
    private static final int FAST_SYNC_INTERVAL = 2;
    private static final int STABLE_SYNC_INTERVAL = 20;
    private static final int UNLOADED_MASTER_RETRY_INTERVAL = 40;
    private static final int AE2_PATTERN_SLOTS = 9;
    private static final int EXTENDED_PATTERN_PROVIDER_BASE_SLOTS = 36;
    private static final InternalInventory DISABLED_PATTERN_INVENTORY = new AppEngInternalInventory(0);
    private static final long UNKNOWN_PATTERN_SYNC_VERSION = Long.MIN_VALUE;

    @Nullable
    private ResourceKey<Level> masterDimension;

    @Nullable
    private BlockPos masterPos;

    @Nullable
    private Direction masterSide;

    @Nullable
    private ResolvedMaster cachedMaster;
    private long nextSyncTick = Long.MIN_VALUE;
    private long lastSyncedPatternVersion = UNKNOWN_PATTERN_SYNC_VERSION;
    @Nullable
    private InternalInventory lastSyncedPatternInventory;
    private int lastSyncedUnlockedSlots = -1;
    private boolean needsUnboundPatternCleanup;
    @Nullable
    private Consumer<MirrorPatternProviderMasterBridge> energyDistributor;

    public record MasterLocation(ResourceKey<Level> dimension, BlockPos pos, @Nullable Direction side) {
        public MasterLocation {
            pos = pos.immutable();
        }

        public GlobalPos asGlobalPos() {
            return GlobalPos.of(this.dimension, this.pos);
        }
    }

    private record ResolvedMaster(MasterLocation location, MirrorPatternProviderMasterBridge host) {
    }

    public MirrorPatternProviderBlockEntity(BlockPos pos, BlockState blockState) {
        super(ModBlockEntities.MIRROR_PATTERN_PROVIDER_BE.get(), pos, blockState);
    }

    @Override
    public boolean isVisibleInTerminal() {
        return false;
    }

    @Override
    public InternalInventory getTerminalPatternInventory() {
        return DISABLED_PATTERN_INVENTORY;
    }

    @Override
    protected PatternProviderLogic createLogic() {
        return new MirrorLogic(this.getMainNode(), this, getMirrorPatternSlotCapacity());
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
            MirrorPatternProviderBlockEntity blockEntity) {
        if (level instanceof ServerLevel serverLevel) {
            blockEntity.serverTick(serverLevel);
        }
    }

    private void serverTick(ServerLevel level) {
        boolean syncDue = level.getGameTime() >= this.nextSyncTick;
        if (!syncDue && !hasMasterBinding()) return;
        var resolvedMaster = this.resolveBoundMaster();
        if (syncDue) {
            this.nextSyncTick = level.getGameTime() + this.syncBoundMaster(resolvedMaster);
        }

        var master = resolvedMaster == null ? null : resolvedMaster.host();
        if (master != null) {
            ((MirrorLogic) this.getLogic()).setFilteredImport(master.eap$isMirrorFilteredImport());
        }
        if (master != null && ModCheckUtils.isAppfluxLoading() && getMainNode().isActive()
                && AppliedFluxCompat.hasInductionCard(master)) {
            if (this.energyDistributor == null) {
                this.energyDistributor = AppliedFluxCompat.createMirrorEnergyDistributor(this);
            }
            this.energyDistributor.accept(master);
        } else {
            this.clearEnergyDistributor();
        }
    }

    @Override
    public void onReady() {
        super.onReady();
        if (this.getLevel() instanceof ServerLevel serverLevel) {
            this.scheduleImmediateSync();
            this.nextSyncTick = serverLevel.getGameTime() + this.syncBoundMaster(this.resolveBoundMaster());
        }
    }

    @Override
    public void setRemoved() {
        this.clearEnergyDistributor();
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        this.clearEnergyDistributor();
        super.onChunkUnloaded();
    }

    private void clearEnergyDistributor() {
        if (this.energyDistributor != null) {
            this.energyDistributor.accept(null);
            this.energyDistributor = null;
        }
    }

    @Override
    public void saveAdditional(CompoundTag data) {
        super.saveAdditional(data);

        if (this.masterDimension != null && this.masterPos != null) {
            var masterTag = new CompoundTag();
            masterTag.putString(TAG_MASTER_DIMENSION, this.masterDimension.location().toString());
            masterTag.putLong(TAG_MASTER_POS, this.masterPos.asLong());
            if (this.masterSide != null) {
                masterTag.putString(TAG_MASTER_SIDE, this.masterSide.getSerializedName());
            }
            data.put(TAG_MASTER, masterTag);
        } else {
            data.remove(TAG_MASTER);
        }
    }

    @Override
    public void loadTag(CompoundTag data) {
        super.loadTag(data);

        this.masterDimension = null;
        this.masterPos = null;
        this.masterSide = null;
        this.scheduleImmediateSync();
        this.invalidatePatternSyncState();
        this.needsUnboundPatternCleanup = true;
        if (data.contains(TAG_MASTER, Tag.TAG_COMPOUND)) {
            var masterTag = data.getCompound(TAG_MASTER);
            if (masterTag.contains(TAG_MASTER_DIMENSION, Tag.TAG_STRING)
                    && masterTag.contains(TAG_MASTER_POS, Tag.TAG_LONG)) {
                this.masterDimension = ResourceKey.create(Registries.DIMENSION,
                        new ResourceLocation(masterTag.getString(TAG_MASTER_DIMENSION)));
                this.masterPos = BlockPos.of(masterTag.getLong(TAG_MASTER_POS));
                if (masterTag.contains(TAG_MASTER_SIDE, Tag.TAG_STRING)) {
                    this.masterSide = Direction.byName(masterTag.getString(TAG_MASTER_SIDE));
                }
                this.needsUnboundPatternCleanup = false;
            }
        }
    }

    @Override
    public void addAdditionalDrops(Level level, BlockPos pos, List<ItemStack> drops) {
        var patternInventory = this.getPatternInventory();
        var snapshot = this.copyInventoryContents(patternInventory);

        var logic = (MirrorLogic) this.getLogic();
        logic.beginPatternBatch();
        try {
            this.clearInventory(patternInventory);
        } finally {
            logic.endPatternBatch();
        }
        super.addAdditionalDrops(level, pos, drops);

        logic.beginPatternBatch();
        try {
            this.restoreInventoryContents(patternInventory, snapshot);
        } finally {
            logic.endPatternBatch();
        }
    }

    @Override
    public void clearContent() {
        this.getLogic().clearContent();
    }

    public boolean bindToMaster(GlobalPos master) {
        return this.bindToMaster(new MasterLocation(master.dimension(), master.pos(), null));
    }

    public boolean bindToMaster(MasterLocation master) {
        if (!(this.getLevel() instanceof ServerLevel serverLevel)) {
            return false;
        }

        if (master.pos().equals(this.getBlockPos()) && master.dimension().equals(serverLevel.dimension())) {
            return false;
        }

        var resolvedMaster = this.resolveMaster(serverLevel, master);
        if (resolvedMaster != null) {
            this.syncFromMaster(resolvedMaster);
            return true;
        }

        var masterLevel = serverLevel.getServer().getLevel(master.dimension());
        if (masterLevel != null && masterLevel.hasChunkAt(master.pos())) {
            return false;
        }

        var changed = this.setBoundMaster(master);
        if (changed) {
            this.flushStateChanges();
        }
        this.scheduleImmediateSync();
        return true;
    }

    @Nullable
    public PatternProviderLogicHost getMaster() {
        var master = this.getMirrorMaster();
        return master instanceof Ae2MasterAdapter adapter ? adapter.host : null;
    }

    /** 返回当前实际主机；高级样板供应器会通过兼容桥接暴露在这里。 */
    @Nullable
    public MirrorPatternProviderMasterBridge getMirrorMaster() {
        var master = this.resolveBoundMaster();
        return master != null ? master.host() : null;
    }

    public Component createBoundMessage() {
        if (this.masterPos != null) {
            return this.appendMasterSide(Component.translatable(
                    "extendedae_plus.message.mirror_pattern_provider.bound",
                    this.masterPos.getX(),
                    this.masterPos.getY(),
                    this.masterPos.getZ()));
        }

        return Component.translatable("extendedae_plus.message.mirror_pattern_provider.missing_master");
    }

    public Component getStatusMessage() {
        if (this.masterPos != null) {
            return this.appendMasterSide(Component.translatable(
                    "extendedae_plus.message.mirror_pattern_provider.following",
                    this.masterPos.getX(),
                    this.masterPos.getY(),
                    this.masterPos.getZ()));
        }

        return Component.translatable("extendedae_plus.message.mirror_pattern_provider.missing_master");
    }

    public boolean hasMasterBinding() {
        return this.masterDimension != null && this.masterPos != null;
    }

    public boolean unbindFromMaster() {
        if (!(this.getLevel() instanceof ServerLevel)) {
            return false;
        }

        if (!this.hasMasterBinding()) {
            return false;
        }

        var changed = this.clearMasterBinding(true);
        if (changed) {
            this.flushStateChanges();
        }
        this.scheduleImmediateSync();
        return true;
    }

    public Component createUnboundMessage() {
        return Component.translatable("extendedae_plus.message.mirror_pattern_provider.unbound");
    }

    private int syncBoundMaster(@Nullable ResolvedMaster master) {
        if (this.masterDimension == null || this.masterPos == null) {
            if (this.needsUnboundPatternCleanup) {
                this.needsUnboundPatternCleanup = false;
                if (this.clearMirroredPatterns()) {
                    this.flushStateChanges();
                }
            }
            return UNLOADED_MASTER_RETRY_INTERVAL;
        }

        if (master != null) {
            return this.syncFromMaster(master) ? FAST_SYNC_INTERVAL : STABLE_SYNC_INTERVAL;
        }

        if (this.shouldClearBrokenBinding()) {
            if (this.clearMasterBinding(true)) {
                this.flushStateChanges();
                return FAST_SYNC_INTERVAL;
            }
            return STABLE_SYNC_INTERVAL;
        }

        return UNLOADED_MASTER_RETRY_INTERVAL;
    }

    // Called only after a failed lookup. An unloaded chunk is not a broken binding.
    private boolean shouldClearBrokenBinding() {
        return this.getLoadedMasterLevel() != null;
    }

    private boolean clearMasterBinding(boolean clearMirroredPatterns) {
        var hadBinding = this.masterDimension != null || this.masterPos != null;
        this.clearEnergyDistributor();

        this.masterDimension = null;
        this.masterPos = null;
        this.masterSide = null;
        this.invalidatePatternSyncState();
        this.needsUnboundPatternCleanup = false;
        ((MirrorLogic) this.getLogic()).setFilteredImport(false);

        var changed = hadBinding;
        if (clearMirroredPatterns) {
            changed |= this.clearMirroredPatterns();
            changed |= this.resetMirroredSettingsToInitialState();
        }

        return changed;
    }

    private boolean setBoundMaster(MasterLocation master) {
        var changed = !Objects.equals(this.masterDimension, master.dimension())
                || !Objects.equals(this.masterPos, master.pos())
                || !Objects.equals(this.masterSide, master.side());

        this.masterDimension = master.dimension();
        this.masterPos = master.pos();
        this.masterSide = master.side();
        this.needsUnboundPatternCleanup = false;
        if (changed) {
            ((MirrorLogic) this.getLogic()).setFilteredImport(false);
            this.invalidatePatternSyncState();
        }
        return changed;
    }

    private boolean syncFromMaster(ResolvedMaster master) {
        var bindingChanged = this.setBoundMaster(master.location());
        this.cachedMaster = master;
        var changed = bindingChanged;
        changed |= this.syncMirroredSettings(master.host());
        changed |= this.syncMirroredPatterns(master.host(), bindingChanged);

        if (changed) {
            this.flushStateChanges();
        }

        return changed;
    }

    private boolean syncMirroredSettings(MirrorPatternProviderMasterBridge master) {
        ((MirrorLogic) this.getLogic()).setFilteredImport(master.eap$isMirrorFilteredImport());
        if (!this.hasDifferentMirroredSettings(master)) {
            return false;
        }

        var changed = false;
        var masterName = master.eap$getMirrorCustomName();
        if (!Objects.equals(this.getCustomName(), masterName)) {
            // 仅导入名称，避免内存卡格式携带整套样板库存。
            var nameTag = new CompoundTag();
            CustomNameUtil.setCustomName(nameTag, masterName);
            super.importSettings(SettingsFrom.MEMORY_CARD, nameTag, null);
            changed = true;
        }

        changed |= syncSharedConfigSettings(master.eap$getMirrorConfigManager(), this.getLogic().getConfigManager());

        if (this.getLogic() instanceof IAdvancedBlocking mirrorAdvanced) {
            boolean masterAdvancedBlocking = master.eap$getMirrorAdvancedBlocking();
            if (mirrorAdvanced.eap$getAdvancedBlocking() != masterAdvancedBlocking) {
                mirrorAdvanced.eap$setAdvancedBlocking(masterAdvancedBlocking);
                changed = true;
            }
        }

        if (this.getLogic().getPriority() != master.eap$getMirrorPriority()) {
            this.getLogic().setPriority(master.eap$getMirrorPriority());
            changed = true;
        }

        if (master.eap$supportsMirrorPushDirection()) {
            var masterPushDirection = master.eap$getMirrorPushDirection();
            if (this.getBlockState().getValue(PatternProviderBlock.PUSH_DIRECTION) != masterPushDirection) {
                var level = this.getLevel();
                if (level != null) {
                    level.setBlockAndUpdate(this.getBlockPos(), this.getBlockState().setValue(
                            PatternProviderBlock.PUSH_DIRECTION, masterPushDirection));
                    changed = true;
                }
            }
        }

        return changed;
    }

    private boolean resetMirroredSettingsToInitialState() {
        var defaultState = this.getBlockState().getBlock().defaultBlockState();
        var defaultMirror = new MirrorPatternProviderBlockEntity(this.getBlockPos(), defaultState);
        return this.syncMirroredSettings(new Ae2MasterAdapter(defaultMirror));
    }

    private boolean hasDifferentMirroredSettings(MirrorPatternProviderMasterBridge master) {
        var mirrorLogic = this.getLogic();
        return !Objects.equals(this.getCustomName(), master.eap$getMirrorCustomName())
                || mirrorLogic.getPriority() != master.eap$getMirrorPriority()
                || !haveSameSharedConfigSettings(mirrorLogic.getConfigManager(), master.eap$getMirrorConfigManager())
                || master.eap$supportsMirrorPushDirection()
                && this.getBlockState().getValue(PatternProviderBlock.PUSH_DIRECTION) != master.eap$getMirrorPushDirection()
                || mirrorLogic instanceof IAdvancedBlocking mirrorAdvanced
                && mirrorAdvanced.eap$getAdvancedBlocking() != master.eap$getMirrorAdvancedBlocking();
    }

    private boolean syncMirroredPatterns(MirrorPatternProviderMasterBridge master, boolean forceSync) {
        var masterPatternVersion = master.eap$getMirrorPatternSyncVersion();
        var masterInventory = master.eap$getMirrorPatternInventory();
        var masterUnlockedSlots = master.eap$getMirrorUnlockedPatternSlots();
        if (!forceSync && masterPatternVersion != UNKNOWN_PATTERN_SYNC_VERSION
                && masterPatternVersion == this.lastSyncedPatternVersion
                && masterInventory == this.lastSyncedPatternInventory
                && masterUnlockedSlots == this.lastSyncedUnlockedSlots) {
            return false;
        }

        var mirrorInventory = this.getPatternInventory();
        var mirrorSize = mirrorInventory.size();
        var masterSize = masterInventory.size();
        var changed = false;

        var logic = (MirrorLogic) this.getLogic();
        logic.beginPatternBatch();
        try {
            for (int slot = 0; slot < mirrorSize; slot++) {
                var desiredStack = slot < masterUnlockedSlots && slot < masterSize
                        ? masterInventory.getStackInSlot(slot)
                        : ItemStack.EMPTY;
                var currentStack = mirrorInventory.getStackInSlot(slot);
                if (!sameStack(desiredStack, currentStack)) {
                    mirrorInventory.setItemDirect(slot, desiredStack.isEmpty() ? ItemStack.EMPTY : desiredStack.copy());
                    changed = true;
                }
            }
        } finally {
            logic.endPatternBatch();
        }

        if (masterPatternVersion != UNKNOWN_PATTERN_SYNC_VERSION) {
            this.lastSyncedPatternVersion = masterPatternVersion;
            this.lastSyncedPatternInventory = masterInventory;
            this.lastSyncedUnlockedSlots = masterUnlockedSlots;
        } else if (changed) {
            this.invalidatePatternSyncState();
        }

        return changed;
    }

    private boolean clearMirroredPatterns() {
        var patternInventory = this.getPatternInventory();
        var changed = false;

        var logic = (MirrorLogic) this.getLogic();
        logic.beginPatternBatch();
        try {
            for (int slot = 0; slot < patternInventory.size(); slot++) {
                if (!patternInventory.getStackInSlot(slot).isEmpty()) {
                    patternInventory.setItemDirect(slot, ItemStack.EMPTY);
                    changed = true;
                }
            }
        } finally {
            logic.endPatternBatch();
        }

        return changed;
    }

    private AppEngInternalInventory getPatternInventory() {
        return ((MirrorLogic) this.getLogic()).getActualPatternInventory();
    }

    private ItemStack[] copyInventoryContents(AppEngInternalInventory inventory) {
        var contents = new ItemStack[inventory.size()];
        for (int slot = 0; slot < inventory.size(); slot++) {
            contents[slot] = inventory.getStackInSlot(slot).copy();
        }
        return contents;
    }

    private void restoreInventoryContents(AppEngInternalInventory inventory, ItemStack[] contents) {
        this.clearInventory(inventory);
        for (int slot = 0; slot < inventory.size(); slot++) {
            inventory.setItemDirect(slot, contents[slot].copy());
        }
    }

    private void clearInventory(AppEngInternalInventory inventory) {
        for (int slot = 0; slot < inventory.size(); slot++) {
            inventory.setItemDirect(slot, ItemStack.EMPTY);
        }
    }

    private void flushStateChanges() {
        this.saveChanges();
        this.markForUpdate();
    }

    private void scheduleImmediateSync() {
        this.nextSyncTick = Long.MIN_VALUE;
    }

    private void invalidatePatternSyncState() {
        this.cachedMaster = null;
        this.lastSyncedPatternVersion = UNKNOWN_PATTERN_SYNC_VERSION;
        this.lastSyncedPatternInventory = null;
        this.lastSyncedUnlockedSlots = -1;
    }

    @Nullable
    private ServerLevel getLoadedMasterLevel() {
        if (!hasMasterBinding() || !(getLevel() instanceof ServerLevel level)) return null;
        var masterLevel = masterDimension == level.dimension() ? level : level.getServer().getLevel(masterDimension);
        return masterLevel != null && masterLevel.hasChunkAt(masterPos) ? masterLevel : null;
    }

    @Nullable
    private ResolvedMaster resolveBoundMaster() {
        var level = getLoadedMasterLevel();
        var block = level == null ? null : level.getBlockEntity(masterPos);
        // Reuse the adapter, never the card state. A part can change without replacing its cable bus.
        if (cachedMaster != null) {
            if (block != null && !block.isRemoved()) {
                Object current = masterSide == null ? block
                        : block instanceof CableBusBlockEntity bus ? bus.getCableBus().getPart(masterSide) : null;
                var host = cachedMaster.host();
                if (current == (host instanceof Ae2MasterAdapter adapter ? adapter.host : host)) {
                    return cachedMaster;
                }
            }
            invalidatePatternSyncState();
        }
        cachedMaster = resolveMaster(block, masterSide);
        return cachedMaster;
    }

    @Nullable
    private ResolvedMaster resolveMaster(ServerLevel serverLevel, MasterLocation target) {
        var masterLevel = target.dimension() == serverLevel.dimension()
                ? serverLevel
                : serverLevel.getServer().getLevel(target.dimension());
        if (masterLevel == null || !masterLevel.hasChunkAt(target.pos())) {
            return null;
        }

        return resolveMaster(masterLevel.getBlockEntity(target.pos()), target.side());
    }

    @Nullable
    private static ResolvedMaster resolveMaster(@Nullable BlockEntity blockEntity, @Nullable Direction partSide) {
        if (blockEntity == null || blockEntity.isRemoved()) {
            return null;
        }

        MirrorPatternProviderMasterBridge host = null;
        if (partSide == null && blockEntity instanceof PatternProviderLogicHost ae2Host) {
            host = new Ae2MasterAdapter(ae2Host);
        } else if (partSide == null && blockEntity instanceof MirrorPatternProviderMasterBridge bridge) {
            host = bridge;
        }
        if (host != null && isValidMasterHost(host)) {
            var level = blockEntity.getLevel();
            if (level == null) {
                return null;
            }
            return new ResolvedMaster(
                    new MasterLocation(level.dimension(), blockEntity.getBlockPos(), null),
                    host);
        }

        if (partSide != null && blockEntity instanceof CableBusBlockEntity cableBus) {
            return resolvePartMaster(cableBus, partSide);
        }

        return null;
    }

    @Nullable
    private static ResolvedMaster resolvePartMaster(CableBusBlockEntity cableBus, Direction side) {
        var part = cableBus.getCableBus().getPart(side);
        MirrorPatternProviderMasterBridge host = null;
        if (part instanceof AEBasePart basePart && basePart instanceof PatternProviderLogicHost ae2Host) {
            host = new Ae2MasterAdapter(ae2Host);
        } else if (part instanceof MirrorPatternProviderMasterBridge bridge) {
            host = bridge;
        }
        if (host != null && isValidMasterHost(host)) {
            var level = cableBus.getLevel();
            if (level == null) {
                return null;
            }
            return new ResolvedMaster(
                    new MasterLocation(level.dimension(), cableBus.getBlockPos(), side),
                    host);
        }

        return null;
    }

    /**
     * AdvancedAE 含有普通供应器不支持的配置项；仅比较双方共有项，避免无意义的周期性重载。
     */
    private static boolean haveSameSharedConfigSettings(IConfigManager mirror, IConfigManager master) {
        for (var setting : master.getSettings()) {
            if (mirror.hasSetting(setting)
                    && !Objects.equals(getConfigValue(mirror, setting), getConfigValue(master, setting))) {
                return false;
            }
        }

        return true;
    }

    private static boolean syncSharedConfigSettings(IConfigManager source, IConfigManager target) {
        var changed = false;
        for (var setting : source.getSettings()) {
            if (target.hasSetting(setting) && !Objects.equals(getConfigValue(source, setting), getConfigValue(target, setting))) {
                copyConfigValue(source, target, setting);
                changed = true;
            }
        }
        return changed;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static Enum<?> getConfigValue(IConfigManager manager, Setting setting) {
        return manager.getSetting(setting);
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void copyConfigValue(IConfigManager source, IConfigManager target, Setting setting) {
        target.putSetting(setting, source.getSetting(setting));
    }

    private Component appendMasterSide(MutableComponent component) {
        if (this.masterSide != null) {
            component.append(Component.literal(" [" + this.masterSide.getSerializedName() + "]"));
        }
        return component;
    }

    private static int getMirrorPatternSlotCapacity() {
        return Math.max(AE2_PATTERN_SLOTS, UpgradeSlotCompat.getExtendedPatternProviderPatternCapacity());
    }

    private static int getUnlockedPatternSlots(PatternProviderLogic logic) {
        if (logic instanceof PatternProviderPageUnlockBridge bridge && bridge.eap$isExtendedPatternProviderHost()) {
            return Math.max(0, bridge.eap$getUnlockedPatternSlots());
        }

        var inventory = logic.getPatternInv();
        return inventory == null ? 0 : inventory.size();
    }

    private static boolean sameStack(ItemStack left, ItemStack right) {
        if (left.isEmpty() && right.isEmpty()) {
            return true;
        }

        return ItemStack.isSameItemSameTags(left, right) && left.getCount() == right.getCount();
    }

    private static boolean isValidMasterHost(Object host) {
        if (host instanceof Ae2MasterAdapter adapter) {
            return isValidMasterHost(adapter.host);
        }

        if (!(host instanceof MirrorPatternProviderMasterBridge) && !(host instanceof PatternProviderLogicHost)) {
            return false;
        }

        if (host instanceof MirrorPatternProviderBlockEntity) {
            return false;
        }

        if (host instanceof BlockEntity blockEntity) {
            return !blockEntity.isRemoved();
        }

        return host instanceof AEBasePart part && part.getBlockEntity() != null && !part.getBlockEntity().isRemoved();
    }

    /** 普通 AE2 供应器适配到统一镜像主机接口。 */
    private static final class Ae2MasterAdapter implements MirrorPatternProviderMasterBridge {
        private final PatternProviderLogicHost host;

        private Ae2MasterAdapter(PatternProviderLogicHost host) {
            this.host = host;
        }

        @Override
        public InternalInventory eap$getMirrorPatternInventory() {
            return host.getLogic().getPatternInv();
        }

        @Override
        public IConfigManager eap$getMirrorConfigManager() {
            return host.getConfigManager();
        }

        @Override
        public boolean eap$getMirrorAdvancedBlocking() {
            return host.getLogic() instanceof IAdvancedBlocking advanced
                    && advanced.eap$getAdvancedBlocking();
        }

        @Override
        public int eap$getMirrorPriority() {
            return host.getPriority();
        }

        @Override
        public boolean eap$hasMirrorUpgrade(ItemLike upgrade) {
            return host.getLogic() instanceof IUpgradeableObject upgradable
                    && upgradable.getUpgrades().isInstalled(upgrade);
        }

        @Override
        public java.util.EnumSet<Direction> eap$getMirrorTargets() {
            return host.getTargets();
        }

        @Override
        public @Nullable Component eap$getMirrorCustomName() {
            if (host instanceof PatternProviderBlockEntity blockEntity) {
                return blockEntity.getCustomName();
            }
            if (host instanceof AEBasePart part) {
                return part.getCustomName();
            }
            return null;
        }

        @Override
        public boolean eap$supportsMirrorPushDirection() {
            return host instanceof PatternProviderBlockEntity;
        }

        @Override
        public @Nullable PushDirection eap$getMirrorPushDirection() {
            Direction target = null;
            var targets = host.getTargets();
            if (targets.size() == 1) {
                target = targets.iterator().next();
            }
            return PushDirection.fromDirection(target);
        }

        @Override
        public long eap$getMirrorPatternSyncVersion() {
            return host.getLogic() instanceof PatternProviderLogicSyncBridge bridge
                    ? bridge.eap$getPatternSyncVersion() : UNKNOWN_PATTERN_SYNC_VERSION;
        }

        @Override
        public int eap$getMirrorUnlockedPatternSlots() {
            var logic = host.getLogic();
            if (logic instanceof PatternProviderPageUnlockBridge bridge && bridge.eap$isExtendedPatternProviderHost()) {
                return Math.max(0, bridge.eap$getUnlockedPatternSlots());
            }
            var inventory = logic.getPatternInv();
            return inventory == null ? 0 : inventory.size();
        }
    }

    public static final class MirrorLogic extends PatternProviderLogic {
        private static final String TAG_INPUT_FACE = "eap_mirror_input_face";
        private static final String TAG_TRACKED_OUTPUTS = "eap_mirror_tracked_outputs";
        private static final String TAG_FILTERED_IMPORT = "eap_mirror_filtered_import";

        private final MirrorPatternProviderBlockEntity mirrorHost;
        private final Map<AEKey, Direction> inputFaces = new HashMap<>();
        private final Set<AEKey> knownOutputs = new HashSet<>();
        private final Set<AEKey> currentOutputs = new HashSet<>();
        private final MirrorTargetCache[] targets = new MirrorTargetCache[6];
        private boolean filteredImport;
        private boolean batchingPatterns;
        private boolean patternsDirty;

        private MirrorLogic(IManagedGridNode mainNode, MirrorPatternProviderBlockEntity mirrorHost,
                int patternInventorySize) {
            super(mainNode, mirrorHost, patternInventorySize);
            this.mirrorHost = mirrorHost;
            var returnInventory = this.getReturnInv();
            var previous = returnInventory.getFilter();
            ((GenericStackInvAccessor) returnInventory).eap$setFilter(what ->
                    (previous == null || previous.matches(what)) && this.allowReturn(what));
        }

        private void setFilteredImport(boolean enabled) {
            if (this.filteredImport != enabled) {
                this.filteredImport = enabled;
                this.saveChanges();
            }
        }

        // Applied Flux adds this method; only the mirror's server tick may distribute FE.
        public boolean isActive() {
            return false;
        }

        private void beginPatternBatch() {
            this.batchingPatterns = true;
        }

        private void endPatternBatch() {
            this.batchingPatterns = false;
            if (this.patternsDirty) {
                this.patternsDirty = false;
                this.updatePatterns();
            }
        }

        private boolean allowReturn(AEKey what) {
            if (!this.mirrorHost.hasMasterBinding()) {
                return true;
            }
            var master = this.mirrorHost.getMirrorMaster();
            if (master == null) {
                return !this.filteredImport;
            }
            this.setFilteredImport(master.eap$isMirrorFilteredImport());
            if (!this.filteredImport) {
                return true;
            }
            if (this.currentOutputs.contains(what)) {
                return true;
            }
            var grid = this.mirrorHost.getMainNode().getGrid();
            return this.knownOutputs.contains(what) && grid != null
                    && grid.getCraftingService().isRequesting(what);
        }

        @Override
        public void updatePatterns() {
            if (this.batchingPatterns) {
                this.patternsDirty = true;
                return;
            }
            super.updatePatterns();
            this.currentOutputs.clear();
            var changed = false;
            // Keep output history for in-flight crafts; allowReturn checks the mirror grid's requests.
            for (var pattern : this.getAvailablePatterns()) {
                for (var output : pattern.getOutputs()) {
                    this.currentOutputs.add(output.what());
                    changed |= this.knownOutputs.add(output.what());
                }
            }
            if (changed) {
                this.saveChanges();
            }
        }

        public void beginMirrorPush(IPatternDetails pattern) {
            if (!super.isBusy()) {
                this.inputFaces.clear();
                // Cached patterns retain their faces even while the master's chunk is unloaded.
                if (ModCheckUtils.isAAELoading()) {
                    AdvancedAECompat.getInputFaces(pattern).forEach((key, face) -> {
                        if (face != null) {
                            this.inputFaces.put(key, face);
                        }
                    });
                }
            }
        }

        @Nullable
        public PatternProviderTarget findRoutedTarget(Direction side) {
            if (this.inputFaces.isEmpty() || !(this.mirrorHost.getLevel() instanceof ServerLevel level)) {
                return null;
            }
            int index = side.get3DDataValue();
            if (this.targets[index] == null) {
                this.targets[index] = new MirrorTargetCache(level, this.mirrorHost.getBlockPos().relative(side),
                        ((PatternProviderLogicAccessor) (Object) this).eap$actionSource(), inputFaces, side.getOpposite());
            }
            return this.targets[index];
        }

        public void clearCompletedInputFaces() {
            if (!super.isBusy()) {
                this.inputFaces.clear();
            }
        }

        @Override
        public void clearContent() {
            super.clearContent();
            this.inputFaces.clear();
            this.knownOutputs.clear();
            this.currentOutputs.clear();
            this.setFilteredImport(false);
        }

        @Override
        public void writeToNBT(CompoundTag tag) {
            super.writeToNBT(tag);
            // Store each face with AE2's pending stack so a partial send survives reloads.
            var pending = tag.getList(NBT_SEND_LIST, Tag.TAG_COMPOUND);
            for (int i = 0; i < pending.size(); i++) {
                var entry = pending.getCompound(i);
                var stack = GenericStack.readTag(entry);
                var face = stack == null ? null : this.inputFaces.get(stack.what());
                if (face != null) {
                    entry.putByte(TAG_INPUT_FACE, (byte) face.get3DDataValue());
                }
            }
            var tracked = new ListTag();
            // shortcut: keep history through grid rebuilds; add pruning if pattern churn grows NBT.
            for (var output : this.knownOutputs) {
                tracked.add(GenericStack.writeTag(new GenericStack(output, 1)));
            }
            if (!tracked.isEmpty()) {
                tag.put(TAG_TRACKED_OUTPUTS, tracked);
            } else {
                tag.remove(TAG_TRACKED_OUTPUTS);
            }
            tag.putBoolean(TAG_FILTERED_IMPORT, this.filteredImport);
        }

        @Override
        public void readFromNBT(CompoundTag tag) {
            super.readFromNBT(tag);
            this.inputFaces.clear();
            this.knownOutputs.clear();
            this.filteredImport = tag.getBoolean(TAG_FILTERED_IMPORT);
            var pending = tag.getList(NBT_SEND_LIST, Tag.TAG_COMPOUND);
            for (int i = 0; i < pending.size(); i++) {
                var entry = pending.getCompound(i);
                var stack = GenericStack.readTag(entry);
                int face = entry.getByte(TAG_INPUT_FACE);
                if (stack != null && entry.contains(TAG_INPUT_FACE, Tag.TAG_BYTE) && face >= 0 && face < 6) {
                    this.inputFaces.put(stack.what(), Direction.from3DDataValue(face));
                }
            }
            var tracked = tag.getList(TAG_TRACKED_OUTPUTS, Tag.TAG_COMPOUND);
            for (int i = 0; i < tracked.size(); i++) {
                var stack = GenericStack.readTag(tracked.getCompound(i));
                if (stack != null) {
                    this.knownOutputs.add(stack.what());
                }
            }
        }

        @Override
        public InternalInventory getPatternInv() {
            return DISABLED_PATTERN_INVENTORY;
        }

        private AppEngInternalInventory getActualPatternInventory() {
            return (AppEngInternalInventory) super.getPatternInv();
        }
    }
}
