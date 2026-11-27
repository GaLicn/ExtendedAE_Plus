package com.extendedae_plus.util.smartDoubling;

import appeng.api.AECapabilities;
import appeng.api.behaviors.GenericInternalInventory;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import com.extendedae_plus.mixin.ae2.accessor.GenericStorageAccessor;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.capabilities.Capabilities;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/** 同一目标面上用于接收处理样板全部输入的库存。 */
interface MachineInputStorage {
    long maxCopies(long requested);

    Dispatch plan();

    MachineInputStorage UNAVAILABLE = new MachineInputStorage() {
        @Override
        public long maxCopies(long requested) {
            return 0;
        }

        @Override
        public Dispatch plan() {
            return Dispatch.REJECTED;
        }
    };

    static @Nullable MachineInputStorage find(ServerLevel level, BlockPos target, Direction face,
            Map<AEKey, Long> materials) {
        // 供应器优先向 ME 存储写入。旁路能力的槽位无法代表该存储的容量或权限。
        if (level.getCapability(AECapabilities.ME_STORAGE, target, face) != null) return null;

        Map<AEItemKey, Long> items = new LinkedHashMap<>();
        Map<AEFluidKey, Long> fluids = new LinkedHashMap<>();
        materials.forEach((key, amount) -> {
            if (key instanceof AEItemKey item) items.put(item, amount);
            else fluids.put((AEFluidKey) key, amount);
        });
        var itemHandler = items.isEmpty() ? null : level.getCapability(Capabilities.ItemHandler.BLOCK, target, face);
        var fluidHandler = fluids.isEmpty() ? null : level.getCapability(Capabilities.FluidHandler.BLOCK, target, face);
        if (itemHandler == null && fluidHandler == null) return null;
        if ((!items.isEmpty() && itemHandler == null) || (!fluids.isEmpty() && fluidHandler == null)) {
            return UNAVAILABLE;
        }

        var fluidInventory = backingInventory(fluidHandler, GenericStackFluidStorage.class);
        if (fluidInventory != null && fluidInventory == backingInventory(itemHandler, GenericStackItemStorage.class)) {
            // AE2 可将同一库存同时暴露为物品栏与流体罐，每个底层槽只能分配一次。
            return new SlotBatchLayout(SlotBatchLayout.genericSlots(fluidInventory), materials);
        }
        var itemStorage = itemHandler == null ? null : new SlotBatchLayout(ItemBatchLayout.slots(itemHandler), items);
        if (fluidHandler == null) return itemStorage;
        MachineInputStorage fluidStorage = fluidInventory == null
                ? new FluidBatchLayout(fluidHandler, fluids)
                : new SlotBatchLayout(SlotBatchLayout.genericSlots(fluidInventory), fluids);
        return itemStorage == null ? fluidStorage : new Separate(itemStorage, fluidStorage);
    }

    private static @Nullable GenericInternalInventory backingInventory(@Nullable Object handler, Class<?> adapter) {
        // 仅标准适配器逐槽委托给此库存。子类可能覆写输入权限或重定向写入。
        return handler != null && handler.getClass() == adapter
                ? ((GenericStorageAccessor) handler).eap$getInventory() : null;
    }

    record Separate(MachineInputStorage items, MachineInputStorage fluids) implements MachineInputStorage {
        @Override
        public long maxCopies(long requested) {
            long itemCopies = items.maxCopies(requested);
            return itemCopies == 0 ? 0 : fluids.maxCopies(itemCopies);
        }

        @Override
        public Dispatch plan() {
            var itemPlan = items.plan();
            if (itemPlan == Dispatch.REJECTED) return Dispatch.REJECTED;
            var fluidPlan = fluids.plan();
            if (fluidPlan == Dispatch.REJECTED) return Dispatch.REJECTED;
            return remainder -> {
                itemPlan.commit(remainder);
                fluidPlan.commit(remainder);
            };
        }
    }
}
