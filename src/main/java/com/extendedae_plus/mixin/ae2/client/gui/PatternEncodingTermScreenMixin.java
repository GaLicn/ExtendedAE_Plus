package com.extendedae_plus.mixin.ae2.client.gui;

import appeng.client.gui.Icon;
import appeng.client.gui.me.items.PatternEncodingTermScreen;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.style.WidgetStyle;
import appeng.client.gui.widgets.ActionButton;
import appeng.client.gui.widgets.IconButton;
import com.extendedae_plus.api.upload.IPatternEncodeRequestSync.EncodeRequest;
import com.extendedae_plus.client.ProviderListCache;
import com.extendedae_plus.config.ModConfig;
import com.extendedae_plus.init.ModNetwork;
import com.extendedae_plus.mixin.ae2.accessor.AEBaseScreenAccessor;
import com.extendedae_plus.mixin.minecraft.accessor.AbstractContainerScreenAccessor;
import com.extendedae_plus.mixin.minecraft.accessor.ScreenAccessor;
import com.extendedae_plus.network.provider.RequestProvidersListC2SPacket;
import com.extendedae_plus.network.provider.ReturnLastPatternC2SPacket;
import com.extendedae_plus.network.upload.EncodeWithShiftFlagC2SPacket;
import com.extendedae_plus.util.uploadPattern.RecipeTypeNameConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Locale;

/**
 * 在图样编码终端界面加入一个上传按钮：
 * 点击后把当前“已编码样板”上传到任意可用的样板供应器。
 * 按钮位于 encodePattern 左侧。
 */
@SuppressWarnings({"AddedMixinMembersNamePattern"})
@Mixin(PatternEncodingTermScreen.class)
public abstract class PatternEncodingTermScreenMixin {

    @Unique private IconButton eap$uploadBtn;

    /**
     * GTOCore 魔改版 AE2 将编码按钮保存为字段，不再稳定保留 encodeBtn 局部变量。
     * 在点击入口补发编码请求（Shift 与唯一匹配判定），避免依赖构造器局部变量表。
     */
    // mouseClicked 是 Minecraft 覆写方法：GTO 所用 AE2 分支以 SRG 名发布（只有 m_6375_），
    // 而 remap = false 不走 refmap，只写 official 名会静默注入失败，导致编码请求包永远不发。
    // 两个名字都声明，命中哪个都行（require 保持 0 以兼容两套命名环境）。
    @Inject(method = {"mouseClicked", "m_6375_"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void eap$encodeWithShift(double mouseX, double mouseY, int button,
                                     CallbackInfoReturnable<Boolean> cir) {
        var encodeButton = eap$getEncodeButton();
        if (button == 0 && encodeButton != null && encodeButton.isMouseOver(mouseX, mouseY)) {
            boolean shiftDown = Screen.hasShiftDown();
            ModNetwork.CHANNEL.sendToServer(new EncodeWithShiftFlagC2SPacket(
                    new EncodeRequest(shiftDown, eap$findUniqueProvider(shiftDown))));
            // 静默刷新缓存，供下一次连续编码使用。
            ModNetwork.CHANNEL.sendToServer(new RequestProvidersListC2SPacket(true));
            var screen = (PatternEncodingTermScreen<?>) (Object) this;
            screen.getMenu().encode();
            cir.setReturnValue(true);
        }
    }

    @Unique
    private ActionButton eap$getEncodeButton() {
        // 兼容魔改 AE2 的字段按钮，同时允许旧版 AE2 没有该字段时安全回退。
        try {
            Class<?> type = PatternEncodingTermScreen.class;
            while (type != null) {
                try {
                    var field = type.getDeclaredField("encodeBtn");
                    field.setAccessible(true);
                    return (ActionButton) field.get(this);
                } catch (NoSuchFieldException ignored) {
                    type = type.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
            // 字段不存在时交由 AE2 原生点击逻辑处理。
        }
        return null;
    }

    /**
     * 本地判定唯一匹配的供应器：名称与搜索词同处客户端、同一语言环境，不受专用服务器语言影响。
     *
     * <p>命中即消费搜索词：它只属于触发它的那次 JEI/EMI 转移，避免之后手动摆放的配方被传到同一供应器。</p>
     */
    @Unique
    private static String eap$findUniqueProvider(boolean shiftDown) {
        if (shiftDown) {
            return null;
        }
        try {
            if (!ModConfig.INSTANCE.uniqueProviderAutoUploadEnable) {
                return null;
            }
            String provider = ProviderListCache.findUniqueMatch(RecipeTypeNameConfig.peekLastProviderSearchKey());
            if (provider != null) {
                RecipeTypeNameConfig.consumeLastProviderSearchKey();
            }
            return provider;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // 只创建按钮
    @Inject(method = "<init>", at = @At("TAIL"))
    private void eap$createUploadButton(CallbackInfo ci) {
        // 预取供应器列表：编码时本地唯一匹配判定需要（静默，不打开弹窗）。
        ModNetwork.CHANNEL.sendToServer(new RequestProvidersListC2SPacket(true));
        if (eap$uploadBtn == null) {
            eap$uploadBtn = createUploadButton();
        }
        addButtonToScreen();
    }

    // 每帧更新按钮位置并确保加入屏幕
    @Inject(method = "updateBeforeRender", at = @At("TAIL"), remap = false)
    private void eap$ensureUploadButton(CallbackInfo ci) {
        if (eap$uploadBtn == null) return;

        updateUploadButtonPosition();
        addButtonToScreen();
    }

    @Unique
    private IconButton createUploadButton() {
        IconButton btn = new IconButton(button -> {
            if (Screen.hasShiftDown()) {
                ModNetwork.CHANNEL.sendToServer(new ReturnLastPatternC2SPacket());
            } else {
                // 发包前消费缓存，避免本次映射关键字串到下一次上传。
                String cachedKey = RecipeTypeNameConfig.consumeLastProviderSearchKey();
                // EMI 捕获的映射词优先；无线终端菜单字段只作为捕获失败时的兜底。
                String searchKey = cachedKey;
                if (searchKey == null || searchKey.isBlank()) {
                    searchKey = eap$getMenuSearchKey();
                }
                ModNetwork.CHANNEL.sendToServer(new RequestProvidersListC2SPacket(false, searchKey));
            }
        }) {
            private final float eap$scale = 0.75f;

            @Override
            public void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partial) {
                if (!this.visible) return;

                var icon = this.getIcon();
                var blitter = icon.getBlitter();
                if (!this.active) blitter.opacity(0.5f);

                this.width = Math.round(16 * eap$scale);
                this.height = Math.round(16 * eap$scale);

                RenderSystem.disableDepthTest();
                RenderSystem.enableBlend();

                if (isFocused()) {
                    guiGraphics.fill(getX() - 1, getY() - 1, getX() + width + 1, getY(), 0xFFFFFFFF);
                    guiGraphics.fill(getX() - 1, getY(), getX(), getY() + height, 0xFFFFFFFF);
                    guiGraphics.fill(getX() + width, getY(), getX() + width + 1, getY() + height, 0xFFFFFFFF);
                    guiGraphics.fill(getX() - 1, getY() + height, getX() + width + 1, getY() + height + 1, 0xFFFFFFFF);
                }

                var pose = guiGraphics.pose();
                pose.pushPose();
                pose.translate(getX(), getY(), 0.0F);
                pose.scale(eap$scale, eap$scale, 1.f);
                if (!this.isDisableBackground()) {
                    Icon.TOOLBAR_BUTTON_BACKGROUND.getBlitter().dest(0, 0).blit(guiGraphics);
                }

                if (Screen.hasShiftDown()) {
                    pose.pushPose();
                    // Rotate around the center of the 16x16 icon
                    pose.translate(8.0f, 8.0f, 0.0f);
                    pose.mulPose(Axis.ZP.rotationDegrees(180.0f));
                    pose.translate(-8.0f, -8.0f, 0.0f);
                    blitter.dest(0, 0).blit(guiGraphics);
                    pose.popPose();
                } else {
                    blitter.dest(0, 0).blit(guiGraphics);
                }

                pose.popPose();

                RenderSystem.enableDepthTest();
            }

            @Override
            public Rect2i getTooltipArea() {
                return new Rect2i(getX(), getY(), Math.round(16 * eap$scale), Math.round(16 * eap$scale));
            }

            @Override
            public void render(GuiGraphics p_281670_, int p_282682_, int p_281714_, float p_282542_) {
                if (Screen.hasShiftDown()) {
                    this.setTooltip(Tooltip.create(Component.translatable("extendedae_plus.button.return_last_pattern")));
                } else {
                    this.setTooltip(Tooltip.create(Component.translatable("extendedae_plus.button.choose_provider")));
                }
                super.render(p_281670_, p_282682_, p_281714_, p_282542_);
            }

            @Override
            protected Icon getIcon() {
                return Icon.ARROW_UP;
            }
        };
        btn.setTooltip(Tooltip.create(Component.translatable("extendedae_plus.button.choose_provider")));
        return btn;
    }

    @Unique
    private String eap$getMenuSearchKey() {
        // GTOCore 将 EMI 选择的配方类型同步到菜单字段，作为缓存失效时的最终回退。
        try {
            Object menu = ((PatternEncodingTermScreen<?>) (Object) this).getMenu();
            Class<?> type = menu.getClass();
            while (type != null) {
                for (String fieldName : new String[]{"gtocore$recipe", "gto$recipe"}) {
                    try {
                        var field = type.getDeclaredField(fieldName);
                        field.setAccessible(true);
                        Object value = field.get(menu);
                        if (value instanceof String recipe && !recipe.isBlank()) {
                            int separator = recipe.indexOf('/');
                            String key = separator > 0 ? recipe.substring(0, separator) : recipe;
                            String lowerKey = key.toLowerCase(Locale.ROOT);
                            if (lowerKey.endsWith(":shaped") || lowerKey.endsWith(":shapeless")
                                    || lowerKey.equals("shaped") || lowerKey.equals("shapeless")) {
                                return RecipeTypeNameConfig.resolveSearchKeyAlias(
                                        RecipeTypeNameConfig.DEFAULT_CRAFTING_SEARCH_KEY);
                            }
                            return eap$localizeRecipeKey(key);
                        }
                    } catch (NoSuchFieldException ignored) {
                    }
                }
                type = type.getSuperclass();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 将 GT 配方类型 ID 转换成本地化名称。GTRecipeCategory 的默认语言键为 {@code gtceu.<path>}，
     * 例如 {@code gtceu:packer} 在中文客户端对应「打包机」；已命中自定义别名时保留别名。
     */
    @Unique
    private static String eap$localizeRecipeKey(String rawKey) {
        String normalized = rawKey == null ? "" : rawKey.trim();
        int slash = normalized.indexOf('/');
        if (slash >= 0) {
            normalized = normalized.substring(0, slash);
        }
        String resolved = RecipeTypeNameConfig.resolveProviderSearchKey(normalized);
        if (resolved == null || resolved.isBlank()) {
            return resolved;
        }
        int colon = normalized.indexOf(':');
        String path = colon >= 0 ? normalized.substring(colon + 1) : normalized;
        // 已命中自定义别名或本地化名称时不再覆盖。
        if (resolved.indexOf(':') < 0 && !resolved.equalsIgnoreCase(path)) {
            return resolved;
        }
        // 仅处理 GT 命名空间或 GTO 菜单下发的纯路径，避免把其他模组的同名路径误译。
        if (colon >= 0 && !normalized.toLowerCase(Locale.ROOT).startsWith("gtceu:")) {
            return resolved;
        }
        String localized = eap$translateOrNull("gtceu." + path);
        if (localized == null) {
            localized = eap$translateOrNull("gtceu.recipe.category." + path);
        }
        return localized != null ? localized : resolved;
    }

    @Unique
    private static String eap$translateOrNull(String key) {
        String translated = Component.translatable(key).getString();
        return key.equals(translated) ? null : translated;
    }

    @Unique
    private void updateUploadButtonPosition() {
        if (eap$uploadBtn == null) return;

        AbstractContainerScreenAccessor<?> screen = (AbstractContainerScreenAccessor<?>) this;
        try {
            ScreenStyle style = ((AEBaseScreenAccessor<?>) this).eap$getStyle();
            WidgetStyle ws = style.getWidget("encodePattern");

            var bounds = new Rect2i(
                    screen.eap$getLeftPos(),
                    screen.eap$getTopPos(),
                    screen.eap$getImageWidth(),
                    screen.eap$getImageHeight()
            );

            var pos = ws.resolve(bounds);
            int baseW = ws.getWidth() > 0 ? ws.getWidth() : 16;
            int baseH = ws.getHeight() > 0 ? ws.getHeight() : 16;

            int targetW = Math.max(10, Math.round(baseW * 0.75f));
            int targetH = Math.max(10, Math.round(baseH * 0.75f));

            eap$uploadBtn.setWidth(targetW);
            eap$uploadBtn.setHeight(targetH);
            eap$uploadBtn.setX(pos.getX() - targetW);
            eap$uploadBtn.setY(pos.getY());
        } catch (Throwable t) {
            int leftPos = screen.eap$getLeftPos();
            int topPos = screen.eap$getTopPos();
            int imageWidth = screen.eap$getImageWidth();
            eap$uploadBtn.setWidth(12);
            eap$uploadBtn.setHeight(12);
            eap$uploadBtn.setX(leftPos + imageWidth - 14);
            eap$uploadBtn.setY(topPos + 88);
        }
    }

    @Unique
    private void addButtonToScreen() {
        var accessor = (ScreenAccessor) this;
        var renderables = accessor.eap$getRenderables();
        var children = accessor.eap$getChildren();
        if (!renderables.contains(eap$uploadBtn)) renderables.add(eap$uploadBtn);
        if (!children.contains(eap$uploadBtn)) children.add(eap$uploadBtn);
    }
}
