package com.extendedae_plus.client.gui;

import appeng.client.gui.style.Blitter;
import net.minecraft.resources.ResourceLocation;

public class NewIcon {
    public static final Blitter MULTIPLY2;
    public static final Blitter DIVIDE2;
    public static final Blitter MULTIPLY5;
    public static final Blitter DIVIDE5;
    public static final Blitter MULTIPLY10;
    public static final Blitter DIVIDE10;
    public static final Blitter SHOW_PATTERN_SCALING_CONTROLS;
    public static final Blitter HIDE_PATTERN_SCALING_CONTROLS;
    public static final Blitter SMART_DOUBLING_OFF;
    public static final Blitter SMART_DOUBLING_MACHINE_AWARE;
    public static final Blitter SMART_DOUBLING_LEGACY;
    public static final Blitter SMART_BLOCKING_OFF;
    public static final Blitter SMART_BLOCKING_ON;
    @SuppressWarnings("all")
    // 贴图当前存放于 assets/extendedae_plus/textures/gui/nicons.png
    // 与 MODID (extendedaeplus) 不同，因此这里直接指定贴图所在命名空间
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("extendedae_plus", "textures/gui/nicons.png");
    private static final ResourceLocation SHOW_PATTERN_SCALING_CONTROLS_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("extendedae_plus", "textures/gui/show_pattern_scaling_controls.png");
    private static final ResourceLocation HIDE_PATTERN_SCALING_CONTROLS_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("extendedae_plus", "textures/gui/hide_pattern_scaling_controls.png");
    // 智能翻倍三态：关闭 / 新版（按槽位分批）/ 旧版
    private static final ResourceLocation SMART_DOUBLING_MODES_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("extendedae_plus", "textures/gui/smart_doubling_modes.png");
    // 智能阻挡两态：关闭 / 开启（同种配方的 A 可穿墙，B 被挡住）
    private static final ResourceLocation SMART_BLOCKING_MODES_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("extendedae_plus", "textures/gui/smart_blocking_modes.png");

    static {
        MULTIPLY2 = Blitter.texture(TEXTURE, 64, 64).src(32, 0, 16, 16);
        DIVIDE2 = Blitter.texture(TEXTURE, 64, 64).src(48, 0, 16, 16);
        MULTIPLY5 = Blitter.texture(TEXTURE, 64, 64).src(0, 0, 16, 16);
        DIVIDE5 = Blitter.texture(TEXTURE, 64, 64).src(16, 0, 16, 16);
        MULTIPLY10 = Blitter.texture(TEXTURE, 64, 64).src(0, 16, 16, 16);
        DIVIDE10 = Blitter.texture(TEXTURE, 64, 64).src(16, 16, 16, 16);
        SHOW_PATTERN_SCALING_CONTROLS = Blitter.texture(SHOW_PATTERN_SCALING_CONTROLS_TEXTURE, 16, 16).src(0, 0, 16, 16);
        HIDE_PATTERN_SCALING_CONTROLS = Blitter.texture(HIDE_PATTERN_SCALING_CONTROLS_TEXTURE, 16, 16).src(0, 0, 16, 16);
        SMART_DOUBLING_OFF = Blitter.texture(SMART_DOUBLING_MODES_TEXTURE, 48, 16).src(0, 0, 16, 16);
        SMART_DOUBLING_MACHINE_AWARE = Blitter.texture(SMART_DOUBLING_MODES_TEXTURE, 48, 16).src(16, 0, 16, 16);
        SMART_DOUBLING_LEGACY = Blitter.texture(SMART_DOUBLING_MODES_TEXTURE, 48, 16).src(32, 0, 16, 16);
        SMART_BLOCKING_OFF = Blitter.texture(SMART_BLOCKING_MODES_TEXTURE, 32, 16).src(0, 0, 16, 16);
        SMART_BLOCKING_ON = Blitter.texture(SMART_BLOCKING_MODES_TEXTURE, 32, 16).src(16, 0, 16, 16);

    }
}
