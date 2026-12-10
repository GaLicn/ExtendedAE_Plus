package com.extendedae_plus.util.smartDoubling;

import appeng.api.AECapabilities;
import appeng.api.behaviors.GenericInternalInventory;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import com.extendedae_plus.mixin.ae2.accessor.GenericStorageAccessor;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.smartDoubling.ProcessingBatchData.Materials;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;

/** 同一目标面上用于接收处理样板全部输入的库存。 */
interface MachineInputStorage {
    long maxCopies(long requested, boolean retainLayout);

    Dispatch plan(long copies, BooleanSupplier targetPresent);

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

    static @Nullable Access find(ServerLevel level, BlockPos target, Direction face, @Nullable BlockEntity entity,
            Materials materials) {
        // 供应器优先向 ME 存储写入。旁路能力的槽位无法代表该存储的容量或权限。
        if (level.getCapability(AECapabilities.ME_STORAGE, target, face) != null) return null;
        ChemicalAccess chemicals = null;
        if (!materials.chemicals().isEmpty()) {
            if (!ModCheckUtils.isAppMekLoading()) return null;
            chemicals = MekanismBatchSlots.find(level, target, face, entity);
            if (chemicals == null) return null;
        }
        var items = materials.items().isEmpty() ? null : level.getCapability(Capabilities.ItemHandler.BLOCK, target, face);
        var fluids = materials.fluids().isEmpty() ? null : level.getCapability(Capabilities.FluidHandler.BLOCK, target, face);
        return items == null && fluids == null && chemicals == null ? null : new Access(items, fluids, chemicals);
    }

    record ChemicalAccess(Object handler, SlotBatchLayout.Slots slots, boolean sharesFluidTank) {}

    record Access(@Nullable IItemHandler items, @Nullable IFluidHandler fluids, @Nullable ChemicalAccess chemicals) {
        boolean sameHandlers(Access other) {
            return items == other.items && fluids == other.fluids
                    && (chemicals == null ? other.chemicals == null
                    : other.chemicals != null && chemicals.handler == other.chemicals.handler);
        }

        MachineInputStorage layout(Materials materials) {
            // 动态储罐的两种能力共用一个物理罐，同时装入流体和化学品会违反储罐约束。
            if (chemicals != null && chemicals.sharesFluidTank && fluids != null) return UNAVAILABLE;
            var storage = itemAndFluidLayout(materials);
            if (chemicals == null || storage == UNAVAILABLE) return storage;
            var chemicalStorage = new SlotBatchLayout(chemicals.slots, materials.chemicals());
            return storage == null ? chemicalStorage : new Separate(storage, chemicalStorage);
        }

        private @Nullable MachineInputStorage itemAndFluidLayout(Materials materials) {
            var fluidInventory = backingInventory(fluids, GenericStackFluidStorage.class);
            if (fluidInventory != null && fluidInventory == backingInventory(items, GenericStackItemStorage.class)) {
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

    private static @Nullable GenericInternalInventory backingInventory(@Nullable Object handler, Class<?> adapter) {
        // 仅标准适配器逐槽委托给此库存。子类可能覆写输入权限或重定向写入。
        return handler != null && handler.getClass() == adapter
                ? ((GenericStorageAccessor) handler).eap$getInventory() : null;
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
    }
}
