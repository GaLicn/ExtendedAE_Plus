package com.extendedae_plus.compat;

import appeng.api.stacks.AEKey;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout;
import com.extendedae_plus.util.smartDoubling.SlotBatchLayout.Connection;
import me.ramidzkh.mekae2.ae2.GenericStackChemicalStorage;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.Action;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.api.chemical.gas.GasStack;
import mekanism.api.chemical.infuse.InfusionStack;
import mekanism.api.chemical.pigment.PigmentStack;
import mekanism.api.chemical.slurry.SlurryStack;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.tile.multiblock.TileEntityDynamicValve;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import org.jetbrains.annotations.Nullable;

/** 调用方确认 Mekanism 与 Applied Mekanistics 均已加载后，按目标面的化学品罐分配输入。 */
public final class AppliedMekanisticsBatchCompat {
    private AppliedMekanisticsBatchCompat() {}

    public enum ChemicalForm {
        GAS,
        INFUSION,
        PIGMENT,
        SLURRY
    }

    public static @Nullable ChemicalForm getForm(AEKey key) {
        if (!(key instanceof MekanismKey chemical)) return null;
        return switch (chemical.getForm()) {
            case MekanismKey.GAS -> ChemicalForm.GAS;
            case MekanismKey.INFUSION -> ChemicalForm.INFUSION;
            case MekanismKey.PIGMENT -> ChemicalForm.PIGMENT;
            case MekanismKey.SLURRY -> ChemicalForm.SLURRY;
            default -> null;
        };
    }

    public static boolean isExactChemicalKey(AEKey key) {
        return key.getClass() == MekanismKey.class;
    }

    public static @Nullable Connection find(@Nullable BlockEntity entity, Direction face, ChemicalForm form) {
        if (entity == null) return null;
        boolean sharesFluidTank = entity instanceof TileEntityDynamicValve;
        return switch (form) {
            case GAS -> connect(entity, face, Capabilities.GAS_HANDLER, GasStack.class, sharesFluidTank);
            case INFUSION -> connect(entity, face, Capabilities.INFUSION_HANDLER, InfusionStack.class, sharesFluidTank);
            case PIGMENT -> connect(entity, face, Capabilities.PIGMENT_HANDLER, PigmentStack.class, sharesFluidTank);
            case SLURRY -> connect(entity, face, Capabilities.SLURRY_HANDLER, SlurryStack.class, sharesFluidTank);
        };
    }

    private static <C extends Chemical<C>, S extends ChemicalStack<C>, H extends IChemicalHandler<C, S>>
            @Nullable Connection connect(BlockEntity entity, Direction face, Capability<H> capability,
                    Class<S> stackType, boolean sharesFluidTank) {
        var handler = entity.getCapability(capability, face).orElse(null);
        // 通用库存适配器可能与物品及流体能力共用槽位，交由原生供应器处理。
        if (handler == null || handler instanceof GenericStackChemicalStorage<?, ?>) return null;
        return new Connection(handler, new ChemicalSlots<>(handler, stackType), sharesFluidTank);
    }

    private record ChemicalSlots<C extends Chemical<C>, S extends ChemicalStack<C>>(
            IChemicalHandler<C, S> handler, Class<S> stackType) implements SlotBatchLayout.Slots {
        @Override
        public int size() {
            return handler.getTanks();
        }

        @Override
        public void probeSlot(int tank, AEKey[] keys, long[] limits, long[] accepted) {
            var current = handler.getChemicalInTank(tank);
            long free = handler.getTankCapacity(tank) - current.getAmount();
            if (free <= 0) return;
            var currentKey = MekanismKey.of(current);
            for (int i = 0; i < keys.length; i++) {
                if (!(keys[i] instanceof MekanismKey key) || !stackType.isInstance(key.getStack())
                        || (currentKey != null && !currentKey.equals(key))
                        || !handler.isValid(tank, stackType.cast(key.withAmount(1)))) continue;
                accepted[i] = SlotBatchLayout.probe(
                        amount -> insert(tank, key, amount, true), Math.min(free, limits[i]));
            }
        }

        @Override
        public long insert(int tank, AEKey key, long amount, boolean simulate) {
            if (tank >= handler.getTanks() || !(key instanceof MekanismKey chemical)
                    || !stackType.isInstance(chemical.getStack())) return 0;
            var stack = stackType.cast(chemical.withAmount(amount));
            var rest = handler.insertChemical(tank, stack, Action.get(!simulate));
            return amount - Math.max(0, Math.min(amount, rest.getAmount()));
        }
    }
}
