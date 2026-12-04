package com.extendedae_plus.ae;

import appeng.api.ids.AEComponents;
import appeng.api.implementations.items.IMemoryCard;
import appeng.api.parts.IPartHost;
import appeng.block.AEBaseEntityBlock;
import appeng.blockentity.AEBaseBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEParts;
import appeng.parts.AEBasePart;
import appeng.parts.BusCollisionHelper;
import appeng.parts.p2p.P2PTunnelPart;
import com.extendedae_plus.content.ae2.MirrorPatternProviderBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public final class MemoryCardArea {
    public static final int MAX_EDGE = 16;
    public static final int MAX_TARGETS = 256;
    private static final Direction[] SIDES = Direction.values();

    private MemoryCardArea() {
    }

    public static boolean canUseCard(ItemStack stack, InteractionHand hand) {
        return stack.getItem() instanceof IMemoryCard
                && (hand == InteractionHand.MAIN_HAND || !stack.has(AEComponents.EXPORTED_P2P_TYPE));
    }

    @Nullable
    public static CardSettings getSettings(ItemStack stack) {
        if (!(stack.getItem() instanceof IMemoryCard)) {
            return null;
        }
        var source = stack.get(AEComponents.EXPORTED_SETTINGS_SOURCE);
        if (source == null) {
            return null;
        }
        var tunnelItem = stack.get(AEComponents.EXPORTED_P2P_TYPE);
        if (tunnelItem == null) {
            if (source.equals(AEParts.INTERFACE.asItem().getDescription())) {
                source = AEBlocks.INTERFACE.block().getName();
            } else if (source.equals(AEParts.PATTERN_PROVIDER.asItem().getDescription())) {
                source = AEBlocks.PATTERN_PROVIDER.block().getName();
            }
        }
        return new CardSettings(source, tunnelItem);
    }

    public static boolean isWithinLimit(BlockPos first, BlockPos last) {
        return Math.abs(first.getX() - last.getX()) < MAX_EDGE
                && Math.abs(first.getY() - last.getY()) < MAX_EDGE
                && Math.abs(first.getZ() - last.getZ()) < MAX_EDGE;
    }

    public static boolean isLoaded(Level level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos) && level.hasChunkAt(pos);
    }

    public static List<Target> findTargets(Level level, BlockPos first, BlockPos last, CardSettings settings) {
        if (!isWithinLimit(first, last)) {
            return List.of();
        }
        var targets = new ArrayList<Target>();
        for (var pos : BlockPos.betweenClosed(first, last)) {
            if (!isLoaded(level, pos)) {
                continue;
            }
            var blockEntity = level.getBlockEntity(pos);
            if (blockEntity instanceof IPartHost host) {
                addPartTarget(targets, pos, settings, host, null);
                for (var side : SIDES) {
                    addPartTarget(targets, pos, settings, host, side);
                }
            } else if (settings.tunnelItem() == null && blockEntity instanceof AEBaseBlockEntity) {
                var block = blockEntity.getBlockState().getBlock();
                if (block instanceof AEBaseEntityBlock<?> && !(block instanceof MirrorPatternProviderBlock)
                        && settings.source().equals(block.getName())) {
                    var immutablePos = pos.immutable();
                    targets.add(new Target(new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, immutablePos, false),
                            new AABB(immutablePos), blockEntity, null));
                }
            }
            if (targets.size() > MAX_TARGETS) {
                break;
            }
        }
        return targets;
    }

    private static void addPartTarget(List<Target> targets, BlockPos pos, CardSettings settings, IPartHost host,
            @Nullable Direction side) {
        if (!(host.getPart(side) instanceof AEBasePart part) || !settings.matchesPart(part)) {
            return;
        }

        var boxes = new ArrayList<AABB>();
        part.getBoxes(new BusCollisionHelper(boxes, side, true));
        for (var box : boxes) {
            var hitPoint = box.getCenter();
            var selected = host.selectPartLocal(hitPoint);
            if (selected != null && selected.part == part) {
                var hit = new BlockHitResult(hitPoint.add(Vec3.atLowerCornerOf(pos)),
                        side == null ? Direction.UP : side, pos.immutable(), false);
                targets.add(new Target(hit, box.move(pos), host, part));
                return;
            }
        }
    }

    public record CardSettings(Component source, @Nullable Item tunnelItem) {
        public ItemStack forPaste(ItemStack stack) {
            if (source.equals(stack.get(AEComponents.EXPORTED_SETTINGS_SOURCE))) {
                return stack;
            }
            var copy = stack.copy();
            copy.set(AEComponents.EXPORTED_SETTINGS_SOURCE, source);
            return copy;
        }

        private boolean matchesPart(AEBasePart part) {
            var item = part.getPartItem().asItem();
            if (tunnelItem != null) {
                return part instanceof P2PTunnelPart<?> && item == tunnelItem;
            }
            if (!part.useStandardMemoryCard()) {
                return false;
            }
            return source.equals(item.getDescription())
                    || (item == AEParts.INTERFACE.asItem() && source.equals(AEBlocks.INTERFACE.block().getName()))
                    || (item == AEParts.PATTERN_PROVIDER.asItem()
                            && source.equals(AEBlocks.PATTERN_PROVIDER.block().getName()));
        }
    }

    public record Target(BlockHitResult hit, AABB bounds, Object host, @Nullable AEBasePart part) {
        public boolean isStillPresent(Level level) {
            var pos = hit.getBlockPos();
            if (!isLoaded(level, pos) || level.getBlockEntity(pos) != host) {
                return false;
            }
            if (part == null) {
                return true;
            }
            var selected = ((IPartHost) host).selectPartWorld(hit.getLocation());
            return selected != null && selected.part == part;
        }
    }
}
