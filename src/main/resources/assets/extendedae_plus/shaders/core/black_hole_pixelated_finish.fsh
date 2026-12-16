#version 150

// Finishing pass for the pixel-art black hole sprite. It runs at sprite
// resolution, one fragment per texel, between black_hole_pixelated and
// black_hole_pixelated_composite.
//
// Fill a one-texel gap between lit texels so that the outline does not leave
// dark specks at the shadow edge. Lighten bright texels that touch the shadow
// to draw the rim. Then add one outline texel and one fainter glow texel
// outside the lit silhouette.
//
// Output is premultiplied like the source sprite. RGB is emitted light and
// alpha is the fraction of the sky behind it that is blocked. The outline and
// glow add light without blocking the sky.

uniform sampler2D uSpriteTex;
uniform vec2 uSpriteTexels;

out vec4 fragColor;

// Outline colour and the fainter glow colour outside it.
const vec3 OUTLINE_COLOR = vec3(0.30, 0.06, 0.48);
const vec3 GLOW_COLOR = vec3(0.16, 0.04, 0.30);
const vec3 RIM_COLOR = vec3(1.00, 1.00, 0.94);

// Read the source sprite at an integer texel coordinate. Outside the sprite,
// return clear sky.
vec4 rawTexel(vec2 texel) {
    if (any(lessThan(texel, vec2(0.0))) || any(greaterThanEqual(texel, uSpriteTexels))) {
        return vec4(0.0);
    }
    return texelFetch(uSpriteTex, ivec2(texel), 0);
}

// A solid texel blocks the sky: the disk, photon ring or black shadow.
bool isSolid(vec4 texel) {
    return texel.a >= 0.5;
}

// A lit solid texel is part of the disk or photon ring.
bool isLit(vec4 texel) {
    return isSolid(texel) && max(texel.r, max(texel.g, texel.b)) >= 0.05;
}

// A solid black texel is the shadow.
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
