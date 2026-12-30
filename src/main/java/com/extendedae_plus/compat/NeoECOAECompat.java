package com.extendedae_plus.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEItemKey;
import appeng.core.definitions.AEItems;
import appeng.menu.AEBaseMenu;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.PatternEncodingLogic;
import appeng.util.inv.AppEngInternalInventory;
import cn.dancingsnow.neoecoae.api.ECOPatternInsertion;
import cn.dancingsnow.neoecoae.api.ECOPatternInsertionResult;
import cn.dancingsnow.neoecoae.api.ECOPreparedPattern;
import cn.dancingsnow.neoecoae.api.IECOPatternStorageService;
import cn.dancingsnow.neoecoae.api.me.diagnostics.ECOCraftingPlanDiagnostics;
import com.extendedae_plus.mixin.ae2.accessor.PatternEncodingTermMenuAccessor;
import com.extendedae_plus.util.ModCheckUtils;
import com.extendedae_plus.util.uploadPattern.PatternUploadRefund;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.LoadingModList;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import static com.extendedae_plus.util.ExtendedAELogger.LOGGER;

/**
 * NeoECOAE 样板上传兼容层。
 *
 * <p>NeoECOAE 属于可选模组，ECO 专有调用分别收敛在内部桥接类
 * 上传桥接类与 {@code PlanDiagnostics} 中，仅在对应集成启用时解析相关类型，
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

    private record PendingUpload(ItemStack source, ItemStack snapshot) {
    }

    private static volatile boolean uploadDisabled;
    private static volatile boolean diagnosticsDisabled;
    private static final Map<InternalInventory, PendingUpload> PENDING_UPLOADS = new WeakHashMap<>();

    private NeoECOAECompat() {
    }

    /**
     * 返回 NeoECOAE 是否已加载且具备受支持的样板上传接口。
     *
     * <p>判定交给 {@link ModCheckUtils}，避免在类初始化阶段缓存结果而受模组列表
     * 尚未就绪的影响。接口不可用时只停用 ECO 上传，不影响模组的其他功能。</p>
     */
    public static boolean isAvailable() {
        if (!ModCheckUtils.isECOLoading() || uploadDisabled) {
            return false;
        }
        try {
            return LegacyNeoECOBridge.SUPPORTED || NeoECOBridge.isSupported();
        } catch (LinkageError failure) {
            disableUpload(failure);
            return false;
        }
    }

    /**
     * 检查编码槽是否仍保留上传结果待确认的源样板。
     *
     * <p>同一终端的所有菜单共用编码槽库存，结果未确认时保护其中的原样板。
     * 此查询无需访问 NeoECOAE 接口。</p>
     */
    public static boolean isUploadPending(PatternEncodingTermMenu menu) {
        var slot = ((PatternEncodingTermMenuAccessor) (Object) menu).eap$getEncodedPatternSlot();
        return slot != null && isUploadPending(slot.getInventory());
    }

    public static boolean isUploadPending(InternalInventory inventory) {
        synchronized (PENDING_UPLOADS) {
            var pending = PENDING_UPLOADS.get(inventory);
            if (pending == null) return false;
            ItemStack current = inventory.getStackInSlot(0);
            if (current == pending.source() && current.getCount() == pending.snapshot().getCount()
                    && ItemStack.isSameItemSameComponents(current, pending.snapshot())) return true;
            PENDING_UPLOADS.remove(inventory);
            return false;
        }
    }

    public static void restorePendingUpload(InternalInventory inventory, boolean pending) {
        var source = inventory.getStackInSlot(0);
        synchronized (PENDING_UPLOADS) {
            if (pending && PatternDetailsHelper.isEncodedPattern(source)) {
                PENDING_UPLOADS.put(inventory, new PendingUpload(source, source.copy()));
            } else {
                PENDING_UPLOADS.remove(inventory);
            }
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
        if (outcome == UploadOutcome.UNCERTAIN) {
            var inventory = encodedSlot.getInventory();
            restorePendingUpload(inventory, true);
            if (inventory instanceof AppEngInternalInventory internal && internal.getHost() instanceof PatternEncodingLogic logic) {
                logic.saveChanges();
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
            UploadReport report;
            try {
                report = LegacyNeoECOBridge.SUPPORTED ? LegacyNeoECOBridge.insert(grid, single, remaining)
                        : NeoECOBridge.insert(grid, single, remaining, details);
            } catch (LinkageError failure) {
                disableUpload(failure);
                return UploadOutcome.UNCERTAIN;
            } catch (RuntimeException failure) {
                LOGGER.warn("NeoECOAE 样板上传异常，保留当前源样板待确认", failure);
                return UploadOutcome.UNCERTAIN;
            }

            UploadOutcome outcome = report.outcome();
            if (!isAccepted(outcome)) {
                return inserted && outcome != UploadOutcome.UNCERTAIN ? UploadOutcome.INSERTED : outcome;
            }
            boolean duplicate = outcome == UploadOutcome.ALREADY_PRESENT;
            int accepted = duplicate ? remaining.getCount() : 1;
            if (duplicate || report.consumed()) {
                ItemStack replacement = report.replacement();
                if (replacement == null || replacement.isEmpty() || replacement.getCount() != accepted) {
                    LOGGER.warn("NeoECOAE 提供的替换物数量不正确，保留编码槽内容");
                    return UploadOutcome.UNCERTAIN;
                }
                try {
                    if (!PatternUploadRefund.settle(player, encodedSlot, blankSlot, remaining, replacement)) {
                        return UploadOutcome.UNCERTAIN;
                    }
                } catch (RuntimeException failure) {
                    LOGGER.warn("NeoECOAE 样板退款结算异常，保留当前源样板待确认", failure);
                    return UploadOutcome.UNCERTAIN;
                }
                if (accepted == remaining.getCount()) return inserted ? UploadOutcome.INSERTED : outcome;
            } else {
                remaining.shrink(accepted);
                encodedSlot.set(remaining);
            }
            inserted = true;
        }
        return UploadOutcome.INSERTED;
    }

    private static void disableUpload(Throwable failure) {
        if (!uploadDisabled) {
            uploadDisabled = true;
            LOGGER.warn("NeoECOAE 上传接口链接失败，已停用自动上传", failure);
        }
    }

    private static UploadOutcome insertionOutcome(String result) {
        return switch (result) {
            case "INSERTED" -> UploadOutcome.INSERTED;
            case "ALREADY_PRESENT" -> UploadOutcome.ALREADY_PRESENT;
            case "NO_SPACE" -> UploadOutcome.NO_SPACE;
            case "INCOMPATIBLE" -> UploadOutcome.INCOMPATIBLE;
            case "NO_TARGET" -> UploadOutcome.NO_TARGET;
            default -> UploadOutcome.UNCERTAIN;
        };
    }

    private static final class LegacyNeoECOBridge {
        private static final Set<String> SLOT_ONLY_VERSIONS = Set.of("21.2.0-beta1", "21.2.0-beta4");
        private static final boolean SUPPORTED = isSupported();

        private static boolean isSupported() {
            var modList = LoadingModList.get();
            return modList != null && modList.getMods().stream()
                    .anyMatch(mod -> ModCheckUtils.MODID_ECO.equals(mod.getModId())
                            && SLOT_ONLY_VERSIONS.contains(mod.getVersion().toString()));
        }

        static UploadReport insert(IGrid grid, ItemStack pattern, ItemStack remaining) {
            var service = grid.getService(IECOPatternStorageService.class);
            if (service == null) {
                return new UploadReport(UploadOutcome.NO_TARGET, false, ItemStack.EMPTY);
            }
            // 已核实的旧版只通过总线槽位接收样板，插入成功时发生实物转移。
            var result = service.getPatternStorage().insertPatternWithResult(pattern);
            var outcome = insertionOutcome(result.name());
            var replacement = outcome == UploadOutcome.ALREADY_PRESENT
                    ? AEItems.BLANK_PATTERN.stack(remaining.getCount()) : ItemStack.EMPTY;
            return new UploadReport(outcome, false, replacement);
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
            var outcome = insertionOutcome(insertion.result().name());
            return switch (outcome) {
                case INSERTED -> new UploadReport(outcome, insertion.consumedSource(),
                        insertion.blankReplacement());
                case ALREADY_PRESENT -> new UploadReport(outcome, true, service.blankPatternReplacementFor(remaining));
                default -> new UploadReport(outcome, false, ItemStack.EMPTY);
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
