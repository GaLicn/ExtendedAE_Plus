package com.extendedae_plus.content.ae2;

import appeng.api.config.Setting;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.ids.AEComponents;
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
import appeng.me.helpers.MachineSource;
import appeng.parts.AEBasePart;
import appeng.util.ConfigManager;
import appeng.util.SettingsFrom;
import appeng.util.inv.AppEngInternalInventory;
import com.extendedae_plus.api.bridge.MirrorPatternProviderMasterBridge;
import com.extendedae_plus.api.bridge.PatternProviderLogicSyncBridge;
import com.extendedae_plus.api.bridge.PatternProviderPageUnlockBridge;
import com.extendedae_plus.api.config.EAPSettings;
import com.extendedae_plus.compat.AdvancedAEScaledPatternBridge;
import com.extendedae_plus.compat.MirrorInduction;
import com.extendedae_plus.compat.UpgradeSlotCompat;
import com.extendedae_plus.init.ModBlockEntities;
import com.extendedae_plus.util.ModCheckUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private int lastSyncedSlots = -1;
    private boolean needsUnboundPatternCleanup;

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

    public static void serverTick(Level level, BlockPos pos, BlockState state, MirrorPatternProviderBlockEntity blockEntity) {
        if (level instanceof ServerLevel serverLevel) {
            blockEntity.serverTick(serverLevel);
        }
    }

    private void serverTick(ServerLevel level) {
        if (level.getGameTime() < this.nextSyncTick) {
            return;
        }

        this.nextSyncTick = level.getGameTime() + this.syncBoundMaster();
    }

    @Override
    public void onReady() {
        super.onReady();
        if (this.getLevel() instanceof ServerLevel serverLevel) {
            this.scheduleImmediateSync();
            this.nextSyncTick = serverLevel.getGameTime() + this.syncBoundMaster();
        }
    }

    @Override
    public void saveAdditional(CompoundTag data, HolderLookup.Provider registries) {
        super.saveAdditional(data, registries);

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
    public void loadTag(CompoundTag data, HolderLookup.Provider registries) {
        super.loadTag(data, registries);

        this.masterDimension = null;
        this.masterPos = null;
        this.masterSide = null;
        this.scheduleImmediateSync();
        this.invalidatePatternSyncState();
        this.needsUnboundPatternCleanup = true;
        if (data.contains(TAG_MASTER, Tag.TAG_COMPOUND)) {
            var masterTag = data.getCompound(TAG_MASTER);
            if (masterTag.contains(TAG_MASTER_DIMENSION, Tag.TAG_STRING) && masterTag.contains(TAG_MASTER_POS, Tag.TAG_LONG)) {
                this.masterDimension = ResourceKey.create(
                        Registries.DIMENSION,
                        ResourceLocation.parse(masterTag.getString(TAG_MASTER_DIMENSION)));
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
        var mirroredPatterns = patternInventory.toItemContainerContents();

        patternInventory.fromItemContainerContents(ItemContainerContents.EMPTY);
        this.getLogic().updatePatterns();
        this.getLogic().addDrops(drops);

        patternInventory.fromItemContainerContents(mirroredPatterns);
        this.getLogic().updatePatterns();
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
            if (this.syncFromMaster(resolvedMaster)) {
                // A newly bound mirror must not inherit the unbound 40-tick retry delay.
                this.scheduleImmediateSync();
            }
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

    private int syncBoundMaster() {
        if (this.masterDimension == null || this.masterPos == null) {
            if (this.needsUnboundPatternCleanup) {
                ((MirrorLogic) getLogic()).refreshInduction(null);
                this.needsUnboundPatternCleanup = false;
                if (this.clearMirroredPatterns()) {
                    this.flushStateChanges();
                }
            }
            return UNLOADED_MASTER_RETRY_INTERVAL;
        }

        var master = this.resolveBoundMaster();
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

        ((MirrorLogic) getLogic()).refreshInduction(null);
        return UNLOADED_MASTER_RETRY_INTERVAL;
    }

    // Called only after a failed lookup. An unloaded chunk is not a broken binding.
    private boolean shouldClearBrokenBinding() {
        return this.getLoadedMasterLevel() != null;
    }

    private boolean clearMasterBinding(boolean clearMirroredPatterns) {
        ((MirrorLogic) getLogic()).refreshInduction(null);
        var hadBinding = this.masterDimension != null || this.masterPos != null;

        this.masterDimension = null;
        this.masterPos = null;
        this.masterSide = null;
        this.invalidatePatternSyncState();
        this.needsUnboundPatternCleanup = false;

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
            this.invalidatePatternSyncState();
        }
        return changed;
    }

    private boolean syncFromMaster(ResolvedMaster master) {
        var bindingChanged = this.setBoundMaster(master.location());
        this.cachedMaster = master;
        ((MirrorLogic) getLogic()).refreshInduction(master.host());
        var changed = bindingChanged;
        changed |= this.syncMirroredSettings(master.host());
        changed |= this.syncMirroredPatterns(master.host(), bindingChanged);

        if (changed) {
            this.flushStateChanges();
        }

        return changed;
    }

    private boolean syncMirroredSettings(MirrorPatternProviderMasterBridge master) {
        if (!this.hasDifferentMirroredSettings(master)) {
            return false;
        }

        var changed = false;
        var builder = DataComponentMap.builder();
        var customName = master.eap$getMirrorCustomName();
        if (!Objects.equals(this.getCustomName(), customName) && customName != null) {
            builder.set(AEComponents.EXPORTED_CUSTOM_NAME, customName);
        }
        if (!Objects.equals(this.getCustomName(), customName)) {
            // 只经由方块实体同步名称，避免内存卡通用导入反复刷新配置。
            super.importSettings(SettingsFrom.MEMORY_CARD, builder.build(), null);
            changed = true;
        }

        changed |= syncSharedConfigSettings(master.eap$getMirrorConfigManager(), this.getLogic().getConfigManager());

        if (this.getLogic().getPriority() != master.eap$getMirrorPriority()) {
            this.getLogic().setPriority(master.eap$getMirrorPriority());
            changed = true;
        }

        if (master.eap$supportsMirrorPushDirection()) {
            var pushDirection = master.eap$getMirrorPushDirection();
            if (this.getBlockState().getValue(PatternProviderBlock.PUSH_DIRECTION) != pushDirection) {
                var level = this.getLevel();
                if (level != null) {
                    level.setBlockAndUpdate(this.getBlockPos(), this.getBlockState().setValue(
                            PatternProviderBlock.PUSH_DIRECTION, pushDirection));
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
                && this.getBlockState().getValue(PatternProviderBlock.PUSH_DIRECTION) != master.eap$getMirrorPushDirection();
    }

    private boolean syncMirroredPatterns(MirrorPatternProviderMasterBridge master, boolean forceSync) {
        var version = master.eap$getMirrorPatternSyncVersion();
        var inventory = master.eap$getMirrorPatternInventory();
        int slots = Math.min(master.eap$getMirrorUnlockedPatternSlots(), inventory.size());
        // A replacement at the same position can have the same revision but a different inventory.
        if (!forceSync && version != UNKNOWN_PATTERN_SYNC_VERSION && version == lastSyncedPatternVersion
                && inventory == lastSyncedPatternInventory && slots == lastSyncedSlots) {
            return false;
        }

        boolean changed = ((MirrorLogic) getLogic()).copyPatterns(inventory, slots);
        lastSyncedPatternVersion = version;
        lastSyncedPatternInventory = inventory;
        lastSyncedSlots = slots;
        return changed;
    }

    private boolean clearMirroredPatterns() {
        return ((MirrorLogic) getLogic()).copyPatterns(DISABLED_PATTERN_INVENTORY, 0);
    }

    private AppEngInternalInventory getPatternInventory() {
        return ((MirrorLogic) this.getLogic()).getActualPatternInventory();
    }

    private void flushStateChanges() {
        this.saveChanges();
        this.markForClientUpdate();
    }

    private void scheduleImmediateSync() {
        this.nextSyncTick = Long.MIN_VALUE;
    }

    private void invalidatePatternSyncState() {
        this.cachedMaster = null;
        this.lastSyncedPatternVersion = UNKNOWN_PATTERN_SYNC_VERSION;
        this.lastSyncedPatternInventory = null;
        this.lastSyncedSlots = -1;
    }

    private static int getMirrorPatternSlotCapacity() {
        return Math.max(AE2_PATTERN_SLOTS, UpgradeSlotCompat.getExtendedPatternProviderPatternCapacity());
    }

    private static boolean sameStack(ItemStack left, ItemStack right) {
        if (left.isEmpty() && right.isEmpty()) {
            return true;
        }

        return ItemStack.isSameItemSameComponents(left, right) && left.getCount() == right.getCount();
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

    @Nullable
    private Component appendMasterSide(MutableComponent component) {
        if (this.masterSide != null) {
            component.append(Component.literal(" [" + this.masterSide.getSerializedName() + "]"));
        }
        return component;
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

    /**
     * AdvancedAE 含有普通供应器不支持的配置项；仅比较双方共有项，避免无意义的周期性重载。
     */
    private static boolean haveSameSharedConfigSettings(IConfigManager mirror, IConfigManager master) {
        if (!haveSameConfigSetting(mirror, master, EAPSettings.ADVANCED_BLOCKING)) {
            return false;
        }

        for (var setting : master.getSettings()) {
            if (setting == EAPSettings.ADVANCED_BLOCKING) {
                continue;
            }
            if (mirror.hasSetting(setting)
                    && !Objects.equals(getConfigValue(mirror, setting), getConfigValue(master, setting))) {
                return false;
            }
        }
        return true;
    }

    private static boolean syncSharedConfigSettings(IConfigManager master, IConfigManager mirror) {
        // 智能阻挡必须显式同步，不能只依赖 getSettings() 的迭代结果。
        var changed = syncConfigSetting(master, mirror, EAPSettings.ADVANCED_BLOCKING);
        for (var setting : master.getSettings()) {
            if (setting == EAPSettings.ADVANCED_BLOCKING) {
                continue;
            }
            if (mirror.hasSetting(setting)
                    && !Objects.equals(getConfigValue(master, setting), getConfigValue(mirror, setting))) {
                copyConfigValue(master, mirror, setting);
                changed = true;
            }
        }
        return changed;
    }

    private static <T extends Enum<T>> boolean haveSameConfigSetting(
            IConfigManager mirror, IConfigManager master, Setting<T> setting) {
        if (!master.hasSetting(setting) || !mirror.hasSetting(setting)) {
            return true;
        }
        return Objects.equals(mirror.getSetting(setting), master.getSetting(setting));
    }

    private static <T extends Enum<T>> boolean syncConfigSetting(
            IConfigManager source, IConfigManager target, Setting<T> setting) {
        if (!source.hasSetting(setting) || !target.hasSetting(setting)) {
            return false;
        }

        var sourceValue = source.getSetting(setting);
        if (Objects.equals(sourceValue, target.getSetting(setting))) {
            return false;
        }

        target.putSetting(setting, sourceValue);
        return true;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Enum<?> getConfigValue(IConfigManager manager, Setting setting) {
        return manager.getSetting(setting);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void copyConfigValue(IConfigManager source, IConfigManager target, Setting setting) {
        target.putSetting(setting, source.getSetting(setting));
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
        public int eap$getMirrorPriority() {
            return host.getPriority();
        }

        @Override
        public EnumSet<Direction> eap$getMirrorTargets() {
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
            return host.getLogic() instanceof PatternProviderPageUnlockBridge bridge
                    ? bridge.eap$getUnlockedPatternSlots() : eap$getMirrorPatternInventory().size();
        }

        @Override
        public boolean eap$hasMirrorUpgrade(ItemLike upgrade) {
            return host.getLogic() instanceof IUpgradeableObject upgradable
                    && upgradable.getUpgrades().isInstalled(upgrade);
        }

    }

    public static final class MirrorLogic extends PatternProviderLogic {
        private static final String TAG_INPUT_FACE = "eap_mirror_input_face";
        private final MirrorPatternProviderBlockEntity mirror;
        private boolean copyingPatterns;
        private final MachineSource source;
        private final Map<AEKey, Direction> inputFaces = new HashMap<>();
        private final MirrorTargetCache[] targets = new MirrorTargetCache[6];
        @Nullable
        private final Consumer<MirrorPatternProviderMasterBridge> induction;

        private MirrorLogic(IManagedGridNode mainNode, MirrorPatternProviderBlockEntity mirrorHost,
                int patternInventorySize) {
            super(mainNode, mirrorHost, patternInventorySize);
            this.mirror = mirrorHost;
            this.source = new MachineSource(mainNode::getNode);
            this.induction = ModCheckUtils.isAppfluxLoading()
                    ? new MirrorInduction(mirrorHost, mainNode, source) : null;
            ensureAdvancedBlockingSetting();
        }

        private void refreshInduction(@Nullable MirrorPatternProviderMasterBridge master) {
            if (induction != null) induction.accept(master);
        }

        private boolean copyPatterns(InternalInventory source, int slots) {
            var target = getActualPatternInventory();
            boolean changed = false;
            copyingPatterns = true;
            try {
                for (int slot = 0; slot < target.size(); slot++) {
                    var desired = slot < slots ? source.getStackInSlot(slot) : ItemStack.EMPTY;
                    if (!sameStack(desired, target.getStackInSlot(slot))) {
                        target.setItemDirect(slot, desired.copy());
                        changed = true;
                    }
                }
            } finally {
                copyingPatterns = false;
                if (changed) super.updatePatterns();
            }
            return changed;
        }

        @Override
        public void updatePatterns() {
            // Every setItemDirect calls back here. Publish only after the batch is complete.
            if (!copyingPatterns) super.updatePatterns();
        }

        public void beginMirrorPush(IPatternDetails pattern) {
            if (!isBusy() && ModCheckUtils.isAAELoading()) {
                inputFaces.clear();
                AdvancedAEScaledPatternBridge.copyInputFaces(pattern, inputFaces);
            }
        }

        @Nullable
        public PatternProviderTarget findRoutedTarget(Direction side) {
            if (inputFaces.isEmpty() || !(mirror.getLevel() instanceof ServerLevel level)) {
                return null;
            }
            int index = side.get3DDataValue();
            if (targets[index] == null) {
                targets[index] = new MirrorTargetCache(level, mirror.getBlockPos().relative(side),
                        source, inputFaces, side.getOpposite());
            }
            return targets[index];
        }

        public void clearCompletedInputFaces() {
            if (!isBusy()) inputFaces.clear();
        }

        @Override
        public void clearContent() {
            super.clearContent();
            inputFaces.clear();
        }

        @Override
        public void writeToNBT(CompoundTag tag, HolderLookup.Provider registries) {
            super.writeToNBT(tag, registries);
            if (inputFaces.isEmpty()) return;
            // Persist only pending stacks. AE2 owns the send queue, amounts and target block.
            var pending = tag.getList(NBT_SEND_LIST, Tag.TAG_COMPOUND);
            for (int i = 0; i < pending.size(); i++) {
                var entry = pending.getCompound(i);
                var stack = GenericStack.readTag(registries, entry);
                var face = stack == null ? null : inputFaces.get(stack.what());
                if (face != null) entry.putByte(TAG_INPUT_FACE, (byte) face.get3DDataValue());
            }
        }

        @Override
        public void readFromNBT(CompoundTag tag, HolderLookup.Provider registries) {
            super.readFromNBT(tag, registries);
            inputFaces.clear();
            var pending = tag.getList(NBT_SEND_LIST, Tag.TAG_COMPOUND);
            for (int i = 0; i < pending.size(); i++) {
                var entry = pending.getCompound(i);
                if (!entry.contains(TAG_INPUT_FACE, Tag.TAG_BYTE)) continue;
                int face = entry.getByte(TAG_INPUT_FACE);
                var stack = GenericStack.readTag(registries, entry);
                if (stack != null && face >= 0 && face < 6) {
                    inputFaces.put(stack.what(), Direction.from3DDataValue(face));
                }
            }
        }

        private void ensureAdvancedBlockingSetting() {
            var manager = this.getConfigManager();
            if (manager instanceof ConfigManager configManager
                    && !configManager.hasSetting(EAPSettings.ADVANCED_BLOCKING)) {
                // 镜像逻辑必须始终拥有智能阻挡配置，才能正确接收主供应器状态。
                configManager.registerSetting(EAPSettings.ADVANCED_BLOCKING, YesNo.NO);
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
