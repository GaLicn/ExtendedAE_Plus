package com.extendedae_plus.compat;

import appeng.api.stacks.AEKey;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout.Connection;
import me.ramidzkh.mekae2.ae2.GenericStackChemicalStorage;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.Action;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.tile.multiblock.TileEntityDynamicValve;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/** 调用方确认 Mekanism 与 Applied Mekanistics 均已加载后，按目标面的化学品罐分配输入。 */
public final class AppliedMekanisticsBatchCompat {
    private AppliedMekanisticsBatchCompat() {}

    public static boolean isSupported(AEKey key) {
        return key instanceof MekanismKey;
    }

    public static boolean isExactChemicalKey(AEKey key) {
        return key.getClass() == MekanismKey.class;
    }

    public static @Nullable Connection find(ServerLevel level, BlockPos pos, Direction face,
            @Nullable BlockEntity entity) {
        var handler = level.getCapability(Capabilities.CHEMICAL.block(), pos, face);
        // 通用库存适配器可能与物品及流体能力共用槽位，交由原生供应器处理。
        if (handler == null || handler instanceof GenericStackChemicalStorage) return null;
        return new Connection(handler, new ChemicalSlots(handler), entity instanceof TileEntityDynamicValve);
    }

    private record ChemicalSlots(IChemicalHandler handler) implements SlotBatchLayout.Slots {
        @Override
        public int size() {
            return handler.getChemicalTanks();
        }

        @Override
        public void probeSlot(int tank, AEKey[] keys, long[] limits, long[] accepted) {
            var current = handler.getChemicalInTank(tank);
            long free = handler.getChemicalTankCapacity(tank) - current.getAmount();
            if (free <= 0) return;
            var currentKey = MekanismKey.of(current);
            for (int i = 0; i < keys.length; i++) {
                if (!(keys[i] instanceof MekanismKey key)) continue;
                if ((currentKey != null && !currentKey.equals(key))
                        || !handler.isValid(tank, key.withAmount(1))) continue;
                accepted[i] = SlotBatchLayout.probe(
                        amount -> insert(tank, key, amount, true), Math.min(free, limits[i]));
            }
        }

        @Override
        public long insert(int tank, AEKey key, long amount, boolean simulate) {
            if (tank >= handler.getChemicalTanks() || !(key instanceof MekanismKey mekanismKey)) return 0;
            var stack = mekanismKey.withAmount(amount);
            var rest = handler.insertChemical(tank, stack, Action.get(!simulate));
            return amount - Math.clamp(rest.getAmount(), 0, amount);
        }
    }
}
