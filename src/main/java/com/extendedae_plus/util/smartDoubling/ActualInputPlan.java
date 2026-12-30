package com.extendedae_plus.util.smartDoubling;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 描述机器实际接收的输入及其批次语义。特殊输入由所属适配器负责处理。 */
public final class ActualInputPlan {
    private final Map<AEKey, Long> transported;
    private final Map<AEKey, Long> retained;
    private final Map<AEKey, Long> required;

    private ActualInputPlan(Map<AEKey, Long> transported, Map<AEKey, Long> retained,
            Map<AEKey, Long> required) {
        this.transported = validateAndCopy(transported, "transported");
        this.retained = validateAndCopy(retained, "retained");
        this.required = validateAndCopy(required, "required");
        ensureDisjoint(this.transported, this.retained, "transported", "retained");
        ensureDisjoint(this.transported, this.required, "transported", "required");
        ensureDisjoint(this.retained, this.required, "retained", "required");
    }

    public static ActualInputPlan of(Map<AEKey, Long> transported,
            Map<AEKey, Long> retained, Map<AEKey, Long> required) {
        return new ActualInputPlan(transported, retained, required);
    }

    public static ActualInputPlan transportOnly(Map<AEKey, Long> transported) {
        return new ActualInputPlan(transported, Map.of(), Map.of());
    }

    public Map<AEKey, Long> transported() {
        return transported;
    }

    public Map<AEKey, Long> retained() {
        return retained;
    }

    public Map<AEKey, Long> required() {
        return required;
    }

    public boolean isEmpty() {
        return transported.isEmpty() && retained.isEmpty() && required.isEmpty();
    }

    /** 存在性输入由适配器验证，CPU 预留量必须等于运输量与保留量之和。 */
    public boolean matchesHeld(KeyCounter[] held) {
        Map<AEKey, Long> remaining = new LinkedHashMap<>(transported);
        remaining.putAll(retained);
        for (var counter : held) {
            if (counter == null) return false;
            for (var entry : counter) {
                long amount = entry.getLongValue();
                long expected = remaining.getOrDefault(entry.getKey(), 0L);
                if (amount < 0 || amount > expected) return false;
                if (amount == expected) remaining.remove(entry.getKey());
                else remaining.put(entry.getKey(), expected - amount);
            }
        }
        return remaining.isEmpty();
    }

    private static Map<AEKey, Long> validateAndCopy(@Nullable Map<AEKey, Long> values, String name) {
        if (values == null || values.isEmpty()) return Map.of();
        Map<AEKey, Long> copy = new LinkedHashMap<>();
        for (var entry : values.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
                throw new IllegalArgumentException(name + " contains an invalid input amount");
            }
            copy.merge(entry.getKey(), entry.getValue(), Math::addExact);
        }
        return Collections.unmodifiableMap(copy);
    }

    private static void ensureDisjoint(Map<AEKey, Long> first, Map<AEKey, Long> second,
            String firstName, String secondName) {
        for (var key : first.keySet()) {
            if (second.containsKey(key)) {
                throw new IllegalArgumentException(firstName + " and " + secondName
                        + " contain the same input");
            }
        }
    }
}
