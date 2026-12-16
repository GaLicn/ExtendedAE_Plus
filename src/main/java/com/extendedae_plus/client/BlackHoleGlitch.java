package com.extendedae_plus.client;

import com.extendedae_plus.config.ModConfigs;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;

/**
 * 像素风格黑洞的故障时间表。
 *
 * <p>默认故障仅使像素画面发生条带错位。启用客户端月相样式后，部分故障会分阶段切换为真实黑洞，
 * 并在保持一段时间后恢复当前月相对应的主样式。样式替换按故障进度逐条带进行，条带与撕裂的计算见
 * black_hole_glitch.glsl。故障仅改变显示样式，不改变天空黑洞的位置。</p>
 *
 * <p>时间表仅依赖着色器时间，因此可按帧直接计算，无需保存状态。渲染器据此跳过当前帧不可见的样式。</p>
 */
final class BlackHoleGlitch {

    // 时间被切分为多个窗口，每个窗口以 CHANCE 概率在随机时刻触发故障，因此触发间隔不固定。
    // CHANCE 取 0 时关闭故障。着色器时间每 10000 秒循环一次，WINDOW_SECONDS
    // 必须整除 10000，否则时间表会在循环处跳变。
    private static final float WINDOW_SECONDS = 8.0F;
    private static final float CHANCE = 0.5F;
    // 单次故障的时长。
    private static final float BURST_SECONDS = 0.4F;
    // 故障中切换至真实黑洞的概率。真实黑洞保持 SMOOTH_SECONDS 秒后，再由一次故障切回像素黑洞；
    // 两次切换故障与中间保持时间均位于同一窗口内，因此总时长不得超过 WINDOW_SECONDS。
    private static final float SWITCH_CHANCE = 0.5F;
    private static final float SMOOTH_SECONDS = 4.0F;

    private BlackHoleGlitch() {
    }

    /**
     * 某一时刻的故障状态。
     *
     * @param bursting    是否正处于故障中
     * @param smoothShare 显示真实黑洞的条带比例：0 为全部像素黑洞，1 为全部真实黑洞
     */
    record State(boolean bursting, float smoothShare) {
        static final State PIXELATED = new State(false, 0.0F);
        static final State PIXEL_GLITCH = new State(true, 0.0F);
        static final State SMOOTH = new State(false, 1.0F);

        /** 写入 black_hole_glitch.glsl 声明的 uniform；引入该文件的着色器每次绘制前都须调用。 */
        void apply(ShaderInstance shader) {
            shader.safeGetUniform("uGlitch").set(bursting ? 1.0F : 0.0F);
            shader.safeGetUniform("uSmoothShare").set(smoothShare);
            // 条带与撕裂都以像素精灵的整纹素计，两个黑洞才能对齐。
            shader.safeGetUniform("uGlitchTexel").set(1.0F / BlackHolePixelSprite.PIXELS_PER_SHADOW_RADIUS);
        }
    }

    private static State patternAt(float time, boolean alternateStyles) {
        int window = (int) Math.floor(time / WINDOW_SECONDS);
        if (hash(window, 1, 223) >= CHANCE) {
            return State.PIXELATED;
        }
        boolean switching = alternateStyles && hash(window, 2, 239) < SWITCH_CHANCE;
        float length = span(switching);
        float since = sinceStart(time, window, switching);
        if (since < 0.0F || since > length) {
            return State.PIXELATED;
        }
        if (!switching) {
            return State.PIXEL_GLITCH;
        }
        // 第一次故障中真实黑洞逐条带接管，第二次故障中逐条带交还。
        if (since < BURST_SECONDS) {
            return new State(true, since / BURST_SECONDS);
        }
        if (since < BURST_SECONDS + SMOOTH_SECONDS) {
            return State.SMOOTH;
        }
        return new State(true, 1.0F - (since - BURST_SECONDS - SMOOTH_SECONDS) / BURST_SECONDS);
    }

    /**
     * 根据客户端配置、月相及着色器可用性选择当前显示样式。
     *
     * @param time      着色器时间，单位为秒
     * @param moonPhase 当前月相编号，范围为 0 至 7
     * @param hasPixelShader 像素着色器及其离屏通道是否可用
     * @param hasSmoothShader 真实黑洞着色器是否可用
     * @return 当前故障状态；没有可用样式时返回 null
     */
    @Nullable
    static State at(float time, int moonPhase, boolean hasPixelShader, boolean hasSmoothShader) {
        boolean alternateStyles = hasSmoothShader && ModConfigs.BLACK_HOLE_MOON_PHASE_STYLES.get();
        if (!hasPixelShader) {
            return alternateStyles ? State.SMOOTH : null;
        }
        State state = patternAt(time, alternateStyles);
        if (!alternateStyles || (moonPhase & 1) == 0) {
            return state;
        }
        return new State(state.bursting(), 1.0F - state.smoothShare());
    }

    /** 窗口内的故障从开始到结束的总时长，切换时含两次故障与其间的保持期。 */
    private static float span(boolean switching) {
        return switching ? 2.0F * BURST_SECONDS + SMOOTH_SECONDS : BURST_SECONDS;
    }

    /** 距窗口内故障开始的秒数，故障开始前为负。 */
    private static float sinceStart(float time, int window, boolean switching) {
        float start = hash(window, 0, 211) * (WINDOW_SECONDS - span(switching));
        return time - window * WINDOW_SECONDS - start;
    }

    /** 与着色器中 hashCell 相同的格点哈希，取值 [0, 1)。 */
    private static float hash(int x, int y, int seed) {
        int h = lowbias32((x + 32768) ^ lowbias32((y + 32768) ^ seed));
        return (h >>> 8) * (1.0F / 16777216.0F);
    }

    /** Chris Wellons 的 lowbias32 整数哈希（公有领域）。 */
    private static int lowbias32(int x) {
        x ^= x >>> 16;
        x *= 0x7feb352d;
        x ^= x >>> 15;
        x *= 0x846ca68b;
        x ^= x >>> 16;
        return x;
    }
}
