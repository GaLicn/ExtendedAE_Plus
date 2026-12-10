package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEKey;
import com.extendedae_plus.util.smartDoubling.MachineInputStorage.ChemicalAccess;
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

/** 将 Applied Mekanistics 样板的化学品输入映射到目标面公开的化学品罐。 */
record MekanismBatchSlots(IChemicalHandler handler) implements SlotBatchLayout.Slots {
    static boolean isChemicalKey(AEKey key) {
        return key instanceof MekanismKey;
    }

    static @Nullable ChemicalAccess find(ServerLevel level, BlockPos pos, Direction face, @Nullable BlockEntity entity) {
        var handler = level.getCapability(Capabilities.CHEMICAL.block(), pos, face);
        // 通用库存适配器可能与物品及流体能力共用槽位，交由原生供应器处理。
        if (handler == null || handler instanceof GenericStackChemicalStorage) return null;
        return new ChemicalAccess(handler, new MekanismBatchSlots(handler), entity instanceof TileEntityDynamicValve);
    }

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
            var key = (MekanismKey) keys[i];
            if ((currentKey != null && !currentKey.equals(key)) || !handler.isValid(tank, key.withAmount(1))) continue;
            accepted[i] = SlotBatchLayout.probe(amount -> insert(tank, key, amount, true), Math.min(free, limits[i]));
        }
    }

    @Override
    public long insert(int tank, AEKey key, long amount, boolean simulate) {
        if (tank >= handler.getChemicalTanks()) return 0;
        var stack = ((MekanismKey) key).withAmount(amount);
        var rest = handler.insertChemical(tank, stack, Action.get(!simulate));
        return amount - Math.clamp(rest.getAmount(), 0, amount);
    }
}
