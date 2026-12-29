package com.extendedae_plus.util;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import net.minecraft.server.TickTask;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/** 在供应器接受派发后，使用实际派发份数判断虚拟合成能否完成。 */
public final class VirtualCraftingHelper {
    private record Dispatch(ICraftingCPU cpu, IPatternDetails task, long copies) {}

    private static final ThreadLocal<Dispatch> CURRENT_DISPATCH = new ThreadLocal<>();

    private VirtualCraftingHelper() {}

    public static boolean withDispatch(ICraftingCPU cpu, IPatternDetails task, long copies, BooleanSupplier action) {
        var previous = CURRENT_DISPATCH.get();
        CURRENT_DISPATCH.set(new Dispatch(cpu, task, copies));
        try {
            return action.getAsBoolean();
        } finally {
            if (previous == null) CURRENT_DISPATCH.remove();
            else CURRENT_DISPATCH.set(previous);
        }
    }

    public static <T> boolean isFinalDispatch(Map<IPatternDetails, T> tasks, IPatternDetails pattern,
            ToLongFunction<T> remaining) {
        var dispatch = CURRENT_DISPATCH.get();
        var task = tasks.get(dispatch == null ? pattern : dispatch.task());
        long copies = dispatch == null ? 1 : dispatch.copies();
        if (task == null || remaining.applyAsLong(task) > copies) return false;

        for (var other : tasks.values()) {
            if (other != task && remaining.applyAsLong(other) > 0) return false;
        }
        return true;
    }

    public static void completeAfterDispatch(IManagedGridNode managedNode,
            Function<ICraftingCPU, @Nullable Runnable> completion) {
        var node = managedNode.getNode();
        if (node == null) return;
        var dispatch = CURRENT_DISPATCH.get();
        Runnable finish = null;
        if (dispatch != null) {
            finish = completion.apply(dispatch.cpu());
        } else {
            for (var cpu : node.getGrid().getCraftingService().getCpus()) {
                if (!cpu.isBusy()) continue;
                finish = completion.apply(cpu);
                if (finish != null) break;
            }
        }
        if (finish != null) {
            // CPU 在 pushPattern 返回后登记产物和剩余份数，完成回调须在其执行之后运行。
            var server = node.getLevel().getServer();
            server.tell(new TickTask(server.getTickCount(), finish));
        }
    }
}
