package com.extendedae_plus.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEItemKey;
import appeng.menu.AEBaseMenu;
import appeng.menu.me.items.PatternEncodingTermMenu;
import cn.dancingsnow.neoecoae.api.ECOPatternInsertion;
import cn.dancingsnow.neoecoae.api.ECOPatternInsertionResult;
import cn.dancingsnow.neoecoae.api.ECOPreparedPattern;
import cn.dancingsnow.neoecoae.api.IECOPatternStorageService;
import cn.dancingsnow.neoecoae.api.me.diagnostics.ECOCraftingPlanDiagnostics;
import com.extendedae_plus.mixin.ae2.accessor.PatternEncodingTermMenuAccessor;
import com.extendedae_plus.util.ModCheckUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.WeakHashMap;

import static com.extendedae_plus.util.ExtendedAELogger.LOGGER;

/**
 * NeoECOAE 样板上传兼容层。
 *
 * <p>NeoECOAE 属于可选模组，ECO 专有调用分别收敛在内部桥接类
 * {@code NeoECOBridge} 与 {@code PlanDiagnostics} 中，仅在对应集成启用时解析相关类型，
 * 从而避免模组缺失时出现类加载失败。</p>
 */
public final class NeoECOAECompat {

    /** ECO 侧插入调用的归一化结果，用于隔离模组专有枚举。 */
    public enum UploadOutcome {
        /** 模组未加载，无法执行上传。 */
        UNAVAILABLE,
        /** 样板已写入 ECO 合成系统。 */
        INSERTED,
        /** ECO 合成系统中已存在等价样板，无需重复写入。 */
        ALREADY_PRESENT,
        /** ECO 侧目标已满。 */
        NO_SPACE,
        /** 样板类型不被 ECO 合成系统接受。 */
        INCOMPATIBLE,
        /** 当前网络中没有可写入的 ECO 目标。 */
        NO_TARGET,
        /** 插入结果无法确认，本次不得继续向其他目标写入。 */
        UNCERTAIN
    }

    private record UploadReport(UploadOutcome outcome, boolean consumed, ItemStack replacement) {
    }

    private static volatile boolean uploadDisabled;
    private static volatile boolean diagnosticsDisabled;
    private static final Map<PatternEncodingTermMenu, ItemStack> PENDING_UPLOADS = new WeakHashMap<>();

    private NeoECOAECompat() {
    }

    /**
     * 返回 NeoECOAE 是否已加载且具备可上报源样板处理方式的上传接口。
     *
     * <p>判定交给 {@link ModCheckUtils}，避免在类初始化阶段缓存结果而受模组列表
     * 尚未就绪的影响。接口不可用时只停用 ECO 上传，不影响模组的其他功能。</p>
     */
    public static boolean isAvailable() {
        if (!ModCheckUtils.isECOLoading() || uploadDisabled) {
            return false;
        }
        try {
            return NeoECOBridge.isSupported();
        } catch (LinkageError failure) {
            disableUpload(failure);
            return false;
        }
    }

    /**
     * 阻止未确认结果的源样板再次进入自动上传流程。
     *
     * <p>上传异常可能导致接口停用，但对应样板仍处于结果不确定状态；
     * 此查询不依赖 NeoECOAE 类型或接口可用性。</p>
     */
    public static boolean isUploadPending(PatternEncodingTermMenu menu) {
        synchronized (PENDING_UPLOADS) {
            ItemStack pending = PENDING_UPLOADS.get(menu);
            if (pending == null) return false;
            var slot = ((PatternEncodingTermMenuAccessor) (Object) menu).eap$getEncodedPatternSlot();
            ItemStack current = slot == null ? ItemStack.EMPTY : slot.getItem();
            if (!current.isEmpty() && current.getCount() == pending.getCount()
                    && ItemStack.isSameItemSameComponents(current, pending)) return true;
            PENDING_UPLOADS.remove(menu);
            return false;
        }
    }

    /** 保留带有 ECO 规划信息的原始计划及其执行合同。 */
    public static boolean hasPlanDiagnostics(ICraftingPlan plan) {
        if (diagnosticsDisabled) {
            return true;
        }
        try {
            return PlanDiagnostics.hasResult(plan);
        } catch (LinkageError failure) {
            diagnosticsDisabled = true;
            LOGGER.warn("NeoECOAE 合成计划诊断接口不可用，将保留原始合成计划", failure);
            return true;
        }
    }

    /**
     * 判断结果是否表示样板已进入 ECO 合成系统。
     *
     * <p>{@link UploadOutcome#ALREADY_PRESENT} 同样计为已满足：样板已存在于 ECO 合成系统，
     * 调用方不应再回退到其他目标重复写入。</p>
     */
    public static boolean isAccepted(UploadOutcome outcome) {
        return outcome == UploadOutcome.INSERTED || outcome == UploadOutcome.ALREADY_PRESENT;
    }

    /**
     * 将图样编码终端已编码槽位中的样板上传到 ECO 合成系统。
     *
     * <p>按上游上报区分实物转移和容器吸收；重复样板与容器吸收的样板按上游替换物返还。</p>
     *
     * @param player 服务器玩家
     * @param menu   图样编码终端菜单
     * @return 归一化后的上传结果
     */
    public static UploadOutcome tryUploadFromEncodingMenu(ServerPlayer player, PatternEncodingTermMenu menu) {
        if (player == null || menu == null) {
            return UploadOutcome.UNAVAILABLE;
        }
        if (isUploadPending(menu)) return UploadOutcome.UNCERTAIN;
        if (!isAvailable()) return UploadOutcome.UNAVAILABLE;

        var encodedSlot = ((PatternEncodingTermMenuAccessor) (Object) menu).eap$getEncodedPatternSlot();
        if (encodedSlot == null) {
            return UploadOutcome.UNAVAILABLE;
        }

        IGrid grid = resolveGrid(menu);
        if (grid == null) {
            return UploadOutcome.NO_TARGET;
        }
        var blankSlot = ((PatternEncodingTermMenuAccessor) (Object) menu).eap$getBlankPatternSlot();
        UploadOutcome outcome = upload(player, encodedSlot, blankSlot, grid);
        if (outcome == UploadOutcome.UNCERTAIN && !encodedSlot.getItem().isEmpty()) {
            synchronized (PENDING_UPLOADS) {
                PENDING_UPLOADS.put(menu, encodedSlot.getItem().copy());
            }
        }
        return outcome;
    }

    static UploadOutcome upload(ServerPlayer player, Slot encodedSlot, Slot blankSlot, IGrid grid) {
        ItemStack stack = encodedSlot.getItem();
        if (stack.isEmpty() || !PatternDetailsHelper.isEncodedPattern(stack)) {
            return UploadOutcome.INCOMPATIBLE;
        }
        IPatternDetails details = PatternDetailsHelper.decodePattern(stack, player.level());
        if (details == null) {
            return UploadOutcome.INCOMPATIBLE;
        }

        boolean inserted = false;
        while (!encodedSlot.getItem().isEmpty()) {
            ItemStack remaining = encodedSlot.getItem().copy();
            ItemStack single = remaining.copyWithCount(1);
            try {
                UploadReport report = NeoECOBridge.insert(grid, single, remaining, details);
                if (report.outcome() == UploadOutcome.INSERTED) {
                    if (report.consumed() && !returnReplacement(player, blankSlot, report.replacement(), 1)) {
                        LOGGER.warn("NeoECOAE 已吸收样板但提供的替换物数量不正确，保留编码槽内容");
                        return UploadOutcome.UNCERTAIN;
                    }
                    remaining.shrink(1);
                    encodedSlot.set(remaining);
                    inserted = true;
                } else if (report.outcome() == UploadOutcome.ALREADY_PRESENT) {
                    if (!returnReplacement(player, blankSlot, report.replacement(), remaining.getCount())) {
                        LOGGER.warn("NeoECOAE 重复样板的替换物数量不正确，保留编码槽内容");
                        return UploadOutcome.UNCERTAIN;
                    }
                    encodedSlot.set(ItemStack.EMPTY);
                    return inserted ? UploadOutcome.INSERTED : UploadOutcome.ALREADY_PRESENT;
                } else {
                    return inserted && report.outcome() != UploadOutcome.UNCERTAIN
                            ? UploadOutcome.INSERTED : report.outcome();
                }
            } catch (LinkageError | RuntimeException failure) {
                disableUpload(failure);
                return UploadOutcome.UNCERTAIN;
            }
        }
        return UploadOutcome.INSERTED;
    }

    private static boolean returnReplacement(ServerPlayer player, Slot blankSlot, ItemStack replacement, int expectedCount) {
        if (replacement == null || replacement.isEmpty() || replacement.getCount() != expectedCount) {
            return false;
        }
        ItemStack remaining = replacement.copy();
        if (blankSlot != null && blankSlot.mayPlace(remaining)) {
            remaining = blankSlot.safeInsert(remaining);
        }
        if (!remaining.isEmpty()) {
            player.getInventory().placeItemBackInInventory(remaining, false);
        }
        return true;
    }

    private static void disableUpload(Throwable failure) {
        if (!uploadDisabled) {
            uploadDisabled = true;
            LOGGER.warn("NeoECOAE 上传接口不可用或执行失败，已停用自动上传", failure);
        }
    }

    /**
     * 解析编码终端所属的 AE 网络。
     *
     * <p>1.21 的菜单不再直接暴露网络，需要经 {@link AEBaseMenu#getTarget()} 取得
     * {@link IActionHost} 后才能访问其可操作节点。</p>
     */
    private static IGrid resolveGrid(PatternEncodingTermMenu menu) {
        try {
            if (menu instanceof AEBaseMenu base) {
                Object target = base.getTarget();
                if (target instanceof IActionHost host && host.getActionableNode() != null) {
                    return host.getActionableNode().getGrid();
                }
            }
        } catch (Throwable ignored) {
            // 菜单目标尚未就绪时按无网络处理。
        }
        return null;
    }

    /**
     * ECO 专有调用桥接类。
     *
     * <p>本类直接引用 NeoECOAE 类型，仅在确认模组已加载后解析，并在执行上传前校验接口。</p>
     */
    private static final class NeoECOBridge {
        private static final boolean SUPPORTED = hasReportingApi();

        private NeoECOBridge() {
        }

        private static boolean hasReportingApi() {
            try {
                boolean supported = IECOPatternStorageService.class.isInterface()
                        && !ECOPatternInsertion.class.isInterface() && ECOPatternInsertionResult.class.isEnum()
                        && hasInstanceMethod(IECOPatternStorageService.class, "insertPreparedPatternReporting",
                                ECOPatternInsertion.class, ECOPreparedPattern.class)
                        && hasInstanceMethod(IECOPatternStorageService.class, "blankPatternReplacementFor",
                                ItemStack.class, ItemStack.class)
                        && hasInstanceMethod(ECOPatternInsertion.class, "result", ECOPatternInsertionResult.class)
                        && hasInstanceMethod(ECOPatternInsertion.class, "consumedSource", boolean.class)
                        && hasInstanceMethod(ECOPatternInsertion.class, "blankReplacement", ItemStack.class)
                        && ECOPreparedPattern.class.getConstructor(ItemStack.class, IPatternDetails.class, AEItemKey.class) != null;
                if (!supported) {
                    LOGGER.warn("NeoECOAE 样板上报接口的返回类型不兼容，已停用 ECO 自动上传");
                }
                return supported;
            } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
                LOGGER.warn("NeoECOAE 未提供兼容的样板上报接口，已停用 ECO 自动上传", unavailable);
                return false;
            }
        }

        private static boolean hasInstanceMethod(Class<?> owner, String name, Class<?> returnType, Class<?>... parameters)
                throws NoSuchMethodException {
            Method method = owner.getMethod(name, parameters);
            return !Modifier.isStatic(method.getModifiers()) && method.getReturnType() == returnType;
        }

        static boolean isSupported() {
            return SUPPORTED;
        }

        static UploadReport insert(IGrid grid, ItemStack pattern, ItemStack remaining, IPatternDetails details) {
            var service = grid.getService(IECOPatternStorageService.class);
            if (service == null) {
                return new UploadReport(UploadOutcome.NO_TARGET, false, ItemStack.EMPTY);
            }

            var prepared = new ECOPreparedPattern(pattern, details, AEItemKey.of(pattern));
            var insertion = service.insertPreparedPatternReporting(prepared);
            return switch (insertion.result().name()) {
                case "INSERTED" -> new UploadReport(UploadOutcome.INSERTED, insertion.consumedSource(),
                        insertion.blankReplacement());
                case "ALREADY_PRESENT" -> new UploadReport(UploadOutcome.ALREADY_PRESENT, true,
                        service.blankPatternReplacementFor(remaining));
                case "NO_SPACE" -> new UploadReport(UploadOutcome.NO_SPACE, false, ItemStack.EMPTY);
                case "INCOMPATIBLE" -> new UploadReport(UploadOutcome.INCOMPATIBLE, false, ItemStack.EMPTY);
                case "NO_TARGET" -> new UploadReport(UploadOutcome.NO_TARGET, false, ItemStack.EMPTY);
                default -> new UploadReport(UploadOutcome.UNCERTAIN, false, ItemStack.EMPTY);
            };
        }
    }

    private static final class PlanDiagnostics {
        private static final Method GET_RESULT = findGetter();

        private static Method findGetter() {
            try {
                // 各版本沿用接口和方法名，规划结果类型的包路径随版本变化。
                return ECOCraftingPlanDiagnostics.class.getMethod("neoecoae$getPlanningResult");
            } catch (NoSuchMethodException unavailable) {
                return null;
            }
        }

        static boolean hasResult(ICraftingPlan plan) {
            if (!(plan instanceof ECOCraftingPlanDiagnostics)) return false;
            if (GET_RESULT == null) return true;
            try {
                return GET_RESULT.invoke(plan) != null;
            } catch (ReflectiveOperationException unavailable) {
                return true;
            }
        }
    }
}
