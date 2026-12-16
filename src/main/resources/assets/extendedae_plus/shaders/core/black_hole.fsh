#version 150

// The smooth black hole in the night sky.
//
// vPlane is the position on a tangent plane of the sky in shadow radii, so the
// shadow edge is the unit circle. The black hole itself, modelled on Gargantua
// from the film Interstellar, is drawn by black_hole_real.glsl from rays
// traced by black_hole_geodesic.glsl, here from a camera infinitely far away
// at a fixed angle. The vanilla sky supplies the background.
//
// Output is premultiplied: rgb is emitted light, alpha is how much of the sky
// behind it is blocked.
//
// During mixed frames, this shader draws the smooth-style bands selected by
// uSmoothShare. The pixel-art shader draws the remaining bands. Both use the
// same glitch schedule and tearing from black_hole_glitch.glsl.
//
// Keep every byte of this file ASCII. Some GL drivers reject GLSL source that
// contains anything else, comments included, which is also why all comments
// here are written in English.

in vec2 vPlane;

uniform float uTime;
uniform float uVisibility;
// World height, at unit distance, of the direction through a point of the
// plane: xy per shadow radius along each axis, z at the centre.
uniform vec3 uHorizon;
// Height, in the same units, below which the sky is hidden. Vanilla hides the
// lower sky behind a dark plane while the player is below the horizon; the
// rest of the time this is far below and only terrain covers the black hole.
uniform float uHorizonClip;

out vec4 fragColor;

// ============================================================================
// Tunable parameters
//
// The black hole itself is tuned in black_hole_real.glsl.
// ============================================================================

// ---- Framing ----
// Fraction of the half extent from which the sky quad fades out to transparent.
const float WINDOW_FADE_START = 0.75;

// ============================================================================
// Fixed values, normally no need to change
// ============================================================================

// Must match BlackHoleSkyRenderer.PLANE_HALF_WIDTH / PLANE_HALF_HEIGHT.
const vec2 PLANE_HALF_EXTENT = vec2(7.0, 4.0);

// Glitch bands, and the hash used throughout.
#moj_import <extendedae_plus:black_hole_glitch.glsl>
// The camera, the ray integration and the lens.
#moj_import <extendedae_plus:black_hole_geodesic.glsl>
// The black hole itself.
#moj_import <extendedae_plus:black_hole_real.glsl>

void main() {
    // Bands left to the pixel-art black hole are not drawn, and during a burst
    // some bands are torn sideways. The tear moves only the picture: the
    // horizon is tested where the fragment really is.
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
