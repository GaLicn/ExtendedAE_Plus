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
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** 同一目标面上用于接收处理样板全部输入的库存。 */
interface MachineInputStorage {
    long maxCopies(long requested);

    Dispatch plan(long copies, BooleanSupplier targetPresent);

    MachineInputStorage UNAVAILABLE = new MachineInputStorage() {
        @Override
        public long maxCopies(long requested) {
            return 0;
        }

        @Override
        public Dispatch plan(long copies, BooleanSupplier targetPresent) {
            return Dispatch.REJECTED;
        }
    };

    static @Nullable Access find(ServerLevel level, BlockPos target, Direction face, Map<AEKey, Long> materials) {
        // 供应器优先向 ME 存储写入。旁路能力的槽位无法代表该存储的容量或权限。
        if (level.getCapability(AECapabilities.ME_STORAGE, target, face) != null) return null;
        boolean needsItems = false;
        boolean needsFluids = false;
        for (var key : materials.keySet()) {
            needsItems |= key instanceof AEItemKey;
            needsFluids |= key instanceof AEFluidKey;
        }
        var items = needsItems ? level.getCapability(Capabilities.ItemHandler.BLOCK, target, face) : null;
        var fluids = needsFluids ? level.getCapability(Capabilities.FluidHandler.BLOCK, target, face) : null;
        return items == null && fluids == null ? null : new Access(items, fluids);
    }

    record Access(@Nullable IItemHandler items, @Nullable IFluidHandler fluids) {
        boolean sameHandlers(Access other) {
            return items == other.items && fluids == other.fluids;
        }

        MachineInputStorage layout(Map<AEKey, Long> materials) {
            var fluidInventory = backingInventory(fluids, GenericStackFluidStorage.class);
            if (fluidInventory != null && fluidInventory == backingInventory(items, GenericStackItemStorage.class)) {
                // AE2 可将同一库存同时暴露为物品栏与流体罐，每个底层槽只能分配一次。
                return new SlotBatchLayout(SlotBatchLayout.genericSlots(fluidInventory), materials);
            }
            Map<AEItemKey, Long> itemAmounts = new LinkedHashMap<>();
            Map<AEFluidKey, Long> fluidAmounts = new LinkedHashMap<>();
            materials.forEach((key, amount) -> {
                if (key instanceof AEItemKey item) itemAmounts.put(item, amount);
                else fluidAmounts.put((AEFluidKey) key, amount);
            });
            if ((items == null && !itemAmounts.isEmpty()) || (fluids == null && !fluidAmounts.isEmpty())) {
                return UNAVAILABLE;
            }
            var itemStorage = items == null ? null : new SlotBatchLayout(ItemBatchLayout.slots(items), itemAmounts);
            if (fluids == null) return itemStorage;
            MachineInputStorage fluidStorage = fluidInventory == null
                    ? new FluidBatchLayout(fluids, fluidAmounts)
                    : new SlotBatchLayout(SlotBatchLayout.genericSlots(fluidInventory), fluidAmounts);
            return itemStorage == null ? fluidStorage : new Separate(itemStorage, fluidStorage);
        }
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
        public Dispatch plan(long copies, BooleanSupplier targetPresent) {
            var itemPlan = items.plan(copies, targetPresent);
            if (itemPlan == Dispatch.REJECTED) return Dispatch.REJECTED;
            var fluidPlan = fluids.plan(copies, targetPresent);
            if (fluidPlan == Dispatch.REJECTED) return Dispatch.REJECTED;
            return remainder -> {
                itemPlan.commit(remainder);
                fluidPlan.commit(remainder);
            };
        }
    }
}
