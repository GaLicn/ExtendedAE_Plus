package com.extendedae_plus.util.smartDoubling;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.smartDoubling.ProviderBatchTargets.Target;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** 按 AE2 资源类型选择目标面的输入策略。 */
enum AppliedBatchInput {
    CHEMICAL("appmek", "chemical", ModCheckUtils::isAppMekLoading,
            (target, adapter) -> MekanismBatchSlots.find(target)),
    MANA("appbot", "mana"),
    SOURCE("arseng", "source"),
    FLUX("appflux", "flux", "fe"),
    AIR("appliedpneumatics", "air_type");

    private static final AppliedBatchInput[] INPUTS = values();

    private final ResourceLocation typeId;
    private final @Nullable ResourceLocation keyId;
    private final BooleanSupplier loaded;
    private final Connector connector;

    AppliedBatchInput(String mod, String type) {
        this(mod, type, null);
    }

    AppliedBatchInput(String mod, String type, @Nullable String key) {
        this(mod, type, key, () -> ModCheckUtils.isLoaded(mod),
                (target, adapter) -> ExternalSlots.connect(adapter.get()));
    }

    AppliedBatchInput(String mod, String type, BooleanSupplier loaded, Connector connector) {
        this(mod, type, null, loaded, connector);
    }

    AppliedBatchInput(String mod, String type, @Nullable String key, BooleanSupplier loaded, Connector connector) {
        this.typeId = ResourceLocation.fromNamespaceAndPath(mod, type);
        this.keyId = key == null ? null : ResourceLocation.fromNamespaceAndPath(mod, key);
        this.loaded = loaded;
        this.connector = connector;
    }

    static @Nullable AppliedBatchInput forKey(AEKey key) {
        var type = key.getType().getId();
        for (var input : INPUTS) {
            if (input.typeId.equals(type) && (input.keyId == null || input.keyId.equals(key.getId()))
                    && input.loaded.getAsBoolean()
                    && (input != CHEMICAL || MekanismBatchSlots.isChemicalKey(key))) {
                return input;
            }
        }
        return null;
    }

    @Nullable Connection connect(Target target, Supplier<PatternProviderTarget> adapter) {
        return loaded.getAsBoolean() ? connector.connect(target, adapter) : null;
    }

    record Connection(Object handler, SlotBatchLayout.Slots slots, boolean sharesFluidTank) {}

    private interface Connector {
        @Nullable Connection connect(Target target, Supplier<PatternProviderTarget> adapter);
    }

    /** 单一资源的缓冲区由附属注册的外部存储策略负责模拟和写入。 */
    private record ExternalSlots(PatternProviderTarget adapter) implements SlotBatchLayout.Slots {
        static @Nullable Connection connect(@Nullable PatternProviderTarget adapter) {
            return adapter == null ? null : new Connection(adapter, new ExternalSlots(adapter), false);
        }

        @Override
        public int size() {
            return 1;
        }

        @Override
        public void probeSlot(int slot, AEKey[] keys, long[] limits, long[] accepted) {
            for (int i = 0; i < keys.length; i++) {
                var key = keys[i];
                accepted[i] = SlotBatchLayout.probe(amount -> insert(slot, key, amount, true), limits[i]);
            }
        }

        @Override
        public long insert(int slot, AEKey key, long amount, boolean simulate) {
            return Math.clamp(adapter.insert(key, amount, Actionable.ofSimulate(simulate)), 0L, amount);
        }
    }
}
