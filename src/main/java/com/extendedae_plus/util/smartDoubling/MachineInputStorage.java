package com.extendedae_plus.util.smartDoubling;

import appeng.capabilities.Capabilities;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.mixin.ae2.accessor.GenericStackFluidStorageAccessor;
import com.extendedae_plus.mixin.ae2.accessor.GenericStackItemStorageAccessor;
import com.extendedae_plus.util.smartDoubling.ProcessingBatchData.Materials;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Target;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout.Connection;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** 同一目标面上用于接收处理样板全部输入的库存。 */
interface MachineInputStorage {
    long maxCopies(long requested, boolean retainLayout);

    Dispatch plan(long copies, BooleanSupplier targetPresent);

    default Dispatch partialPlan(BooleanSupplier targetPresent) {
        return plan(1, targetPresent);
    }

    MachineInputStorage UNAVAILABLE = new MachineInputStorage() {
        @Override
        public long maxCopies(long requested, boolean retainLayout) {
            return 0;
        }

        @Override
        public Dispatch plan(long copies, BooleanSupplier targetPresent) {
            return Dispatch.REJECTED;
        }
    };

    static @Nullable Access find(Target target, Materials materials, Supplier<PatternProviderTarget> adapter) {
        var entity = target.entity();
        if (entity == null) return null;
        var face = target.face();
        // 供应器优先向 ME 存储写入。旁路能力的槽位无法代表该存储的容量或权限。
        if (entity.getCapability(Capabilities.STORAGE, face).isPresent()) return null;
        List<Connection> applied = List.of();
        var appliedInputs = materials.applied().keySet();
        if (!appliedInputs.isEmpty()) {
            // 附属的外部适配器可能将多种能力映射至同一通用库存，混合输入须由原生供应器处理。
            if (materials.amounts().size() > 1 && appliedInputs.stream().anyMatch(input -> !input.isChemical())
                    && entity.getCapability(Capabilities.GENERIC_INTERNAL_INV, face).isPresent()) return null;
            applied = new ArrayList<>(appliedInputs.size());
            for (var input : appliedInputs) {
                var connection = input.connect(target, adapter);
                if (connection == null) return null;
                applied.add(connection);
            }
        }
        var items = materials.items().isEmpty() ? null
                : entity.getCapability(ForgeCapabilities.ITEM_HANDLER, face).orElse(null);
        var fluids = materials.fluids().isEmpty() ? null
                : entity.getCapability(ForgeCapabilities.FLUID_HANDLER, face).orElse(null);
        return items == null && fluids == null && applied.isEmpty() ? null : new Access(items, fluids, applied);
    }

    record Access(@Nullable IItemHandler items, @Nullable IFluidHandler fluids, List<Connection> applied) {
        boolean sameHandlers(Access other) {
            if (items != other.items || fluids != other.fluids || applied.size() != other.applied.size()) return false;
            for (int i = 0; i < applied.size(); i++) {
                // 原生供应器可能重新创建外部适配器，新适配器须重新模拟输入。
                if (applied.get(i).handler() != other.applied.get(i).handler()) return false;
            }
            return true;
        }

        MachineInputStorage layout(Materials materials) {
            var storage = itemAndFluidLayout(materials);
            if (storage == UNAVAILABLE) return storage;
            int index = 0;
            boolean sharedTankUsed = fluids != null;
            for (var amounts : materials.applied().values()) {
                var connection = applied.get(index++);
                // 动态储罐的流体和各类化学品共用一个物理罐。
                if (connection.sharesFluidTank()) {
                    if (sharedTankUsed) return UNAVAILABLE;
                    sharedTankUsed = true;
                }
                var channel = new SlotBatchLayout(connection.slots(), amounts);
                storage = storage == null ? channel : new Separate(storage, channel);
            }
            return storage;
        }

        private @Nullable MachineInputStorage itemAndFluidLayout(Materials materials) {
            var fluidInventory = fluids != null && fluids.getClass() == GenericStackFluidStorage.class
                    ? ((GenericStackFluidStorageAccessor) fluids).eap$getInventory() : null;
            var itemInventory = items != null && items.getClass() == GenericStackItemStorage.class
                    ? ((GenericStackItemStorageAccessor) items).eap$getInventory() : null;
            if (fluidInventory != null && fluidInventory == itemInventory) {
                // AE2 可将同一库存同时暴露为物品栏与流体罐，每个底层槽只能分配一次。
                return new SlotBatchLayout(SlotBatchLayout.genericSlots(fluidInventory), materials.itemsAndFluids());
            }
            var itemAmounts = materials.items();
            var fluidAmounts = materials.fluids();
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

    record Separate(MachineInputStorage first, MachineInputStorage second) implements MachineInputStorage {
        @Override
        public long maxCopies(long requested, boolean retainLayout) {
            long copies = first.maxCopies(requested, retainLayout);
            return copies == 0 ? 0 : second.maxCopies(copies, retainLayout);
        }

        @Override
        public Dispatch plan(long copies, BooleanSupplier targetPresent) {
            var firstPlan = first.plan(copies, targetPresent);
            if (firstPlan == Dispatch.REJECTED) return Dispatch.REJECTED;
            var secondPlan = second.plan(copies, targetPresent);
            if (secondPlan == Dispatch.REJECTED) return Dispatch.REJECTED;
            return remainder -> {
                firstPlan.commit(remainder);
                secondPlan.commit(remainder);
            };
        }

        @Override
        public Dispatch partialPlan(BooleanSupplier targetPresent) {
            var firstPlan = first.partialPlan(targetPresent);
            if (firstPlan == Dispatch.REJECTED) return Dispatch.REJECTED;
            var secondPlan = second.partialPlan(targetPresent);
            if (secondPlan == Dispatch.REJECTED) return Dispatch.REJECTED;
            return remainder -> {
                firstPlan.commit(remainder);
                secondPlan.commit(remainder);
            };
        }
    }
}
