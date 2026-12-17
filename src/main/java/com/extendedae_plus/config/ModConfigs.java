package com.extendedae_plus.config;

import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;

public final class ModConfigs {
    // Common 配置
    public static final ModConfigSpec COMMON_SPEC;

    // Client 配置
    public static final ModConfigSpec CLIENT_SPEC;
    public static final ModConfigSpec.BooleanValue SHOW_ENCODER_PATTERN_PLAYER;
    public static final ModConfigSpec.BooleanValue BLACK_HOLE_MOON_PHASE_STYLES;
    public static final ModConfigSpec.BooleanValue PATTERN_TERMINAL_SHOW_SLOTS_DEFAULT;
    public static final ModConfigSpec.BooleanValue PATTERN_TERMINAL_MERGE_EMPTY_SLOTS_DEFAULT;
    public static final ModConfigSpec.BooleanValue JEI_NETWORK_OVERLAY_ENABLED;
    public static final ModConfigSpec.BooleanValue EXTENDED_PATTERN_PROVIDER_SHOW_SCALING_CONTROLS;
    // 样板自动上传属客户端偏好：由客户端决定并在编码动作时随包上报，服务端据此执行。
    public static final ModConfigSpec.BooleanValue ECO_AUTO_UPLOAD_ENABLE;
    public static final ModConfigSpec.EnumValue<PatternUploadPriority> PATTERN_AUTO_UPLOAD_PRIORITY;
    public static final ModConfigSpec.BooleanValue UNIQUE_PROVIDER_AUTO_UPLOAD_ENABLE;

    // Server 配置
    public static final ModConfigSpec SERVER_SPEC;
    public static final ModConfigSpec.BooleanValue PROVIDER_ROUND_ROBIN_ENABLE;
    public static final ModConfigSpec.IntValue SMART_SCALING_MAX_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue SMART_SCALING_CYCLE_BATCHING_ENABLE;
    public static final ModConfigSpec.IntValue CRAFTING_PAUSE_THRESHOLD;
    public static final ModConfigSpec.DoubleValue WIRELESS_MAX_RANGE;
    public static final ModConfigSpec.BooleanValue WIRELESS_CROSS_DIM_ENABLE;
    public static final ModConfigSpec.DoubleValue WIRELESS_IDLE_POWER;

    static {
        // Common 配置
        ModConfigSpec.Builder commonBuilder = new ModConfigSpec.Builder();
        COMMON_SPEC = commonBuilder.build();

        // Client 配置
        ModConfigSpec.Builder clientBuilder = new ModConfigSpec.Builder();
        clientBuilder.push("client");
        SHOW_ENCODER_PATTERN_PLAYER = clientBuilder
                .comment(
                        "是否显示样板编码玩家",
                        "开启后将在样板 HoverText 上添加样板的编码玩家"
                )
                .define("showEncoderPatternPlayer", true);
        BLACK_HOLE_MOON_PHASE_STYLES = clientBuilder
                .comment(
                        "是否按月相和故障在像素与真实黑洞间切换",
                        "默认开启；关闭时保持像素风格，仅影响客户端显示"
                )
                .define("blackHoleMoonPhaseStyles", true);
        PATTERN_TERMINAL_SHOW_SLOTS_DEFAULT = clientBuilder
                .comment(
                        "样板终端默认是否显示槽位",
                        "影响进入界面时SlotsRow的默认可见性，仅影响客户端显示"
                )
                .define("patternTerminalShowSlotsDefault", true);
        PATTERN_TERMINAL_MERGE_EMPTY_SLOTS_DEFAULT = clientBuilder
                .comment(
                        "样板终端默认是否合并空槽位",
                        "开启后显示至最后一个非空槽位之后的一个空槽位，且不超过供应器容量"
                )
                .define("patternTerminalMergeEmptySlotsDefault", true);
        JEI_NETWORK_OVERLAY_ENABLED = clientBuilder
                .comment(
                        "JEI / EMI 中是否显示 AE2 网络库存与可合成状态",
                        "JEI 可通过左下角按钮即时切换；EMI 侧修改本配置"
                )
                .define("jeiNetworkOverlayEnabled", true);
        EXTENDED_PATTERN_PROVIDER_SHOW_SCALING_CONTROLS = clientBuilder
                .comment(
                        "扩展样板供应器是否显示倍率调整按钮",
                        "可通过扩展样板供应器左侧工具栏即时切换"
                )
                .define("extendedPatternProviderShowScalingControls", true);
        clientBuilder.pop();

        // 样板自动上传：客户端偏好，随编码动作上报给服务端执行。
        clientBuilder.push("patternAutoUpload");
        ECO_AUTO_UPLOAD_ENABLE = clientBuilder
                .comment(
                        "是否允许编码后自动上传样板到 ECO 合成系统（仅当 NeoECOAE 模组存在时生效）",
                        "关闭后自动上传只会写入装配矩阵，ECO 合成系统不再参与",
                        "客户端偏好：随编码动作上报，多人游戏中每个玩家各自生效",
                        "默认: true"
                )
                .define("ecoAutoUploadEnable", true);
        PATTERN_AUTO_UPLOAD_PRIORITY = clientBuilder
                .comment(
                        "编码后自动上传的目标优先级",
                        "MATRIX：优先写入装配矩阵，矩阵不可用时回退到 ECO 合成系统",
                        "ECO：优先写入 ECO 合成系统，ECO 不可用时回退到装配矩阵",
                        "自动上传每次只向一个目标写入样板，优先目标接受后即结束",
                        "客户端偏好：随编码动作上报，多人游戏中每个玩家各自生效",
                        "默认: MATRIX"
                )
                .defineEnum("uploadPriority", PatternUploadPriority.MATRIX);
        UNIQUE_PROVIDER_AUTO_UPLOAD_ENABLE = clientBuilder
                .comment(
                        "编码后若供应器按搜索词唯一匹配，是否直接上传到该供应器",
                        "优先于矩阵/ECO 自动上传；未命中唯一匹配时按 uploadPriority 回退",
                        "处理样板只可能走供应器直传，不受 uploadPriority 影响",
                        "客户端偏好：在客户端判定，多人游戏中每个玩家各自生效",
                        "默认: true"
                )
                .define("uniqueProviderAutoUploadEnable", true);
        clientBuilder.pop();
        CLIENT_SPEC = clientBuilder.build();

        // Server 配置
        ModConfigSpec.Builder serverBuilder = new ModConfigSpec.Builder();
        serverBuilder.push("ae");
        PROVIDER_ROUND_ROBIN_ENABLE = serverBuilder
                .comment(
                        "智能倍增时是否对样板供应器轮询分配",
                        "仅多个供应器有相同样板时生效，开启后请求会均分到所有可用供应器，关闭则全部分配给单一供应器",
                        "注意：所有相关供应器需开启智能倍增，否则可能失效",
                        "默认: true"
                )
                .define("providerRoundRobinEnable", true);
        SMART_SCALING_MAX_MULTIPLIER = serverBuilder
                .comment(
                        "智能倍增的最大倍数（0 表示不限制）",
                        "此倍数是针对单次样板产出的放大倍数上限，用于限制一次推送中按倍增缩放的规模"
                )
                .defineInRange("smartScalingMaxMultiplier", 0, 0, 1048576);
        SMART_SCALING_CYCLE_BATCHING_ENABLE = serverBuilder
                .comment(
                        "是否允许智能翻倍对输入与输出包含相同资源的样板进行批量派发",
                        "例如：输入 3000 mB 锰硫酸溶液（manganese sulfuric solution）和 4 个粗钛（raw titanium），输出 4 个钛热锭（titanium hot ingot）和 2500 mB 锰硫酸溶液。",
                        "每份配方净消耗 500 mB 锰硫酸溶液；开启后按 CPU 可用库存批量派发。",
                        "关闭后，此类样板按单份配方逐次派发。",
                        "默认：true"
                )
                .define("smartScalingCycleBatchingEnable", true);
        CRAFTING_PAUSE_THRESHOLD = serverBuilder
                .comment(
                        "值越大将减少AE构建合成计划过程中的 wait/notify 次数，提升吞吐但会降低调度响应性"
                )
                .defineInRange("craftingPauseThreshold", 100000, 100, Integer.MAX_VALUE);
        serverBuilder.pop();

        serverBuilder.push("wireless");
        WIRELESS_MAX_RANGE = serverBuilder
                .comment(
                        "无线收发器最大连接距离（单位：方块）",
                        "从端与主端的直线距离需小于等于该值才会建立连接。"
                )
                .defineInRange("wirelessMaxRange", 256.0D, 1.0D, 4096.0D);
        WIRELESS_CROSS_DIM_ENABLE = serverBuilder
                .comment(
                        "是否允许无线收发器跨维度建立连接",
                        "开启后，从端可连接到不同维度的主端（忽略距离限制）"
                )
                .define("wirelessCrossDimEnable", true);
        WIRELESS_IDLE_POWER = serverBuilder
                .comment(
                        "无线收发器待机能耗",
                        "无线收发器的基础待机能耗（AE/t），同时作用于普通与标签无线收发器"
                )
                .defineInRange("wirelessIdlePower", 100.0D, 0.0D, Double.MAX_VALUE);
        serverBuilder.pop();

        SERVER_SPEC = serverBuilder.build();
    }

    private ModConfigs() {
    }
}
