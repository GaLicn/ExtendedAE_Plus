package com.extendedae_plus.util;

import appeng.api.config.Setting;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.GenericStack;
import appeng.client.gui.Icon;
import appeng.client.gui.me.patternaccess.PatternContainerRecord;
import appeng.client.gui.me.patternaccess.PatternSlot;
import appeng.client.gui.style.Blitter;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.widgets.AETextField;
import appeng.client.gui.widgets.SettingToggleButton;
import appeng.core.AEConfig;
import com.extendedae_plus.api.config.EAPSettings;
import com.extendedae_plus.api.config.SmartDoublingMode;
import com.extendedae_plus.gui.NewIcon;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Supplier;


/**
 * GUI工具类，提供样板获取、绘制等通用功能
 */
public class GuiUtil {
    private GuiUtil() {throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");}

    /**
     * 从样板中获取输出数量文本
     *
     * @param pattern 样板物品
     * @return 格式化后的数量文本
     */
    public static String getPatternOutputText(ItemStack pattern) {
        if (pattern.isEmpty()) {
            return "";
        }

        var details = PatternDetailsHelper.decodePattern(pattern, Minecraft.getInstance().level, false);
        if (details == null || details.getOutputs().length == 0) {
            return "";
        }

        GenericStack out = details.getOutputs()[0];
        long amount = out.amount();
        long perUnit = out.what().getAmountPerUnit();
        if (amount <= 0 || perUnit <= 0) {
            return "";
        }

        // 计算实际单位数量，支持小数
        double units = (double) amount / perUnit;
        if (units <= 0) {
            return "";
        }

        // 自动判断是否为流体，避免重复后缀
        String autoSuffix = "";
        if (perUnit > 1) {
            // 如果每单位数量大于1，说明是流体（如1000mB = 1B）
            autoSuffix = "B";
        }
        return NumberFormatUtil.formatNumberWithDecimal(units) + autoSuffix;
    }

    /**
     * 在槽位右下角绘制数量文本，字号与定位对齐 AE2 的 StackSizeRenderer，
     * 通过 {@link AEConfig#isUseLargeFonts()} 读取 useTerminalUseLargeFont 配置。
     * 额外将 Z 提升至 300，避免扩展样板供应器中的物品图标遮住数量文本。
     *
     * @param guiGraphics GUI图形上下文
     * @param font 字体
     * @param text 要绘制的文本
     * @param slotX 槽位X坐标
     * @param slotY 槽位Y坐标
     */
    public static void drawAmountText(GuiGraphics guiGraphics, Font font, String text, int slotX, int slotY) {
        if (text.isEmpty()) {
            return;
        }

        // 与 AE2 的 StackSizeRenderer 保持相同的字号和定位规则
        boolean largeFont = AEConfig.instance().isUseLargeFonts();
        float scale = largeFont ? 0.85f : 0.5f;
        int offset = largeFont ? 0 : -1;

        guiGraphics.pose().pushPose();
        // 先以槽位右下角为原点，再缩放文字，避免绝对坐标除以缩放值时的累计取整偏差
        guiGraphics.pose().translate(slotX + offset + 16 + 1, slotY + offset + 16, 300);
        guiGraphics.pose().scale(scale, scale, 1.0f);
        guiGraphics.drawString(font, text, -font.width(text), -7, 0xFFFFFFFF, true);
        guiGraphics.pose().popPose();
    }

    // Helper: add alpha channel to RGB (rgb is 0xRRGGBB)
    private static int withAlpha(int rgb, int alpha255) {
        return ((alpha255 & 0xFF) << 24) | (rgb & 0x00FFFFFF);
    }

    // HSV -> RGB (returns 0xRRGGBB)
    private static int hsvToRgb(float h, float s, float v) {
        if (s <= 0.0f) {
            int g = Math.round(v * 255.0f);
            return (g << 16) | (g << 8) | g;
        }
        float hh = (h - (float) Math.floor(h)) * 6.0f;
        int sector = (int) Math.floor(hh);
        float f = hh - sector;
        float p = v * (1.0f - s);
        float q = v * (1.0f - s * f);
        float t = v * (1.0f - s * (1.0f - f));
        float r, g, b;
        switch (sector) {
            case 0: r = v; g = t; b = p; break;
            case 1: r = q; g = v; b = p; break;
            case 2: r = p; g = v; b = t; break;
            case 3: r = p; g = q; b = v; break;
            case 4: r = t; g = p; b = v; break;
            default: r = v; g = p; b = q; break;
        }
        int ri = Math.round(r * 255.0f);
        int gi = Math.round(g * 255.0f);
        int bi = Math.round(b * 255.0f);
        return (ri << 16) | (gi << 8) | bi;
    }

    // 返回当前时间对应的彩虹色（0xRRGGBB），周期固定为 4000ms
    private static int getRainbowRgb() {
        long now = System.currentTimeMillis();
        final long rainbowPeriodMs = 4000L;
        float hue = (now % rainbowPeriodMs) / (float) rainbowPeriodMs; // 0.0 ~ 1.0
        return hsvToRgb(hue, 1.0f, 1.0f);
    }

    // 在给定槽位坐标绘制 1px 边框（18x18）和 16x16 半透明背景
    private static void drawSlotBox(GuiGraphics guiGraphics, int sx, int sy, int borderColor, int backgroundColor) {
        guiGraphics.fill(sx - 1, sy - 1, sx + 17, sy, borderColor);
        guiGraphics.fill(sx - 1, sy + 16, sx + 17, sy + 17, borderColor);
        guiGraphics.fill(sx - 1, sy, sx, sy + 16, borderColor);
        guiGraphics.fill(sx + 16, sy, sx + 17, sy + 16, borderColor);
        guiGraphics.fill(sx, sy, sx + 16, sy + 16, backgroundColor);
    }

    /**
     * 在槽位上绘制彩色流转的高亮和浅底色
     */
    public static void drawPatternSlotHighlights(GuiGraphics guiGraphics, List<Slot> slots, Set<ItemStack> matchedStack, Set<PatternContainerRecord> matchedProvider) {
        if (slots == null) return;

        int rainbowRgb = getRainbowRgb();

        for (Slot slot : slots) {
            if (!(slot instanceof PatternSlot ps)) {
                continue;
            }

            int sx = slot.x;
            int sy = slot.y;

            boolean isMatchedSlot = matchedStack != null && matchedStack.contains(slot.getItem());
            boolean isMatchedProvider = false;
            try {
                PatternContainerRecord container = ps.getMachineInv();
                isMatchedProvider = matchedProvider != null && matchedProvider.contains(container);
            } catch (Throwable ignored) {
            }

            int borderColor;
            int backgroundColor;

            if (isMatchedSlot) {
                borderColor = withAlpha(rainbowRgb, 0xA0);
                backgroundColor = withAlpha(rainbowRgb, 0x3C);
            } else if (!isMatchedProvider) {
                borderColor = withAlpha(0xFFFFFF, 0x40);
                backgroundColor = withAlpha(0x000000, 0x18);
            } else {
                borderColor = withAlpha(0xFFFFFF, 0x30);
                backgroundColor = withAlpha(0xFFFFFF, 0x14);
            }

            drawSlotBox(guiGraphics, sx, sy, borderColor, backgroundColor);
        }
    }

    /**
     * 在指定槽位坐标绘制彩虹流转的边框与浅底色（用于非 PatternSlot 的高亮场景）
     */
    public static void drawSlotRainbowHighlight(GuiGraphics guiGraphics, int sx, int sy) {
        int rainbowRgb = getRainbowRgb();
        int borderColor = withAlpha(rainbowRgb, 0xA0);
        int backgroundColor = withAlpha(rainbowRgb, 0x3C);
        drawSlotBox(guiGraphics, sx, sy, borderColor, backgroundColor);
    }

    public static SettingToggleButton<YesNo> createToggle(boolean initial,
                                                          Runnable onClick,
                                                          Supplier<List<Component>> tooltipSupplier) {
        return new SettingToggleButton<>(
                Settings.BLOCKING_MODE,
                initial ? YesNo.YES : YesNo.NO,
                (btn, backwards) -> onClick.run()
        ) {
            @Override
            public List<Component> getTooltipMessage() {
                return tooltipSupplier.get();
            }
        };
    }

    public static SettingToggleButton<SmartDoublingMode> createSmartDoublingToggle(
            SmartDoublingMode initial, Consumer<Boolean> onClick) {
        return createIconToggle(EAPSettings.SMART_DOUBLING_MODE, initial, onClick, mode -> {
            String description = switch (mode) {
                case OFF -> "extendedae_plus.gui.smart_doubling.disabled_desc";
                case MACHINE_AWARE -> "extendedae_plus.gui.smart_doubling.machine_aware_desc";
                case LEGACY -> "extendedae_plus.gui.smart_doubling.legacy_desc";
            };
            return List.of(Component.translatable("extendedae_plus.gui.smart_doubling.title"),
                    Component.translatable(description));
        }, mode -> switch (mode) {
            case OFF -> NewIcon.SMART_DOUBLING_OFF;
            case MACHINE_AWARE -> NewIcon.SMART_DOUBLING_MACHINE_AWARE;
            case LEGACY -> NewIcon.SMART_DOUBLING_LEGACY;
        });
    }

    /**
     * 智能阻挡开关：关闭为灰色加红色斜杠，开启为同种配方的 A 穿墙、B 被挡住
     */
    public static SettingToggleButton<YesNo> createSmartBlockingToggle(boolean initial,
                                                                       Runnable onClick,
                                                                       Supplier<List<Component>> tooltipSupplier) {
        return createIconToggle(Settings.BLOCKING_MODE, initial ? YesNo.YES : YesNo.NO,
                backwards -> onClick.run(), mode -> tooltipSupplier.get(),
                mode -> mode == YesNo.YES ? NewIcon.SMART_BLOCKING_ON : NewIcon.SMART_BLOCKING_OFF);
    }

    /**
     * 行为与 {@link #createToggle} 相同，图标按开关状态换成自定义贴图
     */
    private static <T extends Enum<T>> SettingToggleButton<T> createIconToggle(
            Setting<T> setting, T initial, Consumer<Boolean> onClick, Function<T, List<Component>> tooltip,
            Function<T, Blitter> icon) {
        return new SettingToggleButton<>(
                setting, initial,
                (btn, backwards) -> onClick.accept(backwards)
        ) {
            @Override
            public List<Component> getTooltipMessage() {
                return tooltip.apply(getCurrentValue());
            }

            @Override
            protected Icon getIcon() {
                // 使用 AE2 的原生按钮底板，自定义图标在渲染阶段覆盖。
                return Icon.TOOLBAR_BUTTON_BACKGROUND;
            }

            @Override
            public void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partial) {
                super.renderWidget(guiGraphics, mouseX, mouseY, partial);
                if (!this.visible || this.isHalfSize()) {
                    return;
                }
                Blitter blitter = icon.apply(getCurrentValue()).copy();
                if (!this.active) {
                    blitter.opacity(0.5f);
                }
                // 与 IconButton 绘制图标时的位置和渲染状态保持一致
                RenderSystem.disableDepthTest();
                RenderSystem.enableBlend();
                blitter.dest(getX(), getY()).blit(guiGraphics);
                RenderSystem.enableDepthTest();
            }
        };
    }

    /**
     * 创建用于每个提供者缩放上限的输入框，使用 AE2 原生样式
     * @param style ScreenStyle 用于获取颜色配置
     * @param font 字体对象
     * @param initialValue 初始数值
     * @param onCommit 当值解析成功后回调（以 int 形式提供）
     */
    public static AETextField createPerProviderLimitInput(ScreenStyle style, Font font, int initialValue, IntConsumer onCommit) {
        AETextField input = new AETextField(style, font, 0, 0, 32, 16);
        input.setMaxLength(6);
        input.setBordered(false);
        input.setValue(String.valueOf(initialValue));
        input.setFilter(value -> value.chars().allMatch(character -> character >= '0' && character <= '9'));
        input.setResponder(value -> onCommit.accept(value.isEmpty() ? 0 : Integer.parseInt(value)));
        return input;
    }
}
