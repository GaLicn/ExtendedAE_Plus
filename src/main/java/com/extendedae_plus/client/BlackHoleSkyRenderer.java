package com.extendedae_plus.client;

import com.extendedae_plus.ExtendedAEPlus;
import com.extendedae_plus.items.InfinityCoreItem;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.GlStateBackup;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

import java.util.function.Function;

/** 在主世界夜空中绘制风格化黑洞，其方位随星空一同转动。 */
@EventBusSubscriber(modid = ExtendedAEPlus.MODID, value = Dist.CLIENT)
public final class BlackHoleSkyRenderer {

    // 黑洞初始位置在午夜（正北方向）的仰角。随星空转动，故黄昏自东北升起、黎明自西北落下。
    private static final float MIDNIGHT_ELEVATION_DEGREES = 50.0F;
    // 黑洞位置处于 LevelRenderer.renderSky 随时角转动的坐标系内；故障仅改变显示样式。
    private static final Vector3f INITIAL_POSITION = new Vector3f(
            -Mth.cos(MIDNIGHT_ELEVATION_DEGREES * Mth.DEG_TO_RAD),
            -Mth.sin(MIDNIGHT_ELEVATION_DEGREES * Mth.DEG_TO_RAD),
            0.0F).normalize();

    // 阴影像平面的投影尺度；与复合阶段的纹理缩放共同决定屏幕上的纹素尺寸。
    private static final float SHADOW_TANGENT = 0.16F;
    // 吸积盘相对地平线的倾角，以地面视角观察为逆时针方向。
    private static final float DISK_ROLL_DEGREES = 15.0F;
    // 像素黑洞的吸积盘相对视线方向的倾角。角度越大盘面张开越多，正中间横过阴影的那条带越厚，但
    // 带子也越靠下：超过约 14 度后会盖住阴影的下半部，黑洞底部不再露出。带子的厚度改由放大黑洞
    // （SHADOW_TANGENT）来保证。
    private static final float PIXEL_DISK_TILT_DEGREES = 14.0F;
    // 真实黑洞的倾角。过小时盘面正面压成横过阴影的一条细线，看不到吸积盘的正面；过大则正面那条
    // 带又厚又重。与像素黑洞的角度不同，故障切换时两者形状对不上，只会加重故障感。
    private static final float REAL_DISK_TILT_DEGREES = 9.0F;
    // 天空中的黑洞从无穷远处以上述倾角观看。
    private static final BlackHoleView PIXEL_VIEW = BlackHoleView.farAway(PIXEL_DISK_TILT_DEGREES);
    private static final BlackHoleView REAL_VIEW = BlackHoleView.farAway(REAL_DISK_TILT_DEGREES);
    // 天空贴片半宽与半高，单位为阴影半径。必须与 black_hole.fsh 中的 PLANE_HALF_EXTENT 一致；
    // 像素精灵也按此范围绘制，贴片着色器则由精灵的纹素数推得这一范围。
    private static final float PLANE_HALF_WIDTH = 7.0F;
    private static final float PLANE_HALF_HEIGHT = 4.0F;
    private static final float PIXEL_STAMP_HALF_WIDTH = 4.0F;
    private static final float GLITCH_STAMP_HALF_WIDTH = 5.0F;
    private static final float PIXEL_STAMP_HALF_HEIGHT = 3.0F;
    private static final BlackHolePixelSprite SPRITE = new BlackHolePixelSprite(PLANE_HALF_WIDTH, PLANE_HALF_HEIGHT);
    // 着色器动画每 10000 秒循环一次，故此处可对时间取模。
    private static final long TIME_WRAP_TICKS = 200_000L;
    // 玩家位于地平线以下时，原版用一块暗色平面遮盖低空：该平面位于相机下方 4 格、边长 512 格。
    // 此常量为该平面边缘在单位距离处对应的世界高度。
    private static final float DARK_SKY_CLIP = -4.0F / 512.0F;
    // 低于整个贴片的裁剪高度，用于仅由地形遮挡黑洞的情形。
    private static final float NO_CLIP = -1.0E4F;

    @Nullable
    private static ShaderInstance smoothShader;
    // 像素风格贴片着色器，把离屏精灵贴到天空上。
    @Nullable
    private static ShaderInstance pixelatedShader;
    @Nullable
    private static Function<Player, ItemStack> infinityCoreLocator;
    @Nullable
    private static VertexBuffer skyQuad;
    private static boolean modelBuildAttempted;

    private BlackHoleSkyRenderer() {
    }

    static void setSmoothShader(@Nullable ShaderInstance shaderInstance) {
        smoothShader = shaderInstance;
    }

    static void setPixelatedShader(@Nullable ShaderInstance shaderInstance) {
        pixelatedShader = shaderInstance;
    }

    /** 供头部黑洞复用同一份贴片着色器，把它自己的像素精灵贴到屏幕上。 */
    @Nullable
    static ShaderInstance pixelatedShader() {
        return pixelatedShader;
    }

    static void setInfinityCoreLocator(@Nullable Function<Player, ItemStack> locator) {
        infinityCoreLocator = locator;
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        Camera camera = event.getCamera();
        if (level == null
                || (pixelatedShader == null && smoothShader == null)
                || minecraft.player == null
                || infinityCoreLocator == null
                || !camera.isInitialized()
                || level.dimension() != Level.OVERWORLD
                || level.effects().skyType() != DimensionSpecialEffects.SkyType.NORMAL
                || isSkyHidden(minecraft, level, camera)) {
            return;
        }

        ItemStack infinityCore = infinityCoreLocator.apply(minecraft.player);
        if (infinityCore.isEmpty() || !InfinityCoreItem.rendersSky(infinityCore)) {
            return;
        }

        // 随星空淡入，随降雨淡出。
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float visibility = Mth.clamp(level.getStarBrightness(partialTick) * 2.0F, 0.0F, 1.0F)
                * (1.0F - level.getRainLevel(partialTick));
        if (visibility <= 0.001F || !ensureModel()) {
            return;
        }

        float time = ((float) (level.getGameTime() % TIME_WRAP_TICKS) + partialTick) / 20.0F;
        // 与太阳、月亮和星空一同转动，方式与 LevelRenderer.renderSky 一致。
        float skyAngle = level.getTimeOfDay(partialTick) * Mth.TWO_PI;
        Vector3f forward = new Vector3f(INITIAL_POSITION).rotateX(skyAngle).rotateY(-Mth.HALF_PI);
        // 吸积盘沿 right 轴展开。先取水平方向，再绕视线方向滚转，使盘面整夜保持相对地平线的倾角。
        // rotateAxis 以地面视角观察为顺时针方向，故取负值。
        Vector3f right = new Vector3f(forward).cross(0.0F, 1.0F, 0.0F).normalize()
                .rotateAxis(-DISK_ROLL_DEGREES * Mth.DEG_TO_RAD, forward.x, forward.y, forward.z);
        Vector3f up = new Vector3f(right).cross(forward);

        // 贴片在单位距离处的世界高度与其平面坐标成线性关系。与太阳和月亮相同，仅当原版将低空
        // 压暗时黑洞才被地平线遮挡；其余情况下由地形遮挡，故黑洞自山后升起。
        Vector3f horizon = new Vector3f(right.y * SHADOW_TANGENT, up.y * SHADOW_TANGENT, forward.y);
        float horizonClip = isLowerSkyDark(minecraft, level, partialTick) ? DARK_SKY_CLIP : NO_CLIP;
        if (horizon.z + Math.abs(horizon.x) * PLANE_HALF_WIDTH + Math.abs(horizon.y) * PLANE_HALF_HEIGHT
                <= horizonClip) {
            return;
        }

        // 贴片在单位距离处朝向正前方构建。先旋转到位，再推至天空绘制距离处。
        Matrix4f orientation = new Matrix4f(new Matrix3f(right, up, new Vector3f(forward).negate()));
        float distance = Mth.clamp(minecraft.options.getEffectiveRenderDistance() * 8.0F, 16.0F, 128.0F);
        Matrix4f modelView = new Matrix4f(event.getModelViewMatrix()).mul(orientation).scale(distance);
        int moonPhase = level.dimensionType().moonPhase(level.getLevelData().getDayTime());
        render(modelView, event.getProjectionMatrix(), time, visibility, horizon, horizonClip, moonPhase);
    }

    /** 原版是否以暗色平面遮盖低空，判定条件与 LevelRenderer.renderSky 一致。 */
    private static boolean isLowerSkyDark(Minecraft minecraft, ClientLevel level, float partialTick) {
        return minecraft.player != null
                && minecraft.player.getEyePosition(partialTick).y < level.getLevelData().getHorizonHeight(level);
    }

    /** 原版跳过天空绘制的全部条件，并额外包含任何流体，使黑洞在水下同样不可见。 */
    private static boolean isSkyHidden(Minecraft minecraft, ClientLevel level, Camera camera) {
        if (camera.getFluidInCamera() != FogType.NONE) {
            return true;
        }
        if (camera.getEntity() instanceof LivingEntity entity
                && (entity.hasEffect(MobEffects.BLINDNESS) || entity.hasEffect(MobEffects.DARKNESS))) {
            return true;
        }
        Vec3 position = camera.getPosition();
        return level.effects().isFoggyAt(Mth.floor(position.x), Mth.floor(position.y))
                || minecraft.gui.getBossOverlay().shouldCreateWorldFog();
    }

    private static void render(Matrix4f modelView, Matrix4f projection, float time, float visibility,
            Vector3f horizon, float horizonClip, int moonPhase) {
        VertexBuffer activeQuad = skyQuad;
        if (activeQuad == null) {
            return;
        }
        // 两种风格按条带比例混合；仅绘制当前帧占比大于零的样式，避免渲染不可见的黑洞。
        BlackHoleGlitch.State glitch = BlackHoleGlitch.at(time, moonPhase,
                pixelatedShader != null && BlackHolePixelSprite.shadersAvailable(), smoothShader != null);
        if (glitch == null) {
            return;
        }

        int blendEquationRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        int blendEquationAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        GlStateBackup state = new GlStateBackup();
        RenderSystem.backupGlState(state);
        try {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.colorMask(true, true, true, true);

            ShaderInstance pixelated = pixelatedShader;
            if (glitch.smoothShare() < 1.0F && pixelated != null) {
                // 先把黑洞画进离屏精灵，贴片着色器只负责把精灵贴到天空并叠加故障与溶解效果。
                TextureTarget sprite = SPRITE.draw(time, PIXEL_VIEW);
                if (sprite != null) {
                    pixelated.setSampler("uSpriteTex", sprite);
                    pixelated.safeGetUniform("uSpriteTexels").set((float) sprite.width, (float) sprite.height);
                    float halfWidth = glitch.bursting() ? GLITCH_STAMP_HALF_WIDTH : PIXEL_STAMP_HALF_WIDTH;
                    pixelated.safeGetUniform("uStampScale").set(halfWidth / PLANE_HALF_WIDTH,
                            PIXEL_STAMP_HALF_HEIGHT / PLANE_HALF_HEIGHT);
                    drawQuad(activeQuad, pixelated, modelView, projection, time, visibility, horizon, horizonClip,
                            glitch);
                } else if (smoothShader != null) {
                    glitch = BlackHoleGlitch.State.SMOOTH;
                }
            }

            ShaderInstance smooth = smoothShader;
            if (glitch.smoothShare() > 0.0F && smooth != null) {
                REAL_VIEW.apply(smooth);
                drawQuad(activeQuad, smooth, modelView, projection, time, visibility, horizon, horizonClip, glitch);
            }
        } finally {
            RenderSystem.restoreGlState(state);
            GL20.glBlendEquationSeparate(blendEquationRgb, blendEquationAlpha);
        }
    }

    /** 以预乘混合把天空贴片画到天空上，并写入两个黑洞着色器共有的 uniform。 */
    private static void drawQuad(VertexBuffer quad, ShaderInstance shaderInstance, Matrix4f modelView,
            Matrix4f projection, float time, float visibility, Vector3f horizon, float horizonClip,
            BlackHoleGlitch.State glitch) {
        // 精灵绘制会关闭混合，故混合状态须在每次贴到天空前重新设置。
        RenderSystem.enableBlend();
        // 预乘混合：rgb 为自身发出的光，alpha 为对背景星空的遮挡比例。
        RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        shaderInstance.safeGetUniform("uTime").set(time);
        shaderInstance.safeGetUniform("uVisibility").set(visibility);
        shaderInstance.safeGetUniform("uHorizon").set(horizon);
        shaderInstance.safeGetUniform("uHorizonClip").set(horizonClip);
        glitch.apply(shaderInstance);
        quad.bind();
        try {
            quad.drawWithShader(modelView, projection, shaderInstance);
        } finally {
            VertexBuffer.unbind();
        }
    }

    private static boolean ensureModel() {
        if (skyQuad != null) {
            return true;
        }
        if (modelBuildAttempted) {
            return false;
        }

        modelBuildAttempted = true;
        try {
            skyQuad = createSkyQuad();
            return true;
        } catch (RuntimeException exception) {
            if (skyQuad != null) {
                skyQuad.close();
                skyQuad = null;
            }
            ExtendedAEPlus.LOGGER.error("Failed to build the black-hole sky quad", exception);
            return false;
        }
    }

    /**
     * 在单位球面正前方（-Z 方向）的切平面上构建一个贴片。其 UV 为该平面上以阴影半径为单位的坐标，
     * 使着色器绘制的圆在透视投影下仍保持为圆。
     */
    private static VertexBuffer createSkyQuad() {
        BufferBuilder builder = Tesselator.getInstance().begin(
                VertexFormat.Mode.TRIANGLES,
                DefaultVertexFormat.POSITION_TEX);
        addVertex(builder, -PLANE_HALF_WIDTH, -PLANE_HALF_HEIGHT);
        addVertex(builder, PLANE_HALF_WIDTH, -PLANE_HALF_HEIGHT);
        addVertex(builder, PLANE_HALF_WIDTH, PLANE_HALF_HEIGHT);
        addVertex(builder, -PLANE_HALF_WIDTH, -PLANE_HALF_HEIGHT);
        addVertex(builder, PLANE_HALF_WIDTH, PLANE_HALF_HEIGHT);
        addVertex(builder, -PLANE_HALF_WIDTH, PLANE_HALF_HEIGHT);

        VertexBuffer model = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            model.bind();
            try {
                model.upload(builder.buildOrThrow());
            } finally {
                VertexBuffer.unbind();
            }
            return model;
        } catch (RuntimeException exception) {
            model.close();
            throw exception;
        }
    }

    private static void addVertex(BufferBuilder builder, float u, float v) {
        builder.addVertex(u * SHADOW_TANGENT, v * SHADOW_TANGENT, -1.0F).setUv(u, v);
    }
}
