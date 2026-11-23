#version 150

// 像素风格黑洞精灵的收尾通道。该通道以精灵分辨率运行，每个片元对应一个纹素，位于
// 绘制原始精灵的 black_hole_pixelated 与将成品精灵合成到天空的
// black_hole_pixelated_composite 之间。
//
// 该通道执行精灵完成后所需的邻域处理：
//
// - 填补间隙：两个有光纹素之间仅隔一个透明天空或阴影纹素时（例如光子环与吸积盘内缘之间），
//   以相邻有光纹素的颜色填充该间隙。否则，描边会在阴影边缘形成深色孤立点。
// - 描绘边缘：仅将紧邻阴影的高亮纹素提亮至环缘色，以保留遮挡阴影的前盘色阶。
// - 描边与辉光：将轮廓外侧相邻的透明纹素填为深色描边，再将其外侧一圈填为较淡的辉光色，使亮度
//   分两级衰减后结束，形成精灵自身的辉光。
//
// 输出采用预乘 alpha，与原始精灵一致：rgb 表示发出的光，alpha 表示对后方天空的遮挡比例。
// 描边和辉光仅增加光照，不遮挡天空。
//
// 部分 GL 驱动会拒绝包含非 ASCII 字节的 GLSL 源码（包括注释）。加载本资源时会先
// 剥离非 ASCII 字节，再将源码提交给驱动。

// 原始精灵及其纹素尺寸。
uniform sampler2D uSpriteTex;
uniform vec2 uSpriteTexels;

out vec4 fragColor;

// ============================================================================
// 可调参数
// ============================================================================

// 有光轮廓的描边颜色，以及其外侧较淡辉光环的颜色。将 GLOW_COLOR 设为黑色可仅保留描边。
const vec3 OUTLINE_COLOR = vec3(0.30, 0.06, 0.48);
const vec3 GLOW_COLOR = vec3(0.16, 0.04, 0.30);
// 与阴影相邻的有光纹素所使用的颜色。
const vec3 RIM_COLOR = vec3(1.00, 1.00, 0.94);

// ============================================================================
// 辅助函数
// ============================================================================

// 按整数纹素坐标读取原始精灵纹素；坐标超出精灵范围时返回透明天空。
vec4 rawTexel(vec2 texel) {
    if (any(lessThan(texel, vec2(0.0))) || any(greaterThanEqual(texel, uSpriteTexels))) {
        return vec4(0.0);
    }
    return texelFetch(uSpriteTex, ivec2(texel), 0);
}

// 会遮挡天空的实色纹素：吸积盘、光子环或黑色阴影。透明天空不参与遮挡。
bool isSolid(vec4 texel) {
    return texel.a >= 0.5;
}

// 非黑色的实色纹素，即吸积盘或光子环。
bool isLit(vec4 texel) {
    return isSolid(texel) && max(texel.r, max(texel.g, texel.b)) >= 0.05;
}

// 黑色实色纹素，即阴影。
bool isShadow(vec4 texel) {
    return isSolid(texel) && !isLit(texel);
}

void main() {
    vec2 texel = floor(gl_FragCoord.xy);
    vec4 colour = rawTexel(texel);
    vec4 east = rawTexel(texel + vec2(1.0, 0.0));
    vec4 west = rawTexel(texel - vec2(1.0, 0.0));
    vec4 north = rawTexel(texel + vec2(0.0, 1.0));
    vec4 south = rawTexel(texel - vec2(0.0, 1.0));
    if (!isLit(colour)) {
        if (isLit(north) && isLit(south)) {
            colour = north;
        } else if (isLit(east) && isLit(west)) {
            colour = east;
        }
    }
    if (isLit(colour) && (isShadow(east) || isShadow(west) || isShadow(north) || isShadow(south))) {
        if (min(colour.r, min(colour.g, colour.b)) > 0.80) {
            colour = vec4(RIM_COLOR, 1.0);
        }
    } else if (!isSolid(colour)) {
        if (isLit(east) || isLit(west) || isLit(north) || isLit(south)) {
            colour = vec4(OUTLINE_COLOR, 0.0);
        } else if (isLit(rawTexel(texel + vec2(2.0, 0.0))) || isLit(rawTexel(texel - vec2(2.0, 0.0)))
                || isLit(rawTexel(texel + vec2(0.0, 2.0))) || isLit(rawTexel(texel - vec2(0.0, 2.0)))
                || isLit(rawTexel(texel + vec2(1.0, 1.0))) || isLit(rawTexel(texel - vec2(1.0, 1.0)))
                || isLit(rawTexel(texel + vec2(1.0, -1.0))) || isLit(rawTexel(texel - vec2(1.0, -1.0)))) {
            colour = vec4(GLOW_COLOR, 0.0);
        }
    }
    fragColor = colour;
}
