package com.extendedae_plus.ae;

import appeng.api.implementations.items.IMemoryCard;
import appeng.api.implementations.items.MemoryCardMessages;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.block.AEBaseEntityBlock;
import appeng.blockentity.AEBaseBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEParts;
import appeng.core.localization.GuiText;
import appeng.parts.AEBasePart;
import appeng.parts.BusCollisionHelper;
import appeng.parts.p2p.P2PTunnelPart;
import com.extendedae_plus.content.ae2.MirrorPatternProviderBlock;
import appeng.util.SettingsFrom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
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
    private static final String P2P_TYPE = "p2pType";
    private static final ThreadLocal<PasteContext> PASTE_CONTEXT = new ThreadLocal<>();

    private MemoryCardArea() {
    }

    public static boolean canUseCard(ItemStack stack, InteractionHand hand) {
        if (!(stack.getItem() instanceof IMemoryCard card)) return false;
        return hand == InteractionHand.MAIN_HAND || !card.getData(stack.copy()).contains(P2P_TYPE);
    }

    @Nullable
    public static CardSettings getSettings(ItemStack stack) {
        if (!(stack.getItem() instanceof IMemoryCard card)) {
            return null;
        }
        ItemStack copy = stack.copy();
        String source = card.getSettingsName(copy);
        if (source == null || source.isEmpty() || source.equals(GuiText.Blank.getTranslationKey())) {
            return null;
        }
        var data = card.getData(copy);
        Item tunnelItem = null;
        if (data.contains(P2P_TYPE)) {
            if (!data.contains(P2P_TYPE, Tag.TAG_STRING)) return null;
            ResourceLocation id = ResourceLocation.tryParse(data.getString(P2P_TYPE));
            IPartItem<?> part = id == null ? null : IPartItem.byId(id);
            if (part == null || !P2PTunnelPart.class.isAssignableFrom(part.getPartClass())) return null;
            tunnelItem = part.asItem();
        }
        if (tunnelItem == null) {
            if (source.equals(AEParts.INTERFACE.asItem().getDescriptionId())) {
                source = AEBlocks.INTERFACE.asItem().getDescriptionId();
            } else if (source.equals(AEParts.PATTERN_PROVIDER.asItem().getDescriptionId())) {
                source = AEBlocks.PATTERN_PROVIDER.asItem().getDescriptionId();
            }
        }
        return new CardSettings(source, tunnelItem);
    }

    public static boolean isWithinLimit(BlockPos first, BlockPos last) {
        return Math.abs((long) first.getX() - last.getX()) < MAX_EDGE
                && Math.abs((long) first.getY() - last.getY()) < MAX_EDGE
                && Math.abs((long) first.getZ() - last.getZ()) < MAX_EDGE;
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
                        && settings.source().equals(block.getDescriptionId())) {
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

    public record CardSettings(String source, @Nullable Item tunnelItem) {
        private boolean matchesPart(AEBasePart part) {
            var item = part.getPartItem().asItem();
            if (tunnelItem != null) {
                return part instanceof P2PTunnelPart<?> && item == tunnelItem;
            }
            if (!part.useStandardMemoryCard()) {
                return false;
            }
            return source.equals(item.getDescriptionId())
                    || (item == AEParts.INTERFACE.asItem() && source.equals(AEBlocks.INTERFACE.asItem().getDescriptionId()))
                    || (item == AEParts.PATTERN_PROVIDER.asItem()
                            && source.equals(AEBlocks.PATTERN_PROVIDER.asItem().getDescriptionId()));
        }
    }

    public static boolean useTarget(Level level, Player player, InteractionHand hand, Target target, ItemStack card) {
        PasteContext previous = PASTE_CONTEXT.get();
        PASTE_CONTEXT.set(new PasteContext(player, hand, target, card.copy()));
        try {
            return level.getBlockState(target.hit().getBlockPos()).use(level, player, hand, target.hit()).consumesAction();
        } finally {
            if (previous == null) PASTE_CONTEXT.remove();
            else PASTE_CONTEXT.set(previous);
        }
    }

    public static boolean isScopedOffhandTarget(AEBasePart part, Player player, InteractionHand hand) {
        PasteContext context = PASTE_CONTEXT.get();
        return context != null && context.player() == player && context.target().part() == part
                && context.hand() == hand && hand == InteractionHand.OFF_HAND;
    }

    public static String scopedSettingsName(IMemoryCard card, ItemStack stack) {
        String name = card.getSettingsName(stack);
        PasteContext context = PASTE_CONTEXT.get();
        if (context == null || context.player().getItemInHand(context.hand()) != stack
                || !context.target().isStillPresent(context.player().level())
                || !ItemStack.isSameItemSameTags(stack, context.card())) return name;
        if (name.equals(AEParts.INTERFACE.asItem().getDescriptionId())) {
            return AEBlocks.INTERFACE.asItem().getDescriptionId();
        }
        if (name.equals(AEParts.PATTERN_PROVIDER.asItem().getDescriptionId())) {
            return AEBlocks.PATTERN_PROVIDER.asItem().getDescriptionId();
        }
        return name;
    }

    public static boolean pasteScopedOffhand(AEBasePart part, Player player) {
        PasteContext context = PASTE_CONTEXT.get();
        if (context == null || player.isShiftKeyDown() || !context.target().isStillPresent(player.level())
                || !ItemStack.isSameItemSameTags(player.getOffhandItem(), context.card())
                || !(player.getOffhandItem().getItem() instanceof IMemoryCard card)
                || !part.useStandardMemoryCard()) return false;
        CardSettings settings = getSettings(player.getOffhandItem());
        if (settings == null || settings.tunnelItem() != null || !settings.matchesPart(part)) return false;
        part.importSettings(SettingsFrom.MEMORY_CARD, card.getData(player.getOffhandItem()), player);
        card.notifyUser(player, MemoryCardMessages.SETTINGS_LOADED);
        return true;
    }

    private record PasteContext(Player player, InteractionHand hand, Target target, ItemStack card) {}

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
