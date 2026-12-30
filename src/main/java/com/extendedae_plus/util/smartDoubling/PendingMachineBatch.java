package com.extendedae_plus.util.smartDoubling;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.util.smartDoubling.ProcessingBatchData.Materials;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Dispatch;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Target;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** 以基础配方比例重试已经由供应器接管的余料。实际余料仍保存在原生待发队列。 */
public final class PendingMachineBatch {
    private static final String NBT_INPUTS = "eap_pending_batch_inputs";
    private final Materials inputs;
    private final Map<AEKey, Long> pending = new LinkedHashMap<>();
    private final Map<AEKey, Materials> singleMaterials = new HashMap<>();
    private List<GenericStack> lastQueue = List.of();
    private long complete;

    private PendingMachineBatch(Materials inputs) {
        this.inputs = inputs;
    }

    public static @Nullable PendingMachineBatch of(IPatternDetails pattern) {
        var inputs = ProviderBatchTargets.baseInputs(pattern);
        return inputs == null ? null : new PendingMachineBatch(inputs);
    }

    static @Nullable PendingMachineBatch ofTransported(Map<AEKey, Long> inputs) {
        return inputs.isEmpty() ? null : new PendingMachineBatch(Materials.of(inputs));
    }

    public boolean retry(BlockEntity provider, Direction side, List<GenericStack> queue,
            Supplier<PatternProviderTarget> adapter) {
        if (!(provider.getLevel() instanceof ServerLevel level)) return false;
        var target = Target.find(level, provider.getBlockPos().relative(side), side.getOpposite());
        if (target == null) return false;
        if (!lastQueue.equals(queue)) {
            pending.clear();
            for (var stack : queue) {
                pending.merge(stack.what(), stack.amount(), Math::addExact);
            }
            singleMaterials.keySet().retainAll(pending.keySet());
            rememberQueue(queue);
        }

        boolean changed = complete > 0 && send(target, inputs, complete, pending, adapter);
        if (!changed) {
            // 保留尚能组成完整配方的材料。已经部分入仓的配方可以先补齐差额，释放库存。
            for (var entry : pending.entrySet()) {
                var key = entry.getKey();
                long surplus = entry.getValue() - complete * inputs.amounts().getOrDefault(key, 0L);
                if (surplus > 0 && ProcessingBatchData.supports(key)) {
                    var material = singleMaterials.computeIfAbsent(key, type -> Materials.of(Map.of(type, 1L)));
                    changed |= send(target, material, surplus, pending, adapter);
                }
            }
        }
        if (changed) {
            queue.clear();
            pending.values().removeIf(amount -> amount <= 0);
            pending.forEach((key, amount) -> queue.add(new GenericStack(key, amount)));
            rememberQueue(queue);
        }
        return changed;
    }

    private void rememberQueue(List<GenericStack> queue) {
        long count = Long.MAX_VALUE;
        for (var input : inputs.amounts().entrySet()) {
            count = Math.min(count, pending.getOrDefault(input.getKey(), 0L) / input.getValue());
        }
        complete = count;
        // 按内容校验原生队列，覆盖外部修改但长度未变化的情况。
        lastQueue = List.copyOf(queue);
    }

    private static boolean send(Target target, Materials inputs, long requested, Map<AEKey, Long> pending,
            Supplier<PatternProviderTarget> adapter) {
        var access = target.access(inputs, adapter);
        if (access == null) return false;
        var layout = access.layout(inputs);
        long count = layout.maxCopies(requested, true);
        if (count == 0) return false;
        var currentAccess = target.access(inputs, adapter);
        if (currentAccess == null) return false;
        if (!currentAccess.sameHandlers(access)) layout = currentAccess.layout(inputs);
        var plan = layout.plan(count, target::isCurrent);
        if (plan == Dispatch.REJECTED) return false;

        Map<AEKey, Long> requestedAmounts = new LinkedHashMap<>();
        for (var entry : inputs.amounts().entrySet()) {
            requestedAmounts.put(entry.getKey(), Math.multiplyExact(entry.getValue(), count));
        }
        var result = ProviderBatchTargets.DispatchResult.execute(plan, requestedAmounts);
        boolean changed = false;
        for (var entry : inputs.amounts().entrySet()) {
            var key = entry.getKey();
            long inserted = result.accepted(key);
            if (inserted > 0) {
                pending.put(key, pending.get(key) - inserted);
                changed = true;
            }
        }
        return changed;
    }

    public void write(CompoundTag tag, HolderLookup.Provider registries) {
        var contents = new ListTag();
        inputs.amounts().forEach((key, amount) ->
                contents.add(GenericStack.writeTag(registries, new GenericStack(key, amount))));
        tag.put(NBT_INPUTS, contents);
    }

    public static @Nullable PendingMachineBatch read(CompoundTag tag, HolderLookup.Provider registries) {
        var list = tag.getList(NBT_INPUTS, Tag.TAG_COMPOUND);
        if (list.isEmpty()) return null;
        Map<AEKey, Long> inputs = new LinkedHashMap<>();
        for (int i = 0; i < list.size(); i++) {
            var stack = GenericStack.readTag(registries, list.getCompound(i));
            if (stack == null || stack.amount() <= 0
                    || !ProcessingBatchData.supports(stack.what())
                    || inputs.putIfAbsent(stack.what(), stack.amount()) != null) return null;
        }
        return new PendingMachineBatch(Materials.of(inputs));
    }
}
