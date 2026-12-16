#version 150

// Pixel-art black hole sprite for the night sky.
//
// This pass renders one sprite texel per fragment into a small off-screen
// target. black_hole_pixelated_finish fills one-texel gaps and adds an outline
// and glow; black_hole_pixelated_composite stamps the result onto the sky with
// nearest-neighbour sampling and adds glitch effects. Those later passes need
// neighbouring texels. Keeping the pixel grid on the sprite rather than the
// screen keeps texels stable as the camera turns and the hole crosses the sky.
//
// Geometry and ray integration follow black_hole.fsh. Shading uses a finite
// hand-built palette of solid colour bands, without tone mapping or dithering.
// Blue-shifted gas moving toward the viewer uses cool bands, receding gas uses
// warm bands, and gas between them uses violet.
//
// vPlane is in shadow radii, so the distant shadow is a unit circle. Each
// fragment is one sprite texel, so derivatives are measured in texels. Rays
// start from the camera in black_hole_geodesic.glsl: the sky uses a fixed-angle
// camera at infinity, while the head hole uses a nearby world camera whose disk
// is parallel to the ground.
//
// Output is premultiplied alpha: rgb is emitted light and alpha is the
// occlusion of the background. Sprite alpha is either 0 or 1.
//
// Shader source must be ASCII because some GL drivers reject non-ASCII GLSL,
// including comments.

in vec2 vPlane;

uniform float uTime;

out vec4 fragColor;

// ============================================================================
// Tunable parameters
//
// "Shadow radius" is the radius of the black disk. Disk radii are measured in
// black-hole masses M; the shadow radius is about 5.2 M. The off-screen target
// size and BlackHolePixelSprite.PIXELS_PER_SHADOW_RADIUS set texels per radius.
// ============================================================================

// ---- Shape ----
// Inner and outer accretion-disk radii (M). A smaller inner radius brings the
// disk closer to the hole; the outer radius sets how far it extends sideways.
const float DISK_INNER_RADIUS = 4.5;
const float DISK_OUTER_RADIUS = 18.0;
// The disk fades from this fraction of its outer radius.
const float OUTER_EDGE_START = 0.7;
const float SKY_SHADOW_RADIUS = 1.20;
const float SKY_RETURN_WIDTH = 0.45;
const float SKY_FRONT_LIFT = 0.31;
const float SKY_UPPER_FOLD = 0.28;
// Base width of the far-side arc above the shadow; the extra term widens its crown.
const float SKY_CROWN_BASE_TEXELS = 2.65;
const float SKY_CROWN_EXTRA_TEXELS = 1.2;
// Brightness of the far side behind the hole, whose light bends above and
// below the shadow. Below 1, its two arcs are narrower and dimmer than the near
// side. This factor varies smoothly over the disk. black_hole.fsh dims only
// directly above and below the shadow, which can erase a whole band of texels
// and leave a gap at sprite resolution.
const float FAR_SIDE_BRIGHTNESS = 0.8;
// Brightness of the second image of the far side, bent below the shadow and
// visible through the lower part of its rim. Higher values fill the shadow from
// below; lower values leave only a narrow edge under the photon ring.
const float UNDERSIDE_BRIGHTNESS = 0.36;

// ---- Brightness ----
// Disk brightness and its outward falloff power. A larger power brightens the
// inner disk relative to its outer edge.
const float DISK_BRIGHTNESS = 5.0;
const float DISK_BRIGHTNESS_POWER = 1.0;
// Doppler beaming: orbiting gas has beta = sqrt(M / (r - 2M)), so the side
// moving toward the viewer brightens and the receding side dims. BEAMING_POWER
// is the Doppler-factor exponent. Relativistic total intensity uses 4; 2 keeps
// both sides within the palette. BEAMING_STRENGTH reduces the effect further.
const float BEAMING_POWER = 2.0;
const float BEAMING_STRENGTH = 0.45;
// Fraction of beaming that also changes the disk silhouette. The rest only
// changes gas brightness and colour. At 1, the approaching side extends farther;
// At 0, both sides have the same extent.
const float SHAPE_BEAMING = 0.35;
// Heat falls outwards by HEAT_POWER. At the outer edge, gas brightness can
// drop by HEAT_DIM, keeping the disk a bright band with a dim edge.
const float HEAT_POWER = 0.85;
const float HEAT_DIM = 0.45;
// Rate at which brightness rises from the inner edge. Larger values sharpen
// the transition.
const float INNER_RISE_SPEED = 2.5;

// ---- Colour bands ----
// At each threshold, a texel advances to the next palette shade. Gas below
// BAND_1 is omitted, leaving a hard disk edge for the finishing pass to outline.
const float BAND_1 = 0.28;
const float BAND_2 = 0.50;
const float BAND_3 = 0.66;
const float BAND_4 = 0.86;
const float BAND_5 = 0.97;

// ---- Palette ----
// Each palette runs from a dark outer shade to a near-white core. Cool shades
// colour the blue-shifted approaching side, warm shades the receding side, and
// violet shades gas moving across the line of sight. Motion runs from -1
// (directly away) to 1 (directly toward); values within HUE_VIOLET_HALF_WIDTH
// use violet. Along the disk, hues therefore run cool, violet, warm, violet.
// Doppler is not used to choose hue because much of the far side moves across
// the line of sight and would otherwise have nearly identical brightness.
//
// Violet is the main hue, with cool and warm as accents. All three ramps share
// RAMP_DEEP so the disk colour stays continuous at its outer edge.
const vec3 RAMP_DEEP = vec3(0.40, 0.11, 0.66);
const vec3 WARM_2 = vec3(0.92, 0.14, 0.52);
const vec3 WARM_3 = vec3(1.00, 0.45, 0.50);
const vec3 WARM_4 = vec3(1.00, 0.80, 0.62);
const vec3 VIOLET_2 = vec3(0.64, 0.26, 0.96);
const vec3 VIOLET_3 = vec3(0.84, 0.52, 1.00);
const vec3 VIOLET_4 = vec3(0.95, 0.86, 1.00);
const vec3 COOL_2 = vec3(0.18, 0.52, 1.00);
const vec3 COOL_3 = vec3(0.30, 0.88, 1.00);
const vec3 COOL_4 = vec3(0.82, 1.00, 1.00);
const vec3 HOT_CORE = vec3(1.00, 1.00, 0.94);
const float HUE_VIOLET_HALF_WIDTH = 0.45;
// The photon ring uses one colour to outline the shadow.
const vec3 RING_COLOR = vec3(0.92, 1.00, 1.00);

// ---- Gas texture ----
// Gas clumps use DISK_CELLS cells around an orbit and DISK_RADIAL_CELLS cells
// per unit of log radius, with smooth interpolation in both directions. This
// makes them longer along the orbit than across it. The disk occupies few
// texels in depth when viewed edge-on, so there are fewer radial cells.
// SPIRAL_WINDING shifts clumps along the orbit as radius changes, forming arms.
const float DISK_CELLS = 22.0;
const float DISK_RADIAL_CELLS = 5.0;
const float SPIRAL_WINDING = 2.5;
// Controls how strongly gas clumps change brightness. They move band edges as
// the disk turns. More gain makes rotation more visible but clumps smaller and
// denser.
const float DENSITY_BASE = 0.66;
const float DENSITY_GAIN = 0.34;
// Rotation: gas at the inner edge turns once every INNER_TURN_SECONDS. Angular
// speed falls outwards by (inner radius / r) to ROTATION_FALLOFF, so the whole
// disk turns with its inner region faster than the outer region, without seams
// between regions of different speed.
const float INNER_TURN_SECONDS = 10.0;
const float ROTATION_FALLOFF = 1.0;
// The faster inner disk winds the texture into tighter spirals. To preserve
// clump shape, the texture cycles every FLOW_CYCLE_SECONDS and hands off
// between copies. The incoming copy is half a cycle behind; cross-fading keeps
// gas flow continuous. uTime wraps every 10000 seconds, so FLOW_CYCLE_SECONDS
// must divide 10000 to avoid a jump at the wrap.
const float FLOW_CYCLE_SECONDS = 8.0;
const float HOT_SECTOR_PERIOD = 8.0;
// As a texture cell approaches one texel along the orbit, fade it to its mean.
// This prevents single-texel breaks when lensing compresses the disk into thin
// arcs above and below the shadow.
const float NOISE_FADE_START = 0.40;
const float NOISE_FADE_END = 0.85;

// ============================================================================
// Fixed parameters, normally left unchanged
// ============================================================================

// Camera, ray integration and lensing parameters shared with the smooth black hole.
#moj_import <extendedae_plus:black_hole_geodesic.glsl>

// Chris Wellons' lowbias32 integer hash, released into the public domain.
uint hashUint(uint x) {
    x ^= x >> 16u;
    x *= 0x7feb352du;
    x ^= x >> 15u;
    x *= 0x846ca68bu;
    x ^= x >> 16u;
    return x;
}

float hashCell(vec2 cell, uint seed) {
    // Offset grid coordinates to keep them positive before converting to unsigned integers.
    uvec2 c = uvec2(ivec2(cell) + 32768);
    return float(hashUint(c.x ^ hashUint(c.y ^ seed)) >> 8u) * (1.0 / 16777216.0);
}

// Value noise periodic along x, with a period of DISK_CELLS cells.
float orbitNoise(vec2 p, uint seed) {
    vec2 cell = floor(p);
    vec2 f = p - cell;
    vec2 w = smoothstep(vec2(0.16), vec2(0.84), f);
    float x0 = cell.x - DISK_CELLS * floor(cell.x / DISK_CELLS);
    float x1 = x0 + 1.0 > DISK_CELLS - 0.5 ? 0.0 : x0 + 1.0;
    float a = hashCell(vec2(x0, cell.y), seed);
    float b = hashCell(vec2(x1, cell.y), seed);
    float c = hashCell(vec2(x0, cell.y + 1.0), seed);
    float d = hashCell(vec2(x1, cell.y + 1.0), seed);
    return mix(mix(a, b, w.x), mix(c, d, w.x), w.y);
}

// Gas value at a point on the disk, in [0, 1] with mean 0.5. turns is its
// polar angle in turns; logRadius is the log of radius relative to the inner
// edge; r is radius; cellsPerTexel is angular cell change per texel.
//
// Both texture copies keep rotating at the local orbital speed. When a copy's
// weight reaches zero, its offset is renewed without a visible jump.
float flowingGas(float turns, float logRadius, float r, float cellsPerTexel) {
    float detail = 1.0 - smoothstep(NOISE_FADE_START, NOISE_FADE_END, cellsPerTexel);
    if (detail <= 0.0) {
        return 0.5;
    }
    // The left side approaches the viewer, in the direction of decreasing angle, so the texture sample advances along the orbit.
    float turnsPerSecond = pow(DISK_INNER_RADIUS / r, ROTATION_FALLOFF) / INNER_TURN_SECONDS;
    vec2 base = vec2(turns * DISK_CELLS - logRadius * SPIRAL_WINDING, logRadius * DISK_RADIAL_CELLS);
    float cycles = uTime / FLOW_CYCLE_SECONDS;
    float gas = 0.0;
    float weightSquared = 0.0;
    for (int copy = 0; copy < 2; copy++) {
        float phase = cycles + 0.5 * float(copy);
        float age = fract(phase);
        float weight = 1.0 - abs(2.0 * age - 1.0);
        // Generate a new angular offset from the texture renewal index.
        float cycleIndex = mod(floor(phase), 10000.0 / FLOW_CYCLE_SECONDS);
        float renewal = hashCell(vec2(cycleIndex, float(copy)), 59u) * DISK_CELLS;
        vec2 coord = base + vec2(turnsPerSecond * age * FLOW_CYCLE_SECONDS * DISK_CELLS + renewal, 0.0);
        gas += weight * (orbitNoise(coord, 23u + uint(copy) * 18u) - 0.5);
        weightSquared += weight * weight;
    }
    // Averaging two noise samples lowers contrast; rescaling by the weight sum keeps it steady during handoff.
    return 0.5 + detail * gas / sqrt(max(weightSquared, 1.0e-4));
}

// Per-texel change in the polar angle of p.
float angleFootprint(vec2 p) {
    vec2 px = dFdx(p);
    vec2 py = dFdy(p);
    return (abs(p.x * px.y - p.y * px.x) + abs(p.x * py.y - p.y * py.x)) / max(dot(p, p), 1.0e-4);
}

// Brightness (after tone mapping, x), motion along the line of sight (y: -1
// away from the viewer, 1 toward it), and disk coverage (z) for one image.
// p is the disk coordinate from viewedPoint; angleTexel and radiusTexel are
// per-texel changes in angle and radius, and gain scales image brightness.
vec3 diskSample(vec2 p, float angleTexel, float radiusTexel, float gain) {
    float r = length(p);
    // Test disk coverage at the texel centre for a crisp sprite edge. When
    // lensing compresses an image below one texel wide, slack expands the test
    // by up to half a texel to keep thin arcs continuous.
    float slack = 0.5 * min(radiusTexel, DISK_INNER_RADIUS);
    if (r + slack < DISK_INNER_RADIUS || r - slack > DISK_OUTER_RADIUS) {
        return vec3(0.0);
    }
    r = clamp(r, DISK_INNER_RADIUS, DISK_OUTER_RADIUS);

    float closeness = DISK_INNER_RADIUS / r;
    // Doppler-brighten orbiting gas: the approaching left side brightens and the receding side dims.
    float motion = sideView();
    float approach = -p.x / r * sqrt(closeness) * motion;
    float beta = clamp(sqrt(1.0 / max(r - 2.0, 0.05)), 0.0, 0.95);
    float gamma = 1.0 / sqrt(1.0 - beta * beta);
    float doppler = 1.0 / (gamma * (1.0 - beta * approach));
    float beaming = mix(1.0, pow(doppler, BEAMING_POWER), BEAMING_STRENGTH);

    float heat = pow(closeness, HEAT_POWER);
    float innerRise = 1.0 - exp(-(r - DISK_INNER_RADIUS) * INNER_RISE_SPEED);
    float outerFade = 1.0 - smoothstep(DISK_OUTER_RADIUS * OUTER_EDGE_START, DISK_OUTER_RADIUS, r);
    vec2 diskDirection = normalize(p);
    float farSide = smoothstep(-0.2, 0.6, -diskDirection.y) * motion;
    float radiance = DISK_BRIGHTNESS * pow(closeness, DISK_BRIGHTNESS_POWER)
            * mix(HEAT_DIM, 1.0, smoothstep(0.0, 1.0, heat)) * innerRise * outerFade
            * mix(1.0, FAR_SIDE_BRIGHTNESS, farSide) * gain;
    // The silhouette uses mean density and partial Doppler beaming, making
    // the approaching side slightly wider. Gas flow changes only the colour bands.
    float outline = 1.0 - exp(-radiance * DENSITY_BASE * mix(1.0, beaming, SHAPE_BEAMING));
    if (outline < BAND_1) {
        return vec3(0.0);
    }
    // Sampling coordinates are fixed to the disk, keeping texture at the same
    // orbital position as the camera moves around it.
    float turns = atan(p.y, p.x) / TAU + viewedFrameTurns();
    float logRadius = log(r / DISK_INNER_RADIUS);
    float gas = flowingGas(turns, logRadius, r, angleTexel * DISK_CELLS / TAU);
    float density = DENSITY_BASE + DENSITY_GAIN * (gas - 0.5) * 2.0;
    float hotPhase = turns + fract(uTime / HOT_SECTOR_PERIOD) - 0.12 * logRadius;
    float hotSector = smoothstep(0.05, 0.90, cos(TAU * hotPhase));
    float innerBelt = 1.0 - smoothstep(0.09, 0.47, abs(logRadius - 0.48));
    float nearSide = smoothstep(-0.15, 0.75, diskDirection.y) * motion;
    float shoulder = smoothstep(0.35, 0.85, abs(diskDirection.x)) * motion * smoothstep(0.55, 1.15, logRadius);
    float lighting = mix(0.69, 0.90, closeness) + innerBelt * (0.22 + 0.72 * nearSide)
            + hotSector * (0.32 + 1.16 * innerBelt) + shoulder * (0.65 + 0.80 * hotSector);
    float level = 1.0 - exp(-radiance * density * beaming * lighting);
    float grain = 0.0475 * smoothstep(0.57, 0.83, gas) - 0.0275 * (1.0 - smoothstep(0.20, 0.46, gas));
    return vec3(max(level + grain, BAND_1), -diskDirection.x * motion, 1.0);
}

// One palette shade: ramp 0 is warm, 1 is violet and 2 is cool. Step 1 is the
// darkest shade shared by all ramps; step 4 is the brightest.
vec3 rampColor(int ramp, int step) {
    if (step <= 1) {
        return RAMP_DEEP;
    }
    if (ramp == 0) {
        return step >= 4 ? WARM_4 : (step == 3 ? WARM_3 : WARM_2);
    }
    if (ramp == 1) {
        return step >= 4 ? VIOLET_4 : (step == 3 ? VIOLET_3 : VIOLET_2);
    }
    return step >= 4 ? COOL_4 : (step == 3 ? COOL_3 : COOL_2);
}

// Select one solid palette colour from brightness and direction of motion.
// Return alpha 0 for an empty texel.
vec4 diskColor(vec3 disk) {
    float level = disk.x;
    if (disk.z <= 0.0) {
        return vec4(0.0);
    }
    if (level >= BAND_5) {
        return vec4(HOT_CORE, 1.0);
    }
    int ramp = disk.y < -HUE_VIOLET_HALF_WIDTH ? 0 : (disk.y > HUE_VIOLET_HALF_WIDTH ? 2 : 1);
    int step = level >= BAND_4 ? 4 : (level >= BAND_3 ? 3 : (level >= BAND_2 ? 2 : 1));
    return vec4(rampColor(ramp, step), 1.0);
}

vec4 skyUpperRim(vec2 direction, float depth, vec3 innerArc) {
    float width = SKY_CROWN_BASE_TEXELS - 0.85 * direction.x + direction.y
            + SKY_CROWN_EXTRA_TEXELS * direction.y * direction.y;
    if (depth >= width) {
        return vec4(0.0);
    }
    float radial = depth / width;
    float turns = -atan(direction.y, direction.x) / TAU;
    float phase = turns + fract(uTime / HOT_SECTOR_PERIOD);
    float hotSector = smoothstep(0.15, 0.94, cos(TAU * (phase - 0.10 * radial)));
    float knots = smoothstep(0.10, 0.90, cos(TAU * (3.0 * phase - 0.58 * radial)));
    float light = 0.36 + (1.0 - radial) * (0.49 + 0.06 * hotSector + 0.20 * knots) - 0.045 * direction.x;
    light = mix(light, 0.82 * innerArc.x, innerArc.z * smoothstep(0.25, 0.70, direction.y));
    return diskColor(vec3(light, -direction.x, 1.0));
}

void main() {
    bool sky = uViewDistance <= 0.0;
    vec2 q = vPlane;
    if (sky) {
        float frontSpan = 1.0 - smoothstep(0.18, 2.6, abs(q.x));
        float frontHeight = smoothstep(-0.54, -0.02, q.y) * (1.0 - smoothstep(0.26, 0.85, q.y));
        q.y -= SKY_FRONT_LIFT * frontSpan * frontHeight;
    }
    float texel = max(fwidth(q.x), 1.0e-4);

    // Trace the first two intersections with the disk plane; see diskCrossings.
    // Only rays inside the disk's outer edge can reach it, bounding their impact parameter.
    bool skyRear = uViewDistance <= 0.0 && q.y > 0.0;
    vec2 tracePlane = q;
    if (skyRear) {
        float fold = (1.0 - smoothstep(0.92, 1.45, length(q))) * smoothstep(0.10, 0.83, q.y);
        tracePlane.y = -(q.y + SKY_UPPER_FOLD * fold);
    }
    CameraRay camera = cameraRay(tracePlane);
    float planeRadius = length(vPlane);
    float shadowDepth = sky ? planeRadius - SKY_SHADOW_RADIUS : camera.impact - 1.0;
    float reach = DISK_OUTER_RADIUS / (CRITICAL_IMPACT * sqrt(1.0 - 2.0 / DISK_OUTER_RADIUS));
    vec2 primaryPoint = vec2(1.0e4);
    vec2 secondaryPoint = vec2(1.0e4);
    if (camera.impact < reach) {
        float firstAngle;
        vec2 orbit;
        primaryPoint = viewedPoint(firstDiskCrossing(camera, firstAngle, orbit));
        if (skyRear) {
            primaryPoint.y = -primaryPoint.y;
        } else if (!sky) {
            secondaryPoint = viewedPoint(secondDiskCrossing(camera, firstAngle, orbit));
        }
    }
    if (sky && shadowDepth > -2.0 * texel && shadowDepth < SKY_RETURN_WIDTH + 2.0 * texel) {
        vec2 rimPlane = vec2(vPlane.x, -abs(vPlane.y)) * ((1.0 + shadowDepth) / planeRadius);
        vec3 unusedPrimary;
        vec3 secondary;
        diskCrossings(cameraRay(rimPlane), unusedPrimary, secondary);
        secondaryPoint = viewedPoint(secondary);
    }

    // Derivatives must be computed outside conditional branches.
    float primaryAngleTexel = angleFootprint(primaryPoint);
    float secondaryAngleTexel = angleFootprint(secondaryPoint);
    float primaryRadiusTexel = fwidth(length(primaryPoint));
    float secondaryRadiusTexel = fwidth(length(secondaryPoint));
    if (skyRear && shadowDepth < 0.0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    vec3 primaryDisk = diskSample(primaryPoint, primaryAngleTexel, primaryRadiusTexel, 1.0);
    if (skyRear) {
        if (primaryDisk.z <= 0.0 || shadowDepth < texel) {
            vec3 innerArc = vec3(0.0);
            if (shadowDepth < 2.0 * texel) {
                innerArc = diskSample(secondaryPoint, secondaryAngleTexel, secondaryRadiusTexel, UNDERSIDE_BRIGHTNESS);
            }
            fragColor = skyUpperRim(vPlane / planeRadius, shadowDepth / texel, innerArc);
            return;
        }
        float rearDepth = -primaryPoint.y / max(length(primaryPoint), 1.0e-4);
        primaryDisk.x *= 1.0 - 0.22 * smoothstep(0.0, 0.75, rearDepth);
    }
    vec4 primary = diskColor(primaryDisk);
    if (primary.a > 0.0) {
        fragColor = primary;
    } else if (shadowDepth < 0.0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
    } else {
        vec4 secondary = diskColor(diskSample(secondaryPoint, secondaryAngleTexel, secondaryRadiusTexel,
                UNDERSIDE_BRIGHTNESS));
        fragColor = secondary.a <= 0.0 && shadowDepth < texel ? vec4(RING_COLOR, 1.0) : secondary;
    }
}
