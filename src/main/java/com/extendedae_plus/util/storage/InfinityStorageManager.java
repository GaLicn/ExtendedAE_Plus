package com.extendedae_plus.util.storage;

import appeng.core.AELog;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Persistent storage manager for all infinity disks in the current world. */
public class InfinityStorageManager extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final Object2ObjectMap<UUID, Cell> cells = new Object2ObjectOpenHashMap<>();
    private final ListTag malformed = new ListTag();
    private long storageRevision;
    private boolean closed;
    private boolean savingFile;

    public static InfinityStorageManager readNbt(CompoundTag nbt) {
        return readFileData(nbt.copy());
    }

    private static InfinityStorageManager readFileData(CompoundTag nbt) {
        if (!nbt.contains(InfinityConstants.FORMAT_VERSION_FIELD, Tag.TAG_INT)
                || nbt.getInt(InfinityConstants.FORMAT_VERSION_FIELD) != InfinityConstants.FORMAT_VERSION) {
            throw new IllegalArgumentException("Unsupported or missing Devourer storage version");
        }
        var manager = new InfinityStorageManager();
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
    public void save(File file) {
        if (!isDirty() || closed) {
            return;
        }
        savingFile = true;
        try {
            var root = new CompoundTag();
            root.put("data", save(new CompoundTag()));
            NbtUtils.addCurrentDataVersion(root);

            var target = file.toPath();
            var staging = target.resolveSibling(target.getFileName() + ".tmp");
            NbtIo.writeCompressed(root, staging.toFile());
            try {
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(staging, target, StandardCopyOption.REPLACE_EXISTING);
            }
            setDirty(false);
        } catch (IOException failure) {
            LOGGER.error("Failed to save Devourer storage to {}", file, failure);
        } finally {
            savingFile = false;
        }
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag nbt) {
        requireOpen();
        ListTag list = new ListTag();
        for (var entry : Object2ObjectMaps.fastIterable(cells)) {
            CompoundTag cell = new CompoundTag();
            cell.putUUID(InfinityConstants.INFINITY_CELL_UUID, entry.getKey());
            var data = entry.getValue().encode();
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
        return open(world.getDataStorage(), server.getWorldPath(LevelResource.ROOT).resolve("data"));
    }

    @Nullable
    public static InfinityStorageManager open(DimensionDataStorage storage, Path directory) {
        String name = InfinityConstants.SAVE_FILE_NAME;
        InfinityStorageManager manager = storage.get(InfinityStorageManager::readFileData, name);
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
        return manager.isOpen() ? manager : null;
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
                storage = InfinityDataStorage.loadFromNBT(encoded);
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

        CompoundTag encode() {
            if (dirty != null) {
                encoded = dirty.serializeNBT();
                dirty = null;
            }
            return encoded;
        }
    }
}
