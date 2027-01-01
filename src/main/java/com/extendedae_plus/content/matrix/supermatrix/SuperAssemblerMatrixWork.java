package com.extendedae_plus.content.matrix.supermatrix;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 由接收订单的方块实体负责保存，集群重建时继续处理其已有任务。 */
final class SuperAssemblerMatrixWork {

    private final Map<BatchKey, Long> batchQueue = new LinkedHashMap<>();
    private final List<Task> fallbackThreads = new ArrayList<>();
    private final Object2LongLinkedOpenHashMap<AEKey> outputBuffer = new Object2LongLinkedOpenHashMap<>();
    private @Nullable Task activeBatch;
    private long fallbackExecutions;

    void enqueueBatch(AEItemKey definition, GenericStack product, long amount) {
        this.batchQueue.merge(new BatchKey(definition, product), amount, Long::sum);
    }

    void enqueueFallback(List<GenericStack> products, long amount, int available) {
        var task = new Task(products, amount, 0, 0);
        this.startFallbackThread(task, available);
        this.fallbackThreads.add(task);
    }

    boolean hasWork() {
        return this.activeBatch != null || !this.batchQueue.isEmpty()
                || !this.fallbackThreads.isEmpty() || !this.outputBuffer.isEmpty();
    }

    long runningExecutions() {
        return this.fallbackExecutions + (this.activeBatch == null ? 0 : this.activeBatch.running);
    }

    long queuedBatchExecutions(long limit) {
        if (this.activeBatch != null) {
            return 0;
        }
        long result = 0;
        for (long count : this.batchQueue.values()) {
            result += Math.min(count, limit - result);
            if (result == limit) {
                break;
            }
        }
        return result;
    }

    boolean tick(SuperAssemblerMatrixCluster cluster, SuperAssemblerMatrixBlockEntity core, int elapsed) {
        boolean changed = this.flushOutputBuffer(core);
        int craftTicks = cluster.getStats().singleCraftTicks();
        if (this.activeBatch == null && !this.batchQueue.isEmpty()) {
            int available = cluster.getAvailableExecutions();
            if (available > 0) {
                var iterator = this.batchQueue.entrySet().iterator();
                var batch = iterator.next();
                long count = Math.min(batch.getValue(), available);
                this.activeBatch = new Task(List.of(batch.getKey().product()), 0, count, 0);
                if (count == batch.getValue()) {
                    iterator.remove();
                } else {
                    batch.setValue(batch.getValue() - count);
                }
                cluster.rememberConcurrentExecutions();
            }
        }
        if (this.activeBatch != null) {
            changed = true;
            if (advance(this.activeBatch, elapsed, craftTicks)) {
                this.finish(this.activeBatch);
                this.activeBatch = null;
            }
        }

        for (var iterator = this.fallbackThreads.iterator(); iterator.hasNext();) {
            var task = iterator.next();
            if (task.running == 0) {
                this.startFallbackThread(task, cluster.getAvailableExecutions());
                if (task.running == 0) {
                    continue;
                }
            }
            changed = true;
            if (advance(task, elapsed, craftTicks)) {
                this.finish(task);
                this.fallbackExecutions -= task.running;
                task.running = 0;
                task.progress = 0;
                if (task.pending == 0) {
                    iterator.remove();
                }
            }
        }
        return changed;
    }

    private static boolean advance(Task task, int elapsed, int craftTicks) {
        task.progress = (int) Math.min(craftTicks, (long) task.progress + Math.max(1, elapsed));
        return task.progress >= craftTicks;
    }

    private void startFallbackThread(Task task, int available) {
        task.running = Math.min(task.pending, available);
        task.pending -= task.running;
        this.fallbackExecutions += task.running;
    }

    private void finish(Task task) {
        for (var product : task.products) {
            this.outputBuffer.addTo(product.what(), product.amount() * task.running);
        }
    }

    private boolean flushOutputBuffer(SuperAssemblerMatrixBlockEntity core) {
        boolean changed = false;
        for (var iterator = this.outputBuffer.object2LongEntrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            long inserted = core.insertToNetwork(entry.getKey(), entry.getLongValue());
            if (inserted > 0) {
                changed = true;
                long remaining = entry.getLongValue() - inserted;
                if (remaining <= 0) {
                    iterator.remove();
                } else {
                    entry.setValue(remaining);
                }
            }
        }
        return changed;
    }

    void addDrops(Level level, BlockPos pos, List<ItemStack> drops) {
        // 拆除负责保存任务的部件时，按已接收的订单量返还产物和配方返还物。
        for (var batch : this.batchQueue.entrySet()) {
            var product = batch.getKey().product();
            product.what().addDrops(product.amount() * batch.getValue(), drops, level, pos);
        }
        if (this.activeBatch != null) {
            this.activeBatch.addDrops(level, pos, drops);
        }
        for (var task : this.fallbackThreads) {
            task.addDrops(level, pos, drops);
        }
        for (var entry : this.outputBuffer.object2LongEntrySet()) {
            entry.getKey().addDrops(entry.getLongValue(), drops, level, pos);
        }
    }

    CompoundTag save(Provider registries) {
        var tag = new CompoundTag();
        var queued = new ListTag();
        for (var batch : this.batchQueue.entrySet()) {
            var entry = GenericStack.writeTag(registries, batch.getKey().product());
            entry.put("pattern", batch.getKey().definition().toTagGeneric(registries));
            entry.putLong("pending", batch.getValue());
            queued.add(entry);
        }
        tag.put("queued", queued);
        if (this.activeBatch != null) {
            tag.put("active", this.activeBatch.save(registries));
        }
        var fallback = new ListTag();
        for (var task : this.fallbackThreads) {
            fallback.add(task.save(registries));
        }
        tag.put("fallback", fallback);

        var output = new ListTag();
        for (var entry : this.outputBuffer.object2LongEntrySet()) {
            output.add(GenericStack.writeTag(registries, new GenericStack(entry.getKey(), entry.getLongValue())));
        }
        tag.put("output", output);
        return tag;
    }

    static SuperAssemblerMatrixWork load(CompoundTag tag, Provider registries) {
        var work = new SuperAssemblerMatrixWork();
        for (var element : tag.getList("queued", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) element;
            var product = GenericStack.readTag(registries, entry);
            long pending = entry.getLong("pending");
            if (product != null && product.amount() > 0 && pending > 0
                    && AEKey.fromTagGeneric(registries, entry.getCompound("pattern")) instanceof AEItemKey definition) {
                work.enqueueBatch(definition, product, pending);
            }
        }
        work.activeBatch = Task.load(tag.getCompound("active"), registries);
        for (var element : tag.getList("fallback", Tag.TAG_COMPOUND)) {
            var task = Task.load((CompoundTag) element, registries);
            if (task != null) {
                work.fallbackThreads.add(task);
                work.fallbackExecutions += task.running;
            }
        }
        for (var product : readProducts(tag, "output", registries)) {
            work.outputBuffer.addTo(product.what(), product.amount());
        }
        return work;
    }

    private static List<GenericStack> readProducts(CompoundTag tag, String name, Provider registries) {
        var products = new ArrayList<GenericStack>();
        for (var element : tag.getList(name, Tag.TAG_COMPOUND)) {
            var product = GenericStack.readTag(registries, (CompoundTag) element);
            if (product != null && product.amount() > 0) {
                products.add(product);
            }
        }
        return products;
    }

    private record BatchKey(AEItemKey definition, GenericStack product) {
    }

    private static final class Task {
        private final List<GenericStack> products;
        private long pending;
        private long running;
        private int progress;

        private Task(List<GenericStack> products, long pending, long running, int progress) {
            this.products = products;
            this.pending = pending;
            this.running = running;
            this.progress = progress;
        }

        private CompoundTag save(Provider registries) {
            var tag = new CompoundTag();
            var entries = new ListTag();
            for (var product : this.products) {
                entries.add(GenericStack.writeTag(registries, product));
            }
            tag.put("products", entries);
            tag.putLong("pending", this.pending);
            tag.putLong("running", this.running);
            tag.putInt("progress", this.progress);
            return tag;
        }

        private static @Nullable Task load(CompoundTag tag, Provider registries) {
            var products = readProducts(tag, "products", registries);
            long pending = Math.max(0, tag.getLong("pending"));
            long running = Math.max(0, tag.getLong("running"));
            return products.isEmpty() || pending == 0 && running == 0 ? null
                    : new Task(products, pending, running, Math.max(0, tag.getInt("progress")));
        }

        private void addDrops(Level level, BlockPos pos, List<ItemStack> drops) {
            for (var product : this.products) {
                product.what().addDrops(product.amount() * (this.pending + this.running), drops, level, pos);
            }
        }
    }
}
