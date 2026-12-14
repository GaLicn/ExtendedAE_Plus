package com.extendedae_plus.compat;

import appeng.api.networking.crafting.ICraftingPlan;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 保留 NeoECO 规划结果绑定在原生合成计划上的诊断及执行数据。 */
public final class NeoECOAECompat {
    private NeoECOAECompat() {}

    private static final ClassValue<@Nullable Method> DIAGNOSTICS = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> planClass) {
            try {
                return planClass.getMethod("neoecoae$getPlanningResult");
            } catch (NoSuchMethodException ignored) {
                return null;
            }
        }
    };

    public static boolean hasPlanDiagnostics(ICraftingPlan plan) {
        var getter = DIAGNOSTICS.get(plan.getClass());
        if (getter == null) return false;
        try {
            return getter.invoke(plan) != null;
        } catch (IllegalAccessException | InvocationTargetException failure) {
            throw new IllegalStateException("无法读取 NeoECO 合成计划", failure);
        }
    }
}
