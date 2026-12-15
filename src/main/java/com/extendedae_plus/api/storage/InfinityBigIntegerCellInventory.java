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
import com.extendedae_plus.items.InfinityBigIntegerCellItem;
import com.extendedae_plus.util.storage.InfinityConstants;
import com.extendedae_plus.util.storage.InfinityDataStorage;
import com.extendedae_plus.util.storage.InfinityStorageManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ObjLongConsumer;

public class InfinityBigIntegerCellInventory implements StorageCell {
    private static final BigInteger BI_THOUSAND = BigInteger.valueOf(1_000);
    private static final BigDecimal DECIMAL_THOUSAND = BigDecimal.valueOf(1_000);
    private static final String[] BIG_INTEGER_UNITS = {"", "K", "M", "G", "T", "P", "E", "Z", "Y"};

    private final InfinityBigIntegerCellItem cell;
    // 磁盘本身
    private final ItemStack self;
    // UUID 在库存对象生命周期内不变，避免高频存取时复制 CustomData 的 NBT
    @Nullable
    private UUID cellUuid;
    private boolean invalidCellUuid;
    @Nullable
    private final InfinityStorageManager storageManager;
    @Nullable
    private InfinityDataStorage cachedCellStorage;
    private long cachedStorageRevision = Long.MIN_VALUE;
    // AE2 提供的保存提供者，用于在容器中批量保存时触发回调
    private final ISaveProvider container;
    private final IPartitionList partitionList;
    private final IncludeExclude partitionListMode;
    private final boolean hasPartitionFilter;
    // 仅用于控制 ItemStack 摘要字段是否需要刷新
    private boolean isPersisted = true;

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

    // 将 BigInteger 格式化为带单位的字符串，保留两位小数
    public static String formatBigInteger(BigInteger number) {
        if (number.compareTo(BI_THOUSAND) < 0) {
            return number.toString();
        }

        DecimalFormat df = new DecimalFormat("#.##");
        BigDecimal bd = new BigDecimal(number);
        BigDecimal thousand = DECIMAL_THOUSAND;
        String[] units = BIG_INTEGER_UNITS;
        int idx = 0;
        while (bd.compareTo(thousand) >= 0 && idx < units.length - 1) {
            bd = bd.divide(thousand, 2, RoundingMode.HALF_UP);
            idx++;
        }
        return df.format(bd) + units[idx];
    }

    static InfinityBigIntegerCellInventory createInventory(ItemStack stack,
                                                           ISaveProvider saveProvider,
                                                           @Nullable InfinityStorageManager storageManager) {
        Objects.requireNonNull(stack, "Cannot create cell inventory for null itemstack");
        if (!(stack.getItem() instanceof InfinityBigIntegerCellItem cell)) {
            return null;
        }
        return new InfinityBigIntegerCellInventory(cell, stack, saveProvider, storageManager);
    }

    @Nullable
    private InfinityDataStorage getExistingCellStorage() {
        if (this.storageManager == null) {
            return null;
        }
        long storageRevision = this.storageManager.getStorageRevision();
        if (this.cachedStorageRevision != storageRevision) {
            if (this.cellUuid == null) {
                this.cellUuid = this.readUUIDFromStack();
            }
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
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        if (cellStorage == null) {
            return this.cellUuid != null || this.invalidCellUuid ? CellState.ABSENT : CellState.EMPTY;
        }
        return cellStorage.hasItems() ? CellState.NOT_EMPTY : CellState.EMPTY;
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

        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        BigInteger totalAmount = cellStorage == null ? BigInteger.ZERO : cellStorage.getItemCount();
        int itemTypes = cellStorage == null ? 0 : cellStorage.size();

        CompoundTag tag = this.self.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (totalAmount.signum() <= 0) {
            tag.remove(InfinityConstants.INFINITY_ITEM_TOTAL);
            tag.remove(InfinityConstants.INFINITY_ITEM_TYPES);
            // 向后兼容
            tag.remove(InfinityConstants.INFINITY_CELL_ITEM_COUNT);
        } else {
            byte[] itemCountBytes = totalAmount.toByteArray();
            tag.putByteArray(InfinityConstants.INFINITY_ITEM_TOTAL, itemCountBytes);
            tag.putInt(InfinityConstants.INFINITY_ITEM_TYPES, itemTypes);
            tag.putByteArray(InfinityConstants.INFINITY_CELL_ITEM_COUNT, itemCountBytes);
        }

        CustomData.set(DataComponents.CUSTOM_DATA, this.self, tag);
        this.isPersisted = true;
    }

    private void clearCellData() {
        UUID uuid = this.getUUID();
        if (uuid != null && this.storageManager != null) {
            this.storageManager.removeCell(uuid);
        }

        CompoundTag tag = this.self.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.remove(InfinityConstants.INFINITY_CELL_UUID);
        tag.remove(InfinityConstants.INFINITY_ITEM_TOTAL);
        tag.remove(InfinityConstants.INFINITY_ITEM_TYPES);
        // 向后兼容
        tag.remove(InfinityConstants.INFINITY_CELL_ITEM_COUNT);
        CustomData.set(DataComponents.CUSTOM_DATA, this.self, tag);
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
        CustomData data = this.self.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = data.copyTag();
        UUID newUUID = UUID.randomUUID();
        tag.putUUID(InfinityConstants.INFINITY_CELL_UUID, newUUID);
        this.self.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        this.cellUuid = newUUID;
        return newUUID;
    }

    @Nullable
    private UUID readUUIDFromStack() {
        CustomData data = this.self.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (data.isEmpty()) {
            return null;
        }

        CompoundTag tag = data.copyTag();
        this.invalidCellUuid = tag.contains(InfinityConstants.INFINITY_CELL_UUID)
                && !tag.hasUUID(InfinityConstants.INFINITY_CELL_UUID);
        return tag.hasUUID(InfinityConstants.INFINITY_CELL_UUID)
                ? tag.getUUID(InfinityConstants.INFINITY_CELL_UUID)
                : null;
    }

    public UUID getUUID() {
        return this.cellUuid;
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

        var inventory = new InfinityBigIntegerCellInventory(cell, stack, null, InfinityStorageManager.getInstance(server));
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
            CustomData data = itemKey.get(DataComponents.CUSTOM_DATA);
            return data == null || data.isEmpty();
        }
        return true;
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
        if (amount <= 0 || this.storageManager == null) {
            return 0;
        }

        var cellStorage = this.getExistingCellStorage();
        if (cellStorage == null) {
            return 0;
        }

        if (mode != Actionable.MODULATE) {
            return cellStorage.getExtractableAmount(what, amount);
        }

        long extractedAmount = cellStorage.extract(what, amount, true);
        if (extractedAmount > 0) {
            if (!cellStorage.hasItems()) {
                this.clearCellData();
            } else {
                this.saveChanges();
            }
        }

        return extractedAmount;
    }

    @Override
    public void getAvailableStacks(KeyCounter out) {
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        if (cellStorage != null && cellStorage.hasItems()) {
            cellStorage.addAvailableStacks(out);
        }
    }

    public Object getListingIdentity() {
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        return cellStorage == null ? this : cellStorage;
    }

    public long getListingVersion() {
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        return cellStorage == null ? 0 : cellStorage.getListingVersion();
    }

    public boolean hasFuzzyListingKeys() {
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        return cellStorage != null && cellStorage.hasFuzzyKeys();
    }

    public int getListingKeyCount() {
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        return cellStorage == null ? 0 : cellStorage.size();
    }

    public boolean hasListingKeyCollisions() {
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        return cellStorage != null && cellStorage.hasListingKeyCollisions();
    }

    public long getListedAmount(AEKey key) {
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        return cellStorage == null ? 0 : cellStorage.getListedAmount(key);
    }

    public boolean visitListingChanges(long since, long current, ObjLongConsumer<AEKey> visitor) {
        InfinityDataStorage cellStorage = this.getExistingCellStorage();
        return cellStorage == null ? since == 0 && current == 0
                : cellStorage.visitListingChanges(since, current, visitor);
    }

    @Override
    public Component getDescription() {
        return this.self.getHoverName();
    }
}
