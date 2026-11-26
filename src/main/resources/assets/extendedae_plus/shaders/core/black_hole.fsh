#version 150

// 主世界夜空中的真实风格黑洞。
//
// vPlane 表示天空切平面上的位置，单位为阴影半径，因此阴影边界为单位圆。黑洞本体参考电影
// Interstellar 中的 Gargantua，由 black_hole_real.glsl 根据 black_hole_geodesic.glsl
// 追踪的光线绘制，相机位于无穷远处并以固定角度观察。背景由原版天空提供。
//
// 输出采用预乘 alpha：rgb 表示发出的光，alpha 表示黑洞对后方天空的遮挡比例。
//
// 选择像素风格黑洞时，本着色器仅在切入与切回的两次故障之间显示；故障期间仅在本着色器接管的
// 条带内显示，并按照与像素风格相同的方式撕裂，详见 black_hole_glitch.glsl。其他时间
// uSmoothShare 为 1 且 uGlitch 为 0，此时显示完整黑洞。
//
// 部分 GL 驱动会拒绝包含非 ASCII 字节的 GLSL 源码（包括注释）。加载本资源时会先
// 剥离非 ASCII 字节，再将源码提交给驱动。

in vec2 vPlane;

uniform float uTime;
uniform float uVisibility;
// 在单位距离处，平面点所对应方向的世界高度：xy 分别表示沿两条轴、每个阴影半径对应的高度，
// z 表示中心处高度。
uniform vec3 uHorizon;
// 当地平线隐藏天空时采用的高度阈值。玩家低于地平线时，原版以暗色平面遮挡低空；其他情况下，
// 该阈值远低于黑洞，仅地形会遮挡黑洞。
uniform float uHorizonClip;

out vec4 fragColor;

// ============================================================================
// 可调参数
//
// 黑洞本体参数在 black_hole_real.glsl 中配置。
// ============================================================================

// ---- 取景 ----
// 天空四边形从半范围的该比例位置开始淡出为透明。
const float WINDOW_FADE_START = 0.75;

// ============================================================================
// 固定参数，通常无需调整
// ============================================================================

// 必须与 BlackHoleSkyRenderer.PLANE_HALF_WIDTH / PLANE_HALF_HEIGHT 一致。
const vec2 PLANE_HALF_EXTENT = vec2(7.0, 4.0);

// 故障条带及其共用哈希函数。
#moj_import <extendedae_plus:black_hole_glitch.glsl>
// 相机、光线积分和透镜计算。
#moj_import <extendedae_plus:black_hole_geodesic.glsl>
// 黑洞本体。
#moj_import <extendedae_plus:black_hole_real.glsl>

void main() {
    // 像素风格黑洞已接管的条带不绘制；故障期间部分条带会横向撕裂。撕裂仅移动图像，地平线遮挡仍按
    // 片元的实际位置判定。
    float band = glitchBand(vPlane);
    float shown = showsSmooth(band) ? 1.0 : 0.0;
    vec2 q = vPlane + vec2(glitchTear(band) * uGlitchTexel, 0.0);
    float height = dot(uHorizon.xy, vPlane) + uHorizon.z;
    float aboveHorizon = clamp((height - uHorizonClip) / max(fwidth(height), 1.0e-6), 0.0, 1.0);

    vec4 hole = realBlackHole(q, aboveHorizon > 0.0 && shown > 0.0);

    vec3 color = toneMap(hole.rgb);
    float occlusion = hole.a;

    float window = 1.0 - smoothstep(WINDOW_FADE_START, 1.0, length(q / PLANE_HALF_EXTENT));
    float fade = window * aboveHorizon * uVisibility * shown;
    color *= fade;
    occlusion *= fade;
    if (occlusion < 0.002 && max(color.r, max(color.g, color.b)) < 0.002) {
        discard;
    }
    fragColor = vec4(color, occlusion);
}
