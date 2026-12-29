package com.extendedae_plus.content.ae2;

import appeng.api.AECapabilities;
import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.parts.automation.StackWorldBehaviors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

final class MirrorTargetCache implements PatternProviderTarget {
    private final Map<AEKey, Direction> faces;
    private final Direction defaultFace;
    private final ServerLevel level;
    private final BlockPos pos;
    private final IActionSource source;
    private final Map<Direction, BlockCapabilityCache<MEStorage, Direction>> storages = new EnumMap<>(Direction.class);
    private final Map<Direction, Map<AEKeyType, ExternalStorageStrategy>> strategies = new EnumMap<>(Direction.class);

    MirrorTargetCache(ServerLevel level, BlockPos pos, IActionSource source,
            Map<AEKey, Direction> faces, Direction defaultFace) {
        // The mirror owns this map and replaces its contents for each operation.
        this.faces = faces;
        this.defaultFace = defaultFace;
        this.level = level;
        this.pos = pos;
        this.source = source;
    }

    @Override
    public long insert(AEKey what, long amount, Actionable mode) {
        if (!level.hasChunkAt(pos)) return 0;
        var face = faces.getOrDefault(what, defaultFace);
        var storage = directStorage(face);
        if (storage == null) {
            // A machine may invalidate a capability between simulation and insertion.
            var strategy = externalStorage(face).get(what.getType());
            if (strategy != null) storage = strategy.createWrapper(false, () -> {});
        }
        return storage == null ? 0 : storage.insert(what, amount, mode, source);
    }

    @Override
    public boolean containsPatternInput(Set<AEKey> inputs) {
        if (!level.hasChunkAt(pos)) return false;
        var checkedFaces = EnumSet.of(defaultFace);
        checkedFaces.addAll(faces.values());
        for (var face : checkedFaces) {
            var direct = directStorage(face);
            if (direct != null) {
                if (contains(direct, inputs)) return true;
            } else {
                for (var strategy : externalStorage(face).values()) {
                    var storage = strategy.createWrapper(false, () -> {});
                    if (storage != null && contains(storage, inputs)) return true;
                }
            }
        }
        return false;
    }

    private static boolean contains(MEStorage storage, Set<AEKey> inputs) {
        for (var stack : storage.getAvailableStacks()) {
            if (inputs.contains(stack.getKey().dropSecondary())) return true;
        }
        return false;
    }

    private MEStorage directStorage(Direction face) {
        return storages.computeIfAbsent(face,
                side -> BlockCapabilityCache.create(AECapabilities.ME_STORAGE, level, pos, side)).getCapability();
    }

    private Map<AEKeyType, ExternalStorageStrategy> externalStorage(Direction face) {
        return strategies.computeIfAbsent(face, side -> StackWorldBehaviors.createExternalStorageStrategies(level, pos, side));
    }
}
