package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEFluidKey;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** NeoForge 流体接口由机器自行选择目标罐。容量查询和实发均使用同一面的 fill。 */
record FluidBatchLayout(IFluidHandler handler, Map<AEFluidKey, Long> materials) implements MachineInputStorage {
    private record Input(AEFluidKey key, long amount, BitSet tanks, long free, int smallest) {}

    private record Quote(long copies, List<Input> order, BitSet toPrime) {
        private static final Quote UNAVAILABLE = new Quote(0, List.of(), new BitSet());
    }

    @Override
    public long maxCopies(long requested) {
        return quote(requested).copies;
    }

    @Override
    public Dispatch plan(long copies, BooleanSupplier targetPresent) {
        var quote = quote(copies);
        if (quote.copies < copies) return Dispatch.REJECTED;
        return remainder -> {
            // 仅争用同一空罐的流体需先注入 1 mB。独立过滤罐保留整笔写入，以满足机器的最低注入量。
            for (int i = quote.toPrime.nextSetBit(0); i >= 0; i = quote.toPrime.nextSetBit(i + 1)) {
                var input = quote.order.get(i);
                if (!targetPresent.getAsBoolean() || fill(input.key, 1, FluidAction.EXECUTE) == 0) {
                    remainder.accept(input.key, 1);
                }
            }
            for (int i = 0; i < quote.order.size(); i++) {
                var input = quote.order.get(i);
                int amount = Math.toIntExact(input.amount * copies) - (quote.toPrime.get(i) ? 1 : 0);
                if (amount > 0) {
                    int inserted = targetPresent.getAsBoolean() ? fill(input.key, amount, FluidAction.EXECUTE) : 0;
                    if (inserted < amount) remainder.accept(input.key, amount - inserted);
                }
            }
        };
    }

    private Quote quote(long requested) {
        long copies = requested;
        var order = new ArrayList<Input>(materials.size());
        for (var entry : materials.entrySet()) {
            var input = inspect(entry.getKey(), entry.getValue());
            copies = Math.min(copies, Math.min(input.free, Integer.MAX_VALUE) / input.amount);
            if (copies == 0) return Quote.UNAVAILABLE;
            int accepted = SlotBatchLayout.probe(amount -> fill(input.key, amount, FluidAction.SIMULATE),
                    (int) (input.amount * copies));
            copies = Math.min(copies, accepted / input.amount);
            if (copies == 0) return Quote.UNAVAILABLE;
            order.add(input);
        }
        order.sort(Comparator.comparingInt(input -> input.tanks.cardinality()));
        var toPrime = new BitSet(order.size());
        for (int i = 0; i < order.size(); i++) {
            var input = order.get(i);
            int earlier = 0;
            boolean contested = false;
            for (int j = 0; j < order.size(); j++) {
                if (i == j || !order.get(j).tanks.intersects(input.tanks)) continue;
                contested = true;
                if (j < i) earlier++;
            }
            if (!contested) continue;
            toPrime.set(i);
            // 每种前序流体至多占用一个候选罐。模拟接收全部余量可排除仅向部分罐写入的路由及单次限额。
            if (earlier >= input.tanks.cardinality() || input.free > Integer.MAX_VALUE
                    || fill(input.key, (int) input.free, FluidAction.SIMULATE) != input.free
                    || fill(input.key, 1, FluidAction.SIMULATE) != 1) return Quote.UNAVAILABLE;
            copies = Math.min(copies, input.smallest / input.amount);
            if (copies == 0) return Quote.UNAVAILABLE;
        }
        return new Quote(copies, order, toPrime);
    }

    private Input inspect(AEFluidKey key, long amount) {
        var tanks = new BitSet();
        long free = 0;
        int smallest = Integer.MAX_VALUE;
        var sample = key.toStack(1);
        for (int tank = 0; tank < handler.getTanks(); tank++) {
            var current = handler.getFluidInTank(tank);
            int space = handler.getTankCapacity(tank) - current.getAmount();
            if (space <= 0 || (!current.isEmpty() && !key.matches(current)) || !handler.isFluidValid(tank, sample)) continue;
            tanks.set(tank);
            free += space;
            smallest = Math.min(smallest, space);
        }
        return new Input(key, amount, tanks, free, smallest);
    }

    private int fill(AEFluidKey key, int amount, FluidAction action) {
        return Math.clamp(handler.fill(key.toStack(amount), action), 0, amount);
    }
}
