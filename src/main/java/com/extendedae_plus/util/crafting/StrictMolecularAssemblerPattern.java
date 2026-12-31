package com.extendedae_plus.util.crafting;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import com.extendedae_plus.api.smartDoubling.ISmartDoublingAwarePattern;
import com.google.common.base.Suppliers;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 装配矩阵按编码首选输入匹配，返还同种工具的配方允许使用仅耐久不同的工具。
 */
public final class StrictMolecularAssemblerPattern implements IMolecularAssemblerSupportedPattern, ISmartDoublingAwarePattern {

    private static final int DEFAULT_SUPER_MATRIX_BATCH_SIZE = 1024;

    private final IMolecularAssemblerSupportedPattern delegate;
    private final StrictInput[] strictInputs;
    private final Map<Integer, AEItemKey> strictSlotInputs;
    /** 首次查询时才计算：供应者补查每次都会临时包装样板，不必为它跑配方返还计算。 */
    private @Nullable Boolean sequentialCrafting;
    private boolean allowScaling = true;
    private int multiplierLimit;

    private StrictMolecularAssemblerPattern(IMolecularAssemblerSupportedPattern delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.strictInputs = this.buildStrictInputs(delegate.getInputs());
        this.strictSlotInputs = this.probeStrictSlotInputs();
    }

    public static IMolecularAssemblerSupportedPattern wrap(IMolecularAssemblerSupportedPattern pattern) {
        return pattern instanceof StrictMolecularAssemblerPattern ? pattern : new StrictMolecularAssemblerPattern(pattern);
    }

    @Override
    public AEItemKey getDefinition() {
        return this.delegate.getDefinition();
    }

    @Override
    public IInput[] getInputs() {
        return this.strictInputs;
    }

    @Override
    public GenericStack[] getOutputs() {
        return this.delegate.getOutputs();
    }

    @Override
    public boolean supportsPushInputsToExternalInventory() {
        return this.delegate.supportsPushInputsToExternalInventory();
    }

    @Override
    public void pushInputsToExternalInventory(KeyCounter[] inputHolder, PatternInputSink inputSink) {
        this.delegate.pushInputsToExternalInventory(inputHolder, inputSink);
    }

    @Override
    public ItemStack assemble(Container container, Level level) {
        return this.delegate.assemble(container, level);
    }

    @Override
    public boolean isItemValid(int slot, AEItemKey key, Level level) {
        var expected = this.strictSlotInputs.get(slot);
        if (expected == null || key == null || expected.getItem() != key.getItem()) {
            return false;
        }
        if (expected.equals(key)) {
            return true;
        }
        for (var input : this.strictInputs) {
            if (input.slot == slot && input.matchesReusableTool(key)) {
                return this.delegate.isItemValid(slot, key, level);
            }
        }
        return false;
    }

    @Override
    public boolean isSlotEnabled(int slot) {
        return this.delegate.isSlotEnabled(slot);
    }

    @Override
    public void fillCraftingGrid(KeyCounter[] table, CraftingGridAccessor gridAccessor) {
        this.delegate.fillCraftingGrid(table, gridAccessor);
    }

    @Override
    public boolean eap$allowScaling() {
        if (this.sequentialCrafting == null) {
            this.sequentialCrafting = this.detectSequentialCrafting();
        }
        return this.allowScaling && !this.sequentialCrafting;
    }

    /** 返回可独立复用的单格工具位置，多个格位共享同一压缩输入时保留逐份发配。 */
    public int getReusableToolSlot(AEItemKey returned) {
        if (this.allowScaling) {
            for (var input : this.strictInputs) {
                if (input.matchesReusableTool(returned)) {
                    return input.slot;
                }
            }
        }
        return -1;
    }

    public boolean hasReusableToolInput() {
        if (!this.allowScaling) return false;
        for (var input : this.strictInputs) {
            if (input.reusableTool.get() != null) return true;
        }
        return false;
    }

    @Override
    public void eap$setAllowScaling(boolean allow) {
        this.allowScaling = allow;
    }

    @Override
    public int eap$getMultiplierLimit() {
        return this.multiplierLimit > 0 ? this.multiplierLimit : DEFAULT_SUPER_MATRIX_BATCH_SIZE;
    }

    /** 耐久工具的默认批量由 CPU 和矩阵可用并行数决定，显式倍率限制仍然生效。 */
    public int getToolBatchLimit() {
        return this.multiplierLimit > 0 ? this.multiplierLimit : Integer.MAX_VALUE;
    }

    @Override
    public void eap$setMultiplierLimit(int limit) {
        this.multiplierLimit = limit;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingContainer container) {
        return this.delegate.getRemainingItems(container);
    }

    @Override
    public int hashCode() {
        return this.delegate.hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj instanceof StrictMolecularAssemblerPattern other) {
            return this.delegate.equals(other.delegate);
        }
        if (obj instanceof IPatternDetails otherPattern) {
            return this.getDefinition().equals(otherPattern.getDefinition());
        }
        return false;
    }

    @Override
    public String toString() {
        return "Strict[" + this.delegate + "]";
    }

    private StrictInput[] buildStrictInputs(IInput[] originalInputs) {
        var wrapped = new StrictInput[originalInputs.length];
        for (int i = 0; i < originalInputs.length; i++) {
            wrapped[i] = new StrictInput(originalInputs[i]);
        }
        return wrapped;
    }

    private Map<Integer, AEItemKey> probeStrictSlotInputs() {
        var slots = new HashMap<Integer, AEItemKey>();
        var probe = new KeyCounter[this.strictInputs.length];
        for (int i = 0; i < this.strictInputs.length; i++) {
            probe[i] = new KeyCounter();
            var possibleInputs = this.strictInputs[i].getPossibleInputs();
            if (possibleInputs.length == 0 || !(possibleInputs[0].what() instanceof AEItemKey itemKey)) {
                continue;
            }
            probe[i].add(itemKey, this.strictInputs[i].getMultiplier());
        }

        this.delegate.fillCraftingGrid(probe, (slot, stack) -> {
            var stackKey = AEItemKey.of(stack);
            if (stackKey != null) {
                slots.put(slot, stackKey);
                for (var input : this.strictInputs) {
                    if (input.isPrimary(stackKey)) {
                        input.slot = slot;
                        input.slotCount++;
                    }
                }
            }
        });
        return slots;
    }

    /**
     * 与 AE2 CraftingTreeProcess.updateLimitQty 同一口径：输入带返还物或输出即输入时，
     * 计划逐次模拟并复用同一份材料，批量发配会一次要求多份而永远凑不齐。
     */
    private boolean detectSequentialCrafting() {
        for (var input : this.strictInputs) {
            var possibleInputs = input.getPossibleInputs();
            if (possibleInputs.length == 0) {
                continue;
            }
            var primaryInput = possibleInputs[0];
            if (input.getRemainingKey(primaryInput.what()) != null) {
                return true;
            }
            for (var output : this.delegate.getOutputs()) {
                if (output != null && output.what().matches(primaryInput)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final class StrictInput implements IInput {
        private final IInput delegate;
        private final GenericStack[] primaryOnly;
        private final Supplier<@Nullable CompoundTag> reusableTool = Suppliers.memoize(this::getReusableToolTemplate);
        private int slot = -1;
        private int slotCount;

        private StrictInput(IInput delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            var possibleInputs = delegate.getPossibleInputs();
            if (possibleInputs.length == 0) {
                this.primaryOnly = possibleInputs;
            } else {
                this.primaryOnly = new GenericStack[] { possibleInputs[0] };
            }
        }

        @Override
        public GenericStack[] getPossibleInputs() {
            return this.primaryOnly;
        }

        @Override
        public long getMultiplier() {
            return this.delegate.getMultiplier();
        }

        @Override
        public boolean isValid(AEKey input, Level level) {
            return this.isPrimary(input)
                    || input instanceof AEItemKey candidate && this.matchesReusableTool(candidate)
                            && this.delegate.isValid(candidate, level);
        }

        private boolean isPrimary(AEKey input) {
            return this.primaryOnly.length > 0 && this.primaryOnly[0].what().equals(input);
        }

        private @Nullable CompoundTag getReusableToolTemplate() {
            if (this.slotCount != 1 || this.getMultiplier() != 1 || !(this.primaryOnly[0].what() instanceof AEItemKey primary)) {
                return null;
            }
            var stack = primary.toStack();
            if (!stack.isDamageableItem() || !(this.delegate.getRemainingKey(primary) instanceof AEItemKey remainder)
                    || remainder.getItem() != primary.getItem()) {
                return null;
            }
            return keyWithoutDamage(primary);
        }

        private static CompoundTag keyWithoutDamage(AEItemKey key) {
            var serialized = key.toTag();
            var tag = serialized.getCompound("tag");
            tag.remove(ItemStack.TAG_DAMAGE);
            if (tag.isEmpty()) {
                serialized.remove("tag");
            }
            return serialized;
        }

        private boolean matchesReusableTool(AEItemKey candidate) {
            if (this.slotCount != 1 || !(this.primaryOnly[0].what() instanceof AEItemKey primary)
                    || primary.getItem() != candidate.getItem()) {
                return false;
            }
            var template = this.reusableTool.get();
            if (template == null) {
                return false;
            }
            var stack = candidate.toStack();
            if (!stack.isDamageableItem()) {
                return false;
            }
            return template.equals(keyWithoutDamage(candidate));
        }

        @Override
        public @Nullable AEKey getRemainingKey(AEKey template) {
            return this.delegate.getRemainingKey(template);
        }
    }
}
