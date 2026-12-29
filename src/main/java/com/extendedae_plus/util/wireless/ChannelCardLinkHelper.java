package com.extendedae_plus.util.wireless;

import appeng.api.upgrades.IUpgradeInventory;
import com.extendedae_plus.init.ModItems;
import com.extendedae_plus.items.materials.ChannelCardItem;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** 从升级槽读取频道卡绑定信息。 */
public final class ChannelCardLinkHelper {

    private ChannelCardLinkHelper() {
    }

    public record BoundChannel(long channel, @Nullable UUID owner) {
    }

    @Nullable
    public static BoundChannel findBoundChannel(@Nullable IUpgradeInventory upgrades, Supplier<UUID> fallbackOwner) {
        if (upgrades == null) {
            return null;
        }

        for (ItemStack stack : upgrades) {
            if (stack.isEmpty() || stack.getItem() != ModItems.CHANNEL_CARD.get()) {
                continue;
            }

            UUID owner = ChannelCardItem.getOwnerUUID(stack);
            if (owner == null) {
                owner = fallbackOwner.get();
            }

            return new BoundChannel(ChannelCardItem.getChannel(stack), owner);
        }

        return null;
    }

}
