package com.extendedae_plus.util.storage;

import appeng.core.AELog;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;

import javax.annotation.Nullable;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 本代码参考了 AE2Things[](https://github.com/Technici4n/AE2Things-Forge)，并遵循 MIT 许可证。<p>
 * 原始版权归 Technici4n 所有。<p>
 */
public class InfinityStorageManager extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Factory<InfinityStorageManager> FACTORY = new Factory<>(InfinityStorageManager::new, InfinityStorageManager::readFileData);
    private final Object2ObjectMap<UUID, Cell> cells = new Object2ObjectOpenHashMap<>();
    private final ListTag malformed = new ListTag();
    private long storageRevision;
    private boolean closed;
    private boolean savingFile;
    @Nullable private FileWrite latestWrite;
    private WeakReference<HolderLookup.Provider> registries;

    public static InfinityStorageManager readNbt(CompoundTag nbt, HolderLookup.Provider registries) {
        return readFileData(nbt.copy(), registries);
    }

    private static InfinityStorageManager readFileData(CompoundTag nbt, HolderLookup.Provider registries) {
        if (!nbt.contains(InfinityConstants.FORMAT_VERSION_FIELD, Tag.TAG_INT)
                || nbt.getInt(InfinityConstants.FORMAT_VERSION_FIELD) != InfinityConstants.FORMAT_VERSION) {
            throw new IllegalArgumentException("Unsupported or missing Devourer storage version");
        }
        var manager = new InfinityStorageManager();
        manager.registries = new WeakReference<>(registries);
        ListTag list = InfinityDataStorage.requireList(nbt, InfinityConstants.INFINITY_CELL_LIST);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag cell = list.getCompound(index);
            if (!cell.hasUUID(InfinityConstants.INFINITY_CELL_UUID)
                    || !cell.contains(InfinityConstants.INFINITY_CELL_DATA, Tag.TAG_COMPOUND)) {
                AELog.warn("Preserving invalid Devourer cell at index %d", index);
                manager.malformed.add(cell);
                continue;
            }
            UUID uuid = cell.getUUID(InfinityConstants.INFINITY_CELL_UUID);
            CompoundTag data = cell.getCompound(InfinityConstants.INFINITY_CELL_DATA);
            ListTag keys = InfinityDataStorage.requireList(data, InfinityConstants.INFINITY_CELL_KEYS);
            ListTag amounts = InfinityDataStorage.requireList(data, InfinityConstants.INFINITY_CELL_AMOUNTS);
            if (keys.size() != amounts.size()) {
                throw new IllegalArgumentException("Mismatched Devourer keys and amounts for " + uuid);
            }
            if (manager.cells.putIfAbsent(uuid, manager.new Cell(data)) != null) {
                throw new IllegalArgumentException("Duplicate Devourer cell UUID " + uuid);
            }
        }
        return manager;
    }

    @Override
    public boolean isDirty() {
        return !closed && (super.isDirty() || latestWrite != null && latestWrite.result != WriteResult.SAVED);
    }

    @Override
    public void save(File file, HolderLookup.Provider registries) {
        if (closed || !super.isDirty() && (latestWrite == null || latestWrite.result != WriteResult.FAILED)) {
            return;
        }
        var root = new CompoundTag();
        savingFile = true;
        try {
            root.put("data", save(new CompoundTag(), registries));
            NbtUtils.addCurrentDataVersion(root);
        } finally {
            savingFile = false;
        }

        // 异步任务只更新各自的写入结果，较早的任务无法清除较新快照或后续变更的待保存状态。
        var write = new FileWrite();
        IOUtilities.withIOWorker(() -> write.save(file, root));
        latestWrite = write;
        setDirty(false);
    }

    private enum WriteResult {
        PENDING, SAVED, FAILED
    }

    private static final class FileWrite {
        private volatile WriteResult result = WriteResult.PENDING;

        void save(File file, CompoundTag root) {
            try {
                IOUtilities.writeNbtCompressed(root, file.toPath().toAbsolutePath());
                result = WriteResult.SAVED;
            } catch (IOException failure) {
                result = WriteResult.FAILED;
                LOGGER.error("Failed to save Devourer storage to {}", file, failure);
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag nbt, HolderLookup.Provider provider) {
        requireOpen();
        ListTag list = new ListTag();
        for (var entry : Object2ObjectMaps.fastIterable(cells)) {
            CompoundTag cell = new CompoundTag();
            cell.putUUID(InfinityConstants.INFINITY_CELL_UUID, entry.getKey());
            var data = entry.getValue().encode(provider);
            cell.put(InfinityConstants.INFINITY_CELL_DATA, savingFile ? data : data.copy());
            list.add(cell);
        }
        list.addAll(savingFile ? malformed : malformed.copy());
        nbt.put(InfinityConstants.INFINITY_CELL_LIST, list);
        nbt.putInt(InfinityConstants.FORMAT_VERSION_FIELD, InfinityConstants.FORMAT_VERSION);
        return nbt;
    }

    public Set<UUID> getAllLoadedUUIDs() {
        return Collections.unmodifiableSet(cells.keySet());
    }

    public void updateCell(UUID uuid, InfinityDataStorage storage) {
        requireOpen();
        Objects.requireNonNull(uuid);
        Objects.requireNonNull(storage);
        var previous = cells.get(uuid);
        if (previous != null && previous.loaded != null && previous.loaded.get() == storage) {
            return;
        }
        var cell = new Cell(null);
        cell.attach(storage);
        cell.dirty = storage;
        if (previous != null) {
            previous.detach();
        }
        cells.put(uuid, cell);
        storageRevision++;
        setDirty();
    }

    public void removeCell(UUID uuid) {
        requireOpen();
        Cell removed = cells.remove(uuid);
        if (removed != null) {
            removed.detach();
            storageRevision++;
            setDirty();
        }
    }

    public boolean hasUUID(UUID uuid) {
        return cells.containsKey(uuid);
    }

    @Nullable
    public InfinityDataStorage getCell(UUID uuid) {
        Cell cell = cells.get(uuid);
        return cell == null ? null : cell.get();
    }

    public long getStorageRevision() {
        return storageRevision;
    }

    public InfinityDataStorage getOrCreateCell(UUID uuid) {
        requireOpen();
        InfinityDataStorage storage = getCell(uuid);
        if (storage == null) {
            storage = new InfinityDataStorage();
            updateCell(uuid, storage);
        }
        return storage;
    }

    public boolean isOpen() {
        return !closed;
    }

    public void close() {
        closed = true;
        cells.values().forEach(Cell::detach);
        cells.clear();
        malformed.clear();
        storageRevision++;
        setDirty(false);
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Devourer storage is closed");
        }
    }

    @Nullable
    public static InfinityStorageManager getInstance(MinecraftServer server) {
        ServerLevel world = server.getLevel(ServerLevel.OVERWORLD);
        return open(world.getDataStorage(), server.getWorldPath(LevelResource.ROOT).resolve("data"), server.registryAccess());
    }

    @Nullable
    public static InfinityStorageManager open(DimensionDataStorage storage, Path directory,
                                              HolderLookup.Provider registries) {
        String name = InfinityConstants.SAVE_FILE_NAME;
        InfinityStorageManager manager = storage.get(FACTORY, name);
        if (manager == null) {
            var file = directory.resolve(name + ".dat");
            if (!Files.isDirectory(directory) || !Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                var unavailable = new InfinityStorageManager();
                unavailable.close();
                storage.set(name, unavailable);
                AELog.error("Devourer storage is unavailable. Refusing to replace %s", file);
                return null;
            }
            manager = new InfinityStorageManager();
            storage.set(name, manager);
        }
        if (!manager.isOpen()) {
            return null;
        }
        if (manager.registries == null || manager.registries.get() != registries) {
            manager.registries = new WeakReference<>(registries);
        }
        return manager;
    }

    public HolderLookup.Provider getRegistries() {
        var r = this.registries;
        if (r == null) {
            throw new IllegalStateException("StorageManager was not initialized properly.");
        }

        var registries = r.get();
        if (registries == null) {
            throw new IllegalStateException("Using a StorageManager whose server was already closed");
        }

        return registries;
    }

    private final class Cell {
        private CompoundTag encoded;
        private WeakReference<InfinityDataStorage> loaded;
        private InfinityDataStorage dirty;

        Cell(@Nullable CompoundTag encoded) {
            this.encoded = encoded;
        }

        InfinityDataStorage get() {
            InfinityDataStorage storage = loaded == null ? null : loaded.get();
            if (storage == null) {
                storage = InfinityDataStorage.loadFromNBT(encoded, getRegistries());
                attach(storage);
            }
            return storage;
        }

        void detach() {
            var storage = loaded == null ? null : loaded.get();
            if (storage != null) {
                storage.onChange(null);
            }
        }

        void attach(InfinityDataStorage storage) {
            loaded = new WeakReference<>(storage);
            storage.onChange(() -> {
                if (dirty == null && !closed) {
                    encoded = null;
                    dirty = storage;
                    setDirty();
                }
            });
        }

        CompoundTag encode(HolderLookup.Provider provider) {
            if (dirty != null) {
                encoded = dirty.serializeNBT(provider);
                dirty = null;
            }
            return encoded;
        }
    }
}
