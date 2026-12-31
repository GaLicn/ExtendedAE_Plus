package com.extendedae_plus.api.storage;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.config.IncludeExclude;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.core.definitions.AEItems;
import appeng.util.ConfigInventory;
import appeng.util.prioritylist.IPartitionList;
import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.items.InfinityBigIntegerCellItem;
import com.extendedae_plus.util.storage.InfinityConstants;
import com.extendedae_plus.util.storage.InfinityDataStorage;
import com.extendedae_plus.util.storage.InfinityStorageManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ObjLongConsumer;

/** Storage-cell implementation for the Devourer disk. */
public class InfinityBigIntegerCellInventory implements StorageCell {
    private static final BigInteger BI_THOUSAND = BigInteger.valueOf(1_000);
    private static final BigDecimal DECIMAL_THOUSAND = BigDecimal.valueOf(1_000);
    private static final String[] BIG_INTEGER_UNITS = {"", "K", "M", "G", "T", "P", "E", "Z", "Y"};

    private final InfinityBigIntegerCellItem cell;
    private final ItemStack self;
    @Nullable
    private UUID cellUuid;
    private boolean invalidCellUuid;
    @Nullable
    private final InfinityStorageManager storageManager;
    @Nullable
    private InfinityDataStorage cachedCellStorage;
    private long cachedStorageRevision = Long.MIN_VALUE;
    private final ISaveProvider container;
    private final IPartitionList partitionList;
    private final IncludeExclude partitionListMode;
    private final boolean hasPartitionFilter;
    private boolean isPersisted = true;

    /** Compatibility constructor used by the 1.20 cell handler. */
    public InfinityBigIntegerCellInventory(InfinityBigIntegerCellItem cell,
                                           ItemStack stack,
                                           ISaveProvider saveProvider) {
        this(cell, stack, saveProvider, ExtendedAEPlus.STORAGE_INSTANCE);
    }

    private InfinityBigIntegerCellInventory(InfinityBigIntegerCellItem cell,
                                            ItemStack stack,
                                            ISaveProvider saveProvider,
                                            @Nullable InfinityStorageManager storageManager) {
        this.cell = cell;
        this.self = stack;
        this.cellUuid = this.readUUIDFromStack();
        this.container = saveProvider;
        this.storageManager = storageManager;

        var builder = IPartitionList.builder();
        var upgrades = this.getUpgradesInventory();
        var config = this.getConfigInventory();
        boolean hasInverter = upgrades.isInstalled(AEItems.INVERTER_CARD);
        boolean isFuzzy = upgrades.isInstalled(AEItems.FUZZY_CARD);
        if (isFuzzy) {
            builder.fuzzyMode(this.getFuzzyMode());
        }
        builder.addAll(config.keySet());
        this.partitionListMode = hasInverter ? IncludeExclude.BLACKLIST : IncludeExclude.WHITELIST;
        this.partitionList = builder.build();
        this.hasPartitionFilter = !this.partitionList.isEmpty();
    }

    public static String formatBigInteger(BigInteger number) {
        if (number.compareTo(BI_THOUSAND) < 0) {
            return number.toString();
        }

        DecimalFormat df = new DecimalFormat("#.##");
        BigDecimal value = new BigDecimal(number);
        int unitIndex = 0;
        while (value.compareTo(DECIMAL_THOUSAND) >= 0
                && unitIndex < BIG_INTEGER_UNITS.length - 1) {
            value = value.divide(DECIMAL_THOUSAND, 2, RoundingMode.HALF_UP);
            unitIndex++;
        }
        return df.format(value) + BIG_INTEGER_UNITS[unitIndex];
    }

    public static InfinityBigIntegerCellInventory createInventory(ItemStack stack,
                                                                   ISaveProvider saveProvider) {
        Objects.requireNonNull(stack, "Cannot create cell inventory for null itemstack");
        if (!(stack.getItem() instanceof InfinityBigIntegerCellItem cell)) {
            return null;
        }
        return new InfinityBigIntegerCellInventory(cell, stack, saveProvider);
    }

    @Nullable
    private InfinityDataStorage getExistingCellStorage() {
        if (this.storageManager == null) {
            return null;
        }
        long storageRevision = this.storageManager.getStorageRevision();
        if (this.cachedStorageRevision != storageRevision) {
            this.cellUuid = this.readUUIDFromStack();
            this.cachedCellStorage = this.cellUuid == null ? null : this.storageManager.getCell(this.cellUuid);
            this.cachedStorageRevision = storageRevision;
        }
        return this.cachedCellStorage;
    }

    @Nullable
    private InfinityDataStorage getWritableCellStorage() {
        if (this.storageManager == null || !this.storageManager.isOpen()) {
            return null;
        }

        if (this.cellUuid != null) {
            return this.getExistingCellStorage();
        }
        this.cachedCellStorage = this.storageManager.getOrCreateCell(this.assignNewUUID());
        this.cachedStorageRevision = this.storageManager.getStorageRevision();
        return this.cachedCellStorage;
    }

    @Override
    public CellState getStatus() {
        InfinityDataStorage storage = this.getExistingCellStorage();
        if (storage == null) {
            return this.cellUuid != null || this.invalidCellUuid ? CellState.ABSENT : CellState.EMPTY;
        }
        return storage.hasItems() ? CellState.NOT_EMPTY : CellState.EMPTY;
    }

    @Override
    public double getIdleDrain() {
        return 512;
    }

    @Override
    public void persist() {
        if (this.isPersisted || this.storageManager == null || !this.storageManager.isOpen()) {
            return;
        }

        InfinityDataStorage storage = this.getExistingCellStorage();
        BigInteger totalAmount = storage == null ? BigInteger.ZERO : storage.getItemCount();
        int itemTypes = storage == null ? 0 : storage.size();

        CompoundTag tag = this.self.getOrCreateTag();
        if (totalAmount.signum() <= 0) {
            tag.remove(InfinityConstants.INFINITY_ITEM_TOTAL);
            tag.remove(InfinityConstants.INFINITY_ITEM_TYPES);
            tag.remove(InfinityConstants.INFINITY_CELL_ITEM_COUNT);
        } else {
            byte[] itemCountBytes = totalAmount.toByteArray();
            tag.putByteArray(InfinityConstants.INFINITY_ITEM_TOTAL, itemCountBytes);
            tag.putInt(InfinityConstants.INFINITY_ITEM_TYPES, itemTypes);
            tag.putByteArray(InfinityConstants.INFINITY_CELL_ITEM_COUNT, itemCountBytes);
        }

        this.isPersisted = true;
    }

    private void clearCellData() {
        UUID uuid = this.getUUID();
        if (uuid != null && this.storageManager != null) {
            this.storageManager.removeCell(uuid);
        }

        CompoundTag tag = this.self.getOrCreateTag();
        tag.remove(InfinityConstants.INFINITY_CELL_UUID);
        tag.remove(InfinityConstants.INFINITY_ITEM_TOTAL);
        tag.remove(InfinityConstants.INFINITY_ITEM_TYPES);
        tag.remove(InfinityConstants.INFINITY_CELL_ITEM_COUNT);
        if (tag.isEmpty()) {
            this.self.setTag(null);
        }
        this.cellUuid = null;
        this.cachedCellStorage = null;
        this.cachedStorageRevision = Long.MIN_VALUE;
        this.isPersisted = true;

        if (this.container != null) {
            this.container.saveChanges();
        }
    }

    private void saveChanges() {
        this.isPersisted = false;

        if (this.container != null) {
            this.container.saveChanges();
        } else {
            this.persist();
        }
    }

    private UUID assignNewUUID() {
        CompoundTag tag = this.self.getOrCreateTag();
        UUID newUUID = UUID.randomUUID();
        tag.putUUID(InfinityConstants.INFINITY_CELL_UUID, newUUID);
        this.cellUuid = newUUID;
        return newUUID;
    }

    @Nullable
    private UUID readUUIDFromStack() {
        this.invalidCellUuid = false;
        CompoundTag tag = this.self.getTag();
        if (tag == null) {
            return null;
        }
        this.invalidCellUuid = tag.contains(InfinityConstants.INFINITY_CELL_UUID)
                && !tag.hasUUID(InfinityConstants.INFINITY_CELL_UUID);
        return tag.hasUUID(InfinityConstants.INFINITY_CELL_UUID)
                ? tag.getUUID(InfinityConstants.INFINITY_CELL_UUID)
                : null;
    }

    public UUID getUUID() {
        this.getExistingCellStorage();
        return this.cellUuid;
    }

    public boolean hasUUID() {
        return this.getUUID() != null;
    }

    /** Compatibility accessor retained for existing integrations. */
    public BigInteger getTotalAEKey2Amounts() {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage == null ? BigInteger.ZERO : storage.getItemCount();
    }

    /** Compatibility accessor retained for existing integrations. */
    public int getTotalAEKeyType() {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage == null ? 0 : storage.size();
    }

    /** Compatibility accessor retained for existing integrations. */
    public String getTotalStorage() {
        return formatBigInteger(this.getTotalAEKey2Amounts());
    }

    private ConfigInventory getConfigInventory() {
        return this.cell.getConfigInventory(this.self);
    }

    private IUpgradeInventory getUpgradesInventory() {
        return this.cell.getUpgrades(this.self);
    }

    private FuzzyMode getFuzzyMode() {
        return this.cell.getFuzzyMode(this.self);
    }

    /**
     * 向调用方持有的未挂载吞噬盘插入精确数量。调用方负责保存变更后的原始物品堆栈。
     *
     * @param level 当前服务端世界，调用须在其服务端线程执行
     * @param stack 实际持有的吞噬盘物品堆栈
     * @param what 要插入的 AE2 资源键
     * @param amount 请求插入的数量，采用资源键的 AE2 原生单位
     * @param mode 模拟或实际写入
     * @return 接受的数量。目标无效或拒绝插入时返回零
     * @throws IllegalStateException 有效请求从服务端线程以外发起时
     */
    public static BigInteger insert(ServerLevel level, ItemStack stack, AEKey what, BigInteger amount,
                                    Actionable mode) {
        if (amount.signum() <= 0 || stack.isEmpty() || !(stack.getItem() instanceof InfinityBigIntegerCellItem cell)) {
            return BigInteger.ZERO;
        }

        var server = level.getServer();
        if (!server.isSameThread()) {
            throw new IllegalStateException("Devourer cell insertion requires the server thread");
        }

        // AE2 15.4 的升级配置读取会创建空 NBT，模拟时使用副本以保留原物品堆栈。
        ItemStack target = mode == Actionable.SIMULATE ? stack.copy() : stack;
        var inventory = new InfinityBigIntegerCellInventory(cell, target, null, InfinityStorageManager.getInstance(server));
        return inventory.insert(what, amount, mode);
    }

    @Override
    public long insert(AEKey what, long amount, Actionable mode, IActionSource source) {
        if (amount <= 0 || !this.canInsert(what)) {
            return 0;
        }

        // 模拟插入无需分配磁盘 UUID 或创建磁盘存储记录。
        if (mode != Actionable.MODULATE) {
            return amount;
        }

        var cellStorage = this.getWritableCellStorage();
        if (cellStorage == null) {
            return 0;
        }

        cellStorage.insert(what, amount);
        this.saveChanges();
        return amount;
    }

    /**
     * 通过当前库存实例插入精确数量。磁盘挂载后应在服务端线程使用宿主持有的库存实例。
     *
     * @param what 要插入的 AE2 资源键
     * @param amount 请求插入的数量，采用资源键的 AE2 原生单位
     * @param mode 模拟或实际写入。模拟保留磁盘和库存状态
     * @return 接受的数量。当前库存全量接受或返回零
     */
    public BigInteger insert(AEKey what, BigInteger amount, Actionable mode) {
        Objects.requireNonNull(what, "what");
        Objects.requireNonNull(mode, "mode");
        if (amount.signum() <= 0 || !this.canInsert(what)) {
            return BigInteger.ZERO;
        }
        if (mode == Actionable.SIMULATE) {
            return amount;
        }

        var cellStorage = this.getWritableCellStorage();
        if (cellStorage == null) {
            return BigInteger.ZERO;
        }

        cellStorage.insert(what, amount);
        this.saveChanges();
        return amount;
    }

    private boolean canInsert(AEKey what) {
        if (this.storageManager == null || !this.storageManager.isOpen()) {
            return false;
        }
        var existing = this.getExistingCellStorage();
        if (this.invalidCellUuid || (this.cellUuid != null && existing == null)
                || (this.hasPartitionFilter && !this.partitionList.matchesFilter(what, this.partitionListMode))) {
            return false;
        }
        if (what instanceof AEItemKey itemKey && itemKey.getItem() instanceof InfinityBigIntegerCellItem) {
            CompoundTag tag = itemKey.getTag();
            return tag == null || tag.isEmpty();
        }
        return true;
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
        if (amount <= 0 || this.storageManager == null) {
            return 0;
        }

        InfinityDataStorage storage = this.getExistingCellStorage();
        if (storage == null) {
            return 0;
        }

        if (mode != Actionable.MODULATE) {
            return storage.getExtractableAmount(what, amount);
        }

        long extractedAmount = storage.extract(what, amount, true);
        if (extractedAmount > 0) {
            if (!storage.hasItems()) {
                this.clearCellData();
            } else {
                this.saveChanges();
            }
        }
        return extractedAmount;
    }

    @Override
    public void getAvailableStacks(KeyCounter out) {
        InfinityDataStorage storage = this.getExistingCellStorage();
        if (storage != null && storage.hasItems()) {
            storage.addAvailableStacks(out);
        }
    }

    public Object getListingIdentity() {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage == null ? this : storage;
    }

    public long getListingVersion() {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage == null ? 0 : storage.getListingVersion();
    }

    public boolean hasFuzzyListingKeys() {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage != null && storage.hasFuzzyKeys();
    }

    public int getListingKeyCount() {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage == null ? 0 : storage.size();
    }

    public boolean hasListingKeyCollisions() {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage != null && storage.hasListingKeyCollisions();
    }

    public long getListedAmount(AEKey key) {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage == null ? 0 : storage.getListedAmount(key);
    }

    public boolean visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor) {
        InfinityDataStorage storage = this.getExistingCellStorage();
        return storage == null ? since == 0 && current == 0
                : storage.visitListingChanges(since, current, visitor);
    }

    @Override
    public Component getDescription() {
        return this.self.getHoverName();
    }
}
