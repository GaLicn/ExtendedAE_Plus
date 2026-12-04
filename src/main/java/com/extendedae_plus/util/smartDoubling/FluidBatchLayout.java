package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEFluidKey;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import net.neoforged.neoforge.fluids.FluidStack;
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
    private static final class Input {
        private final AEFluidKey key;
        private final long amount;
        private final FluidStack sample;
        private final BitSet tanks = new BitSet();
        private long free;
        private int smallest = Integer.MAX_VALUE;

        private Input(AEFluidKey key, long amount) {
            this.key = key;
            this.amount = amount;
            this.sample = key.toStack(1);
        }
    }

    private record Quote(long copies, List<Input> order, BitSet toPrime) {
        private static final Quote UNAVAILABLE = new Quote(0, List.of(), new BitSet());
    }

    @Override
    public long maxCopies(long requested, boolean retainLayout) {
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
            order.add(new Input(entry.getKey(), entry.getValue()));
        }
        if (!order.isEmpty()) inspectTanks(order);
        for (var input : order) {
            copies = Math.min(copies, Math.min(input.free, Integer.MAX_VALUE) / input.amount);
            if (copies == 0) return Quote.UNAVAILABLE;
            int accepted = SlotBatchLayout.probe(amount -> fill(input.key, amount, FluidAction.SIMULATE),
                    (int) (input.amount * copies));
            copies = Math.min(copies, accepted / input.amount);
            if (copies == 0) return Quote.UNAVAILABLE;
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

    private void inspectTanks(List<Input> inputs) {
        int tankCount = handler.getTanks();
        for (int tank = 0; tank < tankCount; tank++) {
            int capacity = handler.getTankCapacity(tank);
            // 处理器可能返回内部堆叠。读取后立即匹配流体与数据组件，仅保留罐号和容量。
            var current = handler.getFluidInTank(tank);
            int space = capacity - current.getAmount();
            if (space <= 0) continue;

            boolean empty = current.isEmpty();
            for (int i = 0; i < inputs.size(); i++) {
                var input = inputs.get(i);
                if (!empty && !input.key.matches(current)) continue;
                if (handler.isFluidValid(tank, input.sample)) {
                    input.tanks.set(tank);
                    input.free += space;
                    input.smallest = Math.min(input.smallest, space);
                }
                // 同种样板输入已合并，非空罐至多匹配一项材料。
                if (!empty) break;
            }
        }
    }

    private int fill(AEFluidKey key, int amount, FluidAction action) {
        return Math.clamp(handler.fill(key.toStack(amount), action), 0, amount);
    }
}
