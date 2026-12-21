#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 worldUV;
layout(location = 4) in vec3 relativePosition;
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

#ifndef MIST
uniform sampler2D GroundSettings;
vec3 tintGround(vec3 color) {
    vec4 tint = texelFetch(GroundSettings, ivec2(0, 0), 0);
    float luminance = dot(color, vec3(0.2126, 0.7152, 0.0722));
    return mix(color, tint.rgb * luminance * 1.6, tint.a);
}
float reflectionStrength() { return texelFetch(GroundSettings, ivec2(1, 0), 0).r; }
#endif

const float TAU = 6.28318530718;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x),
               mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x), u.y);
}
// Every motion period divides GameTime's 20-minute cycle: no midnight wrap discontinuity.
vec2 orbit(float turns, float radius, float phase) {
    float a = TAU * (GameTime * turns + phase);
    return radius * vec2(cos(a), sin(a));
}
vec3 neutral(vec3 c) {
    return mix(vec3(dot(c, vec3(0.3, 0.59, 0.11))), c, 0.23);
}

#ifdef MIST
void main() {
    float dist = length(relativePosition);
    vec2 p = worldUV * 0.13;
    float n = noise(p + orbit(5.0, 3.0, 0.1)) * 0.57
            + noise(p * 2.3 + orbit(-7.0, 2.0, 0.4)) * 0.29
            + noise(p * 5.1 + orbit(11.0, 1.5, 0.7)) * 0.14;
    float wisps = smoothstep(0.38, 0.78, n);
    float alpha = wisps * vertexColor.a * smoothstep(1.2, 5.5, dist)
                * (1.0 - smoothstep(34.0, 52.0, dist));
#ifdef SAKURA
    vec3 tint = vec3(0.88, 0.77, 0.81);
#else
    vec3 tint = vec3(0.76, 0.80, 0.86);
#endif
    vec3 color = mix(neutral(FogColor.rgb), tint, 0.48) * (0.32 + 0.68 * vertexColor.r);
    vec4 base = vec4(color, alpha) * ColorModulator;
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, base.a);
    #else
    #ifdef OIT_ACCUMULATE
    base = sampleColorForAccumulation(base);
    vec4 fogColor = vec4(FogColor.rgb * base.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif
    fragColor = apply_fog(base, sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
    #endif
}
#else

// Styles whose surface is glass or a still pond rather than open water.
#if defined(GLASS_MIRROR) || defined(SAKURA) || defined(CLOUD) || defined(GILDED_CLOUDS) || defined(GOLDEN_RINGS) || defined(LOTUS) || defined(DUNES) || defined(BOREALIS) || defined(KINTSUGI)
#define GENTLE
#endif
#if defined(CLOUD) || defined(GILDED_CLOUDS)
#define CLOUD_SEA
#endif

// The face being drawn, from screen-space derivatives: tops and the four sides share one shader. u and v span
// the face the way worldUV does (top: world x and z; side: the horizontal axis along the face, then world y).
struct Surface { vec3 n; vec3 u; vec3 v; bool top; };
Surface surface() {
    vec3 n = normalize(cross(dFdx(relativePosition), dFdy(relativePosition)));
    if (dot(n, relativePosition) > 0.0) n = -n;
    if (abs(n.y) > 0.5) return Surface(vec3(0.0, 1.0, 0.0), vec3(1.0, 0.0, 0.0), vec3(0.0, 0.0, 1.0), true);
    bool alongZ = abs(n.x) > abs(n.z);
    return Surface(alongZ ? vec3(sign(n.x), 0.0, 0.0) : vec3(0.0, 0.0, sign(n.z)), alongZ ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0), vec3(0.0, 1.0, 0.0), false);
}
vec3 bent(Surface s, vec2 slope) { return normalize(s.n + s.u * slope.x + s.v * slope.y); }
// How far a ray refracted into the surface travels across the face per block of depth; capped so grazing views
// stay coherent.
vec2 parallax(Surface s, vec3 view, vec3 normal, float index) {
    vec3 below = refract(view, normal, 1.0 / index);
    return vec2(dot(below, s.u), dot(below, s.v)) / max(-dot(below, s.n), 0.22);
}

// Water is a travelling field of surface normals, not a flat colour with circles painted on it.
vec2 waveSlope(vec2 p, float motion, float footprint) {
    if (motion == 0.0) return vec2(0.0);
    float phase = TAU * GameTime;
    vec2 slope = vec2(0.0);
#ifndef GENTLE
    // Slowly advected domain variation breaks up mechanically repeating crossing wave trains.
    vec2 drift = orbit(7.0, 1.8, 0.13);
    float warp = (noise(p * 0.23 + drift) - 0.5) * 2.1;
    float swell = 0.72 + 0.28 * noise(p * 0.11 + orbit(-5.0, 1.2, 0.47));
    slope += vec2(0.94, 0.34) * cos(dot(p, vec2(0.94, 0.34)) * 1.15 - phase * 137.0 + warp) * 0.145 * swell;
    slope += vec2(-0.42, 0.91) * cos(dot(p, vec2(-0.42, 0.91)) * 2.12 + phase * 191.0 + warp * 0.53) * 0.092;
    slope += vec2(0.68, -0.73) * cos(dot(p, vec2(0.68, -0.73)) * 3.47 - phase * 263.0 - warp * 0.82) * 0.047;
    // Capillary waves supply fine, moving silver facets; filter them away before the horizon aliases.
    float medium = 1.0 - smoothstep(0.035, 0.20, footprint);
    float fine = 1.0 - smoothstep(0.014, 0.075, footprint);
    slope += vec2(0.87, 0.49) * cos(dot(p, vec2(0.87, 0.49)) * 9.7 + phase * 463.0 + warp) * 0.028 * medium;
    slope += vec2(-0.18, 0.98) * cos(dot(p, vec2(-0.18, 0.98)) * 17.3 - phase * 617.0 + warp * 1.4) * 0.021 * fine;
    slope += vec2(0.55, -0.84) * cos(dot(p, vec2(0.55, -0.84)) * 28.1 + phase * 809.0 - warp) * 0.012 * fine;
#else
    // The pond and cloud styles remain gentle; polished glass receives another small scale below.
    slope += vec2(0.91, 0.42) * cos(dot(p, vec2(0.91, 0.42)) * 1.35 - phase * 113.0) * 0.043;
    slope += vec2(-0.38, 0.92) * cos(dot(p, vec2(-0.38, 0.92)) * 2.7 + phase * 157.0) * 0.025;
    float fine = 1.0 - smoothstep(0.08, 0.4, footprint);
    slope += vec2(0.65, -0.76) * cos(dot(p, vec2(0.65, -0.76)) * 8.6 - phase * 311.0) * 0.014 * fine;
    slope += vec2(0.24, 0.97) * cos(dot(p, vec2(0.24, 0.97)) * 15.0 + phase * 457.0) * 0.008 * fine;
#endif
    return slope * motion;
}

// Continuous neighbouring cells let expanding rain rings cross tile boundaries without seams.
vec3 rainRings(vec2 p, float rain, float footprint) {
    if (rain < 0.01 || footprint >= 0.16) return vec3(0);
    vec2 point = p * 1.2;
    vec2 cell = floor(point);
    float width = max(0.014, footprint * 1.2);
    vec3 sum = vec3(0);
    for (int y = -1; y <= 1; ++y) {
        for (int x = -1; x <= 1; ++x) {
            vec2 id = cell + vec2(x, y);
            float seed = hash12(id);
            float gain = smoothstep(0.99 - rain * 0.62, 1.06 - rain * 0.62, seed);
            if (gain <= 0.0) continue;
            // Move each impact to a new spot at the end of its life. The cycle closes at midnight.
            float clock = GameTime * 1500.0 + seed * 11.0;
            id += mod(floor(clock), 1500.0) * vec2(3.13, 1.71);
            vec2 delta = point - (cell + vec2(x,y) + 0.18 + 0.64 * vec2(hash12(id + 13.1), hash12(id + 29.7)));
            float life = fract(clock), d = length(delta);
            float r = d - life * 0.51;
            if (abs(r) > 0.10 + 3.0 * width) continue;
            float front = r / width, wake = (r + 0.072) / width;
            float crest = exp(-front * front), trough = exp(-wake * wake);
            gain *= smoothstep(0.01, 0.10, life) * (1.0 - life) * (1.0 - life) * 0.014 / width;
            sum += vec3(delta / max(d, 0.01) * (crest - 0.52 * trough), crest + 0.3 * trough) * gain;
        }
    }
    return sum * (1.0 - smoothstep(0.05, 0.16, footprint));
}

// Camera-matched planar sky reflection: native screen detail rather than a magnified spherical atlas.
uniform sampler2D SkyEnvironment;
#ifdef ENTITY_REFLECTION
uniform sampler2D EntityEnvironment;
#endif
vec3 environment(vec3 direction) {
    vec3 ray = normalize(direction);
    ray.y = -ray.y;
    vec4 clip = ProjMat * ModelViewMat * vec4(ray, 0.0);
    if (clip.w <= 0.0001) return FogColor.rgb;
    // Matches PremiumSkyRenderer.REFLECTION_OVERSCAN.
    vec2 uv = clip.xy / clip.w / (2.0 * 1.4) + 0.5;
    vec4 sky = texture(SkyEnvironment, clamp(uv, vec2(0.0), vec2(1.0)));
    float captured = 1.0 - smoothstep(0.96, 1.0, max(abs(uv.x * 2.0 - 1.0), abs(uv.y * 2.0 - 1.0)));
    return sky.a > 0.5 ? mix(FogColor.rgb, sky.rgb, captured) : FogColor.rgb;
}
// The sky a face mirrors. The capture only holds the sky mirrored in a horizontal plane, so a side face keeps the
// view heading and folds its reflected ray upward: an approximation, but it stays on screen and moves with the view.
vec3 mirroredSky(Surface s, vec3 view, vec3 normal) {
    vec3 ray = reflect(view, normal);
    if (!s.top) {
        vec3 ripple = ray - reflect(view, s.n);
        ray = normalize(vec3(view.x, abs(ray.y) + 0.08, view.z)) + ripple * 0.5;
        ray.y = abs(ray.y);
    }
    return environment(ray);
}
// An even average of the captured sky.
vec3 skyAverage() {
    return (texture(SkyEnvironment, vec2(0.2, 0.5)).rgb + texture(SkyEnvironment, vec2(0.5, 0.5)).rgb
          + texture(SkyEnvironment, vec2(0.8, 0.5)).rgb + texture(SkyEnvironment, vec2(0.5, 0.2)).rgb
          + texture(SkyEnvironment, vec2(0.5, 0.8)).rgb) / 5.0;
}
float fbm(vec2 p) {
    float sum = 0.0, weight = 0.5;
    for (int i = 0; i < 4; ++i) {
        sum += weight * noise(p);
        p = mat2(1.6, 1.2, -1.2, 1.6) * p + 7.3;
        weight *= 0.5;
    }
    return sum / 0.9375;
}
// A thin line at distance d; fw is the pixel footprint in the same units, and lines thinner than a pixel fade.
float thinLine(float d, float width, float fw) {
    fw = max(fw, 1e-4);
    return (1.0 - smoothstep(max(width - fw, 0.0), width + fw, abs(d))) * min(1.0, 1.6 * width / fw);
}
float segment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a, ba = b - a;
    return length(pa - ba * clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0));
}

#ifdef CLOUD_SEA
// One deck of billowing cloud: rgb its colour, a its cover. Lit from one side, with a pale rim where it thins.
vec4 cloudDeck(vec2 q, vec3 shade, vec3 bright) {
    q += (vec2(noise(q * 0.55 + 3.1), noise(q * 0.55 + 17.7)) - 0.5) * 1.1;
    // Small puffs ride on the large shapes, so the edges billow instead of running smooth.
    float d = fbm(q) + (fbm(q * 3.3 + 21.0) - 0.5) * 0.24;
    float cover = smoothstep(0.40, 0.58, d);
    float lit = clamp((d - fbm(q + vec2(0.17, 0.12)) - (fbm(q * 3.3 + 21.0 + vec2(0.30, 0.21)) - 0.5) * 0.24) * 5.0 + 0.45, 0.0, 1.0);
    float crest = smoothstep(0.58, 0.82, d);
    vec3 colour = mix(shade, bright, clamp(lit * 0.80 + crest * 0.35, 0.0, 1.0));
    colour += bright * 0.22 * cover * (1.0 - cover) * 4.0;
    return vec4(colour, cover);
}
// A sea of cloud under the glass, made here from the coordinates of the face itself, so it has no tiles or seams.
// Two decks at different depths slide apart as the camera moves. Its colours come from the sky above it.
vec3 cloudSea(vec2 p, vec2 slant, float motion, float lit) {
    vec3 sky = mix(skyAverage(), FogColor.rgb, 0.35);
    float level = dot(sky, vec3(0.2126, 0.7152, 0.0722));
    vec3 hue = sky / max(level, 0.02);
    // Gaps and shaded sides are deeper, more saturated sky; lit tops run toward white.
    vec3 gap = max(mix(vec3(level), sky, 1.9), vec3(0.0)) * 0.52;
    vec3 shade = max(mix(vec3(level), sky, 1.5), vec3(0.0)) * 0.80;
    vec3 bright = mix(hue * min(level * 1.9 + 0.12, 1.0), vec3(min(level * 2.2 + 0.18, 1.0)), 0.70);
    vec4 far = cloudDeck((p + slant * 2.6) * 0.13 + orbit(3.0, 1.6, 0.2) * motion + 40.0, shade * 0.85, mix(shade, bright, 0.6));
    vec4 near = cloudDeck((p + slant * 1.0) * 0.26 + orbit(-2.0, 2.2, 0.6) * motion, shade, bright);
    vec3 colour = mix(gap, far.rgb, far.a * 0.9);
    // The near deck shades what lies under it.
    colour *= 1.0 - 0.35 * smoothstep(0.25, 0.55, near.a);
    colour = mix(colour, near.rgb, near.a);
    return colour * lit;
}
#endif

#ifdef GILDED_CLOUDS
// A Greek key: x runs along the band in keys, y across it 0..1. The distance to its line, in keys.
float meander(vec2 c) {
    vec2 q = vec2(fract(c.x), c.y);
    float d = abs(q.y - 0.14);
    d = min(d, segment(q, vec2(0.80, 0.14), vec2(0.80, 0.86)));
    d = min(d, segment(q, vec2(0.80, 0.86), vec2(0.24, 0.86)));
    d = min(d, segment(q, vec2(0.24, 0.86), vec2(0.24, 0.48)));
    d = min(d, segment(q, vec2(0.24, 0.48), vec2(0.56, 0.48)));
    return d;
}
// A line winding inward from radius R: the curl of a scroll cloud.
float scroll(vec2 q, float R, float turn) {
    float r = length(q), pitch = R / 2.6;
    float d = abs(fract(r / pitch - turn * atan(q.y, q.x) / TAU) - 0.5) * pitch;
    return r < R ? d : d + (r - R);
}
float arc(vec2 q, float R, float from, float to) {
    float a = atan(q.y, q.x);
    return a > from && a < to ? abs(length(q) - R) : 9.0;
}
// Gold set into the floor, fixed in the world and repeating every 32 blocks: a double ring with a meander band
// at the centre of each cell, scroll clouds at its corners. Distance to the nearest gold line, in blocks.
float gilding(vec2 p) {
    vec2 local = p - (floor(p / 32.0) + 0.5) * 32.0;
    float r = length(local);
    float d = min(min(abs(r - 10.30), abs(r - 10.58)), min(abs(r - 12.42), abs(r - 12.70)));
    d = min(d, min(abs(r - 5.4), abs(r - 5.62)));
    float across = (r - 10.9) / 1.2;
    if (across > -0.2 && across < 1.2) d = min(d, meander(vec2(atan(local.y, local.x) / TAU * 60.0, clamp(across, 0.0, 1.0))) * 1.2);
    // Corners: mirrored left to right, so the motif joins itself across the cell edge.
    vec2 q = p - floor(p / 32.0 + 0.5) * 32.0;
    q.x = abs(q.x);
    d = min(d, scroll(q - vec2(1.55, 0.2), 1.45, 1.0));
    d = min(d, scroll(q - vec2(3.95, -0.75), 1.05, -1.0));
    d = min(d, scroll(q - vec2(2.9, 1.9), 0.85, 1.0));
    d = min(d, abs(length(q - vec2(0.0, 2.3)) - 0.75));
    d = min(d, min(arc(q - vec2(6.2, 2.4), 3.6, -2.75, -1.25), arc(q - vec2(6.2, 2.4), 3.85, -2.75, -1.25)));
    d = min(d, min(arc(q - vec2(4.6, -5.2), 3.5, 0.9, 2.3), arc(q - vec2(4.6, -5.2), 3.75, 0.9, 2.3)));
    return d;
}
#endif

#ifdef GOLDEN_RINGS
// The feet of the player relative to the camera, written by GroundMaterialTexture into texels 2 and 3.
vec3 feetPosition() {
    vec3 hi = texelFetch(GroundSettings, ivec2(2, 0), 0).rgb, lo = texelFetch(GroundSettings, ivec2(3, 0), 0).rgb;
    return (hi * 255.0 * 256.0 + lo * 255.0) / 65535.0 * 128.0 - 64.0;
}
#endif

#ifdef LOTUS
vec3 iridescent(float x) {
    vec3 colour = mix(vec3(0.66, 0.36, 1.0), vec3(0.16, 0.86, 1.0), 0.5 + 0.5 * sin(x));
    return mix(colour, vec3(0.22, 1.0, 0.62), smoothstep(0.55, 1.0, 0.5 + 0.5 * sin(x * 1.7 + 2.0)));
}
// One ring of n pointed petals of length R round the origin. x: distance to the edge of the petal in blocks,
// negative inside; y: 0 on its midrib to 1 at its edge; z: 0 at the heart to 1 at the tip.
vec3 petals(vec2 local, float n, float R, float turn) {
    float r = length(local), sector = TAU / n;
    float a = (fract((atan(local.y, local.x) + turn) / sector) - 0.5) * sector;
    float x = clamp(r / R, 0.0, 1.0);
    float half_ = 0.46 * sector * pow(sin(3.14159 * pow(x, 0.62)), 0.85);
    float e = (abs(a) - half_) * r;
    if (r > R) e = max(e, r - R);
    return vec3(e, abs(a) / max(half_, 1e-3), x);
}
// A flower laid over what is under it: glass petals with lit iridescent edges and fine ribs. a: how much it covers.
vec4 glassFlower(vec2 local, float n, float R, float turn, float fw, float phase) {
    vec3 leaf = petals(local, n, R, turn);
    float inside = 1.0 - smoothstep(-fw, fw, leaf.x);
    vec3 hue = iridescent(phase + leaf.z * 3.0 + atan(local.y, local.x) * 2.0);
    float edge = thinLine(leaf.x, 0.028, fw) + exp(-leaf.x * leaf.x * 60.0) * 0.30 * step(leaf.x, 0.02);
    float ribs = thinLine((fract(leaf.y * 4.0) - 0.5) * 0.25 * R * leaf.z, 0.012, fw) * inside * leaf.z * (1.0 - leaf.z) * 2.0;
    // Petals are clear at the heart and milky toward the edge and tip.
    float milk = inside * (0.10 + 0.30 * leaf.y * leaf.y + 0.18 * leaf.z);
    return vec4(hue * (edge * 0.95 + ribs * 0.40), milk);
}
#endif

#ifdef DUNES
// 0..1 across the dune field; crests run along its 0.5 contour.
float duneField(vec2 p) {
    vec2 q = p * 0.085;
    q += (vec2(noise(q * 0.7 + 4.0), noise(q * 0.7 + 21.0)) - 0.5) * 1.7;
    return noise(q) * 0.68 + noise(q * 2.1 + 9.0) * 0.32;
}
float duneHeight(float field) { return 1.0 - abs(2.0 * field - 1.0); }
#endif

#ifdef BOREALIS
// The foot of a curtain is a narrow luminous fold. Rays rise from it and disperse
// on one side only. Two refracted depths give the folds different parallax.
vec3 curtain(vec2 q, float motion, float fw, float phase) {
    float t = GameTime * TAU;
    float x = q.x + 0.72 * motion * sin(t * 11.0 + phase);
    float bend = 1.53 * sin(x * 0.48 + phase) + 0.51 * sin(x * 1.14 + phase * 3.0)
               + 0.18 * sin(x * 2.71 + motion * sin(t * 27.0 + phase));
    float h = (fract((q.y + bend) / 8.0 + 0.35) - 0.35) * 8.0;
    float side = smoothstep(-0.15, 0.18, h);
    float falloff = exp(-abs(h) * mix(3.9, 0.95, side));
    float strands = noise(vec2(x * 8.0, phase + 0.27 * h));
    strands = mix(strands, 0.5, smoothstep(0.035, 0.21, fw));
    float silk = 0.45 + 0.78 * strands + 0.21 * sin(x * 3.1 + phase);
    float fold = 0.22 + 0.78 * smoothstep(0.12, 0.85, noise(q * vec2(0.28, 0.11) + 7.0));
    vec3 hue = mix(vec3(0.06, 0.94, 0.69), vec3(0.34, 0.21, 0.95),
                   smoothstep(-0.2, 1.82, h + 0.62 * sin(0.57 * x + phase)));
    float hem = thinLine(h, 0.042, fw * 1.3);
    return (hue * falloff * silk + vec3(0.37, 0.94, 0.89) * hem * 0.45) * fold
         * (1.0 - smoothstep(0.35, 1.65, fw));
}
vec3 stars(vec2 p, float fw, float motion) {
    vec2 cell = floor(p);
    float seed = hash12(cell);
    vec2 v = fract(p) - 0.2 - 0.6 * vec2(hash12(cell + 71.9), hash12(cell - 12.1));
    float twinkle = 0.78 + 0.22 * motion * sin(TAU * (seed + GameTime * (27.0 + floor(seed * 29.0))));
    float core = thinLine(length(v), 0.009 + 0.015 * seed, fw);
    float crossLight = exp(-min(abs(v.x), abs(v.y)) * 105.0 - length(v) * 15.0);
    return vec3(0.79, 0.95, 1.0) * (core + step(0.94, seed) * crossLight) * twinkle
         * smoothstep(0.58, 0.96, seed) * (1.0 - smoothstep(0.035, 0.16, fw));
}
#endif

#if defined(FROZEN_LAKE) || defined(KINTSUGI)
// x: distance to the nearest cell border, y: a hash of the nearest cell (one frozen plate).
vec2 cracks(vec2 p, float seed) {
    vec2 cell = floor(p), f = fract(p);
    vec2 nearest = vec2(0.0), plate = vec2(0.0);
    float best = 8.0;
    for (int y = -1; y <= 1; ++y) for (int x = -1; x <= 1; ++x) {
        vec2 id = cell + vec2(x, y);
        vec2 r = vec2(x, y) + vec2(hash12(id + seed), hash12(id + seed + 17.3)) - f;
        float d = dot(r, r);
        if (d < best) { best = d; nearest = r; plate = id; }
    }
    float border = 8.0;
    for (int y = -1; y <= 1; ++y) for (int x = -1; x <= 1; ++x) {
        vec2 id = cell + vec2(x, y);
        vec2 r = vec2(x, y) + vec2(hash12(id + seed), hash12(id + seed + 17.3)) - f;
        vec2 gap = r - nearest;
        if (dot(gap, gap) > 1e-5) border = min(border, dot(0.5 * (nearest + r), normalize(gap)));
    }
    return vec2(border, hash12(plate + seed + 5.1));
}

// A thin line along cell borders; fw is the pixel footprint in cell units, and lines thinner than a pixel fade.
float crackLine(float border, float width, float fw) {
    fw = max(fw, 1e-4);
    return (1.0 - smoothstep(width - fw, width + fw, border)) * min(1.0, width / fw);
}

#endif

#ifdef FROZEN_LAKE
const vec2 FLOW = vec2(0.83, 0.557);
// Air frozen into the ice: sparse rings with a bright fleck on one side.
float bubbles(vec2 p, float seed, float fw) {
    vec2 cell = floor(p), f = fract(p);
    vec2 centre = 0.22 + 0.56 * vec2(hash12(cell + seed), hash12(cell + seed + 7.1));
    float radius = mix(0.05, 0.15, hash12(cell + seed + 2.3));
    float d = length(f - centre);
    float w = max(0.02, fw);
    float offset = (d - radius) / w;
    float rim = exp(-offset * offset);
    float fleck = 1.0 - smoothstep(0.0, radius * 0.45, length(f - centre + radius * 0.35));
    return step(0.72, hash12(cell + seed + 11.9)) * (rim * 0.8 + fleck * 0.5) * (1.0 - smoothstep(0.15, 0.5, fw));
}

float streaks(vec2 p) {
    vec2 q = vec2(dot(p, FLOW), dot(p, vec2(-FLOW.y, FLOW.x)));
    q.y += (noise(q * 0.15) - 0.5) * 2.4;
    return noise(vec2(q.x * 0.35, q.y * 1.9)) * 0.62 + noise(vec2(q.x * 0.8, q.y * 4.3) + 9.2) * 0.38;
}
// Streaks stretched along the flow, advected in two half-period-shifted phases that cross-fade: the current
// loops without ever jumping, and its 5-second period divides GameTime's cycle.
float current(vec2 p, float motion) {
    float t = GameTime * 240.0;
    float a = fract(t), b = fract(t + 0.5);
    float travel = 2.4 * (0.2 + motion);
    float wa = 1.0 - abs(1.0 - 2.0 * a);
    float mixed = streaks(p - FLOW * a * travel) * wa + streaks(p - FLOW * b * travel + vec2(13.7, 4.1)) * (1.0 - wa);
    // Averaging two uncorrelated fields flattens contrast mid-blend; restore it.
    return (mixed - 0.5) / sqrt(wa * wa + (1.0 - wa) * (1.0 - wa)) + 0.5;
}

vec4 frozenLake(Surface face) {
    float light = vertexColor.r, mist = vertexColor.b, motion = vertexColor.a;
    vec2 p = worldUV;
    float footprint = max(length(dFdx(p)), length(dFdy(p)));
    float fine = 1.0 - smoothstep(0.03, 0.2, footprint);
    float lit = 0.25 + 0.75 * light;
    vec3 view = normalize(relativePosition);
    // Wind-polished, not flat: a faint low swell in the top surface.
    vec2 swell = (vec2(noise(p * 0.9), noise(p * 0.9 + 31.7)) - 0.5) * 0.07;
    vec3 normal = bent(face, swell);
    vec2 slant = parallax(face, view, normal, 1.31);

    // Bottom: dark water 1.5 blocks down, lighter streaks drifting with the current.
    vec2 pw = p + slant * 1.5;
    float flow = current(pw, motion);
    vec3 color = mix(vec3(0.006, 0.022, 0.040), vec3(0.040, 0.120, 0.150), smoothstep(0.25, 0.85, flow));
    float caustic = pow(max(0.0, cos(dot(pw, vec2(0.71, 0.33)) * 2.3 - TAU * GameTime * 97.0 + flow * 3.0)
                               * cos(dot(pw, vec2(-0.26, 0.88)) * 3.1 + TAU * GameTime * 131.0)), 10.0);
    color += vec3(0.20, 0.42, 0.50) * caustic * 0.09 * fine * (0.4 + 0.6 * motion);
    color *= lit;

    // The slab: a blue body, plates of slightly different clarity, finer fractures and bubbles at two depths.
    vec3 iceTint = vec3(0.42, 0.62, 0.70) * lit;
    color = mix(color, iceTint * 0.35, 0.18);
    vec2 mid = cracks((p + slant * 0.6) * 0.65, 41.0);
    color = mix(color, iceTint * (0.8 + 0.4 * mid.y), 0.08 + 0.07 * mid.y);
    color += vec3(0.55, 0.72, 0.80) * lit * crackLine(mid.x, 0.012, footprint * 0.65) * 0.22;
    float deepBubbles = bubbles((p + slant * 0.75) * 2.2, 3.0, footprint * 2.2);
    float shallowBubbles = bubbles((p + slant * 0.25) * 3.4, 19.0, footprint * 3.4);
    color += vec3(0.62, 0.78, 0.86) * lit * (deepBubbles * 0.14 + shallowBubbles * 0.24);
    // The big surface cracks run down through the slab as sheets that catch the light from the side.
    float sheets = 0.0;
    for (int i = 0; i < 5; ++i) {
        float depth = (float(i) + 0.5) * 0.18;
        sheets += crackLine(cracks((p + slant * depth) * 0.24, 0.0).x, 0.018, footprint * 0.24) * (1.0 - depth * 0.8);
    }
    color += vec3(0.70, 0.84, 0.92) * lit * sheets * 0.13;

    // Top surface: a faint mirror, frost drifts that gather along the cracks, and the white cracks themselves.
    vec2 top = cracks(p * 0.24, 0.0);
    float facing = clamp(dot(-view, normal), 0.0, 1.0);
    float fresnel = pow(1.0 - facing, 5.0);
    vec3 reflected = mirroredSky(face, view, normal);
#ifdef ENTITY_REFLECTION
    vec2 entityUV = gl_FragCoord.xy / vec2(textureSize(EntityEnvironment, 0));
    entityUV.x = 1.0 - entityUV.x;
    vec4 entity = texture(EntityEnvironment, clamp(entityUV, vec2(0.0), vec2(1.0)));
    if (face.top) reflected = mix(reflected, entity.rgb, entity.a);
#endif
    color = mix(color, reflected, (0.05 + fresnel * 0.62) * reflectionStrength());
    float frost = smoothstep(0.55, 0.85, noise(p * 0.18 + 7.0) * 0.6 + noise(p * 0.7) * 0.4) * 0.5;
    frost = max(frost, (1.0 - smoothstep(0.0, 0.14, top.x)) * 0.32);
    vec3 snow = mix(vec3(0.80, 0.87, 0.93), reflected, 0.25 * reflectionStrength()) * lit * 0.85;
    color = mix(color, snow, frost);
    color = mix(color, vec3(0.88, 0.94, 0.98) * lit, crackLine(top.x, 0.02, footprint * 0.24) * 0.85);
    // Frost crystals glint as the view sweeps across them.
    vec2 grain = floor(p * 18.0);
    float facet = hash12(grain * 1.7 + floor((vec2(dot(view, face.u), dot(view, face.v)) + hash12(grain + 3.1)) * 9.0) * 31.7);
    float glint = step(0.985, facet) * (1.0 - smoothstep(0.0, 0.35, length(fract(p * 18.0) - 0.5)));
    color += vec3(0.9, 0.95, 1.0) * glint * frost * 1.6 * light * (1.0 - smoothstep(0.01, 0.05, footprint));

    float dist = length(relativePosition);
    color = mix(color, neutral(FogColor.rgb), mist * 0.42 * smoothstep(9.0, 55.0, dist));
    return apply_fog(vec4(tintGround(color), 1.0), fog_spherical_distance(relativePosition), fog_cylindrical_distance(relativePosition),
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor) * ColorModulator;
}
#endif

void main() {
    Surface face = surface();
#ifdef FROZEN_LAKE
    vec4 lakeOut = frozenLake(face);
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, lakeOut.a);
    #elif defined(OIT_ACCUMULATE)
    fragColor = sampleColorForAccumulation(lakeOut);
    #else
    fragColor = lakeOut;
    #endif
    return;
#endif
#ifdef OPEN_SKY
    // Open sky: the floor shows only the sky, as if you stood over nothing. It stays an opaque surface over the
    // real blocks, so nothing under the floor shows through it. Directions the sky capture missed (looking
    // steeply down) take its nearest edge instead of the dark fog colour, and no fog is added: fogging the far
    // floor drew a dark band where it met the real sky.
    // The capture is drawn with this camera and already holds, at each pixel, the sky mirrored about that
    // pixel's own view ray: so the floor looks up its own place on screen, which is always captured.
    vec3 ray = normalize(relativePosition);
    vec4 clip = ProjMat * ModelViewMat * vec4(ray, 0.0);
    vec2 toward = clip.w > 0.0001 ? clip.xy / clip.w / (2.0 * 1.4) : vec2(9.0);
    vec4 sample = texture(SkyEnvironment, clamp(toward + 0.5, vec2(0.002), vec2(0.998)));
    vec3 captured = sample.rgb;
    // Outside the capture, an even average of the captured sky (stretched edge pixels would streak).
    vec3 average = skyAverage();
    float outside = smoothstep(0.4, 0.5, max(abs(toward.x), abs(toward.y)));
    vec4 skyOut = vec4(tintGround(mix(captured, average, outside)), 1.0) * ColorModulator;
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, skyOut.a);
    #elif defined(OIT_ACCUMULATE)
    fragColor = sampleColorForAccumulation(skyOut);
    #else
    fragColor = skyOut;
    #endif
    return;
#endif
    float light = vertexColor.r, rain = face.top ? vertexColor.g : 0.0, mist = vertexColor.b;
    // Surface alpha carries the motion amount the user chose; every material remains opaque over its block.
    float motion = vertexColor.a;
    vec2 p = worldUV;
    float footprint = max(length(dFdx(p)), length(dFdy(p)));
    float lit = 0.25 + 0.75 * light;
    vec2 slope = waveSlope(p, motion, footprint);
    vec3 rings = rainRings(p, rain, footprint);
#ifdef GLASS_MIRROR
    slope *= 0.035;
#elif defined(KINTSUGI)
    slope *= 0.08;
#elif defined(BOREALIS)
    slope *= 0.31;
#elif defined(SAKURA)
    slope *= 0.6;
#elif defined(CLOUD_SEA) || defined(LOTUS)
    slope *= 0.22;
#elif defined(GOLDEN_RINGS)
    slope *= 0.10;
#elif defined(DUNES)
    // The glass follows the dunes: their slope tilts the mirror, a crease along every crest.
    float field = duneField(p), height = duneHeight(field);
    vec2 duneSlope = vec2(duneHeight(duneField(p + vec2(0.3, 0.0))) - duneHeight(duneField(p - vec2(0.3, 0.0))),
                          duneHeight(duneField(p + vec2(0.0, 0.3))) - duneHeight(duneField(p - vec2(0.0, 0.3)))) / 0.6;
    slope = slope * 0.08 - duneSlope * 1.5;
#endif
    vec3 normal = bent(face, slope + rings.xy * 0.14);
    vec3 view = normalize(relativePosition);
    float facing = clamp(dot(-view, normal), 0.0, 1.0);
    float fresnel = pow(1.0 - facing, 4.0);
    vec3 reflected = mirroredSky(face, view, normal);
    // Blue-green absorption makes the foreground read as deep water while grazing angles mirror sky.
    float current = noise(p * 0.31 + orbit(11.0, 1.4, 0.21));
    vec3 deep = mix(vec3(0.014, 0.038, 0.052), vec3(0.024, 0.065, 0.079), current) * (0.25 + light * 0.75);
    float reflectivity = 0.32 + fresnel * 0.66;
    // Light the material gives off itself, added over the reflection.
    vec3 emissive = vec3(0.0);
#ifdef GLASS_MIRROR
    // A faint cool absorption tint under a nearly flat mirror gives the glass its thickness cue.
    deep = vec3(0.055, 0.16, 0.18) * (0.22 + light * 0.78);
    reflectivity = 0.80 + fresnel * 0.19;
#elif defined(BOREALIS)
    vec2 ray = parallax(face, view, normal, 1.38);
    mat2 turn = mat2(0.94, 0.342, -0.342, 0.94);
    vec2 under = turn * (p + ray * 0.56);
    float cloud = fbm(under * 0.19 + orbit(3.0, 0.8, 0.2) * motion);
    deep = mix(vec3(0.008, 0.023, 0.071), vec3(0.105, 0.082, 0.26), cloud * cloud) * lit;
    vec3 close = curtain(under, motion, footprint, 0.3);
    vec3 farGlow = curtain(turn * (p + ray * 1.98) * vec2(0.65, 0.78) + 4.5, motion, footprint, 3.8);
    emissive = (close * 0.84 + farGlow.brg * vec3(0.35, 0.19, 0.53)
              + stars((p + ray * 2.7) * 1.28, footprint * 1.28, motion)) * (0.65 + 0.35 * lit) * (1.0 - 0.72 * fresnel);
    reflectivity = 0.13 + fresnel * 0.68;
#elif defined(KINTSUGI)
    // Smoked porcelain under a clear glaze. Warp the joins just enough to break up
    // straight cell edges and put a fine highlight on the raised gold lacquer.
    vec2 q = p * 0.22;
    vec2 drag = vec2(noise(q * 2.4), noise(q * 2.4 + 17.0)) - 0.5;
    vec2 plate = cracks(q + drag * 0.17 + (noise(q * 11.0) - 0.5) * 0.023, 15.0);
    vec2 glaze = (p + parallax(face, view, normal, 1.56) * 0.13) * vec2(0.16, 0.64);
    float grain = fbm(glaze + drag * 1.8);
    float thread = pow(max(0.0, 1.0 - abs(grain * 2.0 - 1.0)), 15.0);
    deep = mix(vec3(0.035, 0.029, 0.045), vec3(0.12, 0.16, 0.19), plate.y * 0.48 + grain * 0.52);
    deep = (deep + vec3(0.087, 0.061, 0.046) * thread) * lit;
    float seam = crackLine(plate.x, 0.006 + 0.006 * grain, footprint * 0.28);
    float bevel = crackLine(abs(plate.x - 0.006), 0.002, footprint * 0.25);
    float sheen = pow(0.5 + 0.5 * sin(dot(p, vec2(1.71, 0.94)) + 6.0 * facing + drag.y * 5.0), 4.0);
    vec3 gold = mix(vec3(0.75, 0.34, 0.085), vec3(1.0, 0.86, 0.49), 0.3 + 0.7 * sheen);
    deep = mix(deep, gold * (0.4 + 0.52 * lit), seam);
    emissive = gold * (seam * 0.18 + bevel * (0.25 + 0.64 * sheen) + exp(-plate.x * 32.0) * 0.11);
    reflectivity = (0.12 + fresnel * 0.63) * (1.0 - seam * 0.78);
#elif defined(SAKURA)
    deep = vec3(0.045, 0.16, 0.145) * (0.22 + light * 0.78);
    reflectivity = 0.34 + fresnel * 0.63;
#elif defined(CLOUD_SEA)
    // The clouds are the picture; the glass over them only adds a faint mirror, stronger at grazing angles.
    deep = cloudSea(p, parallax(face, view, normal, 1.2), motion, lit);
    reflectivity = 0.05 + fresnel * 0.40;
#ifdef GILDED_CLOUDS
    float gilt = gilding(p);
    float goldLine = thinLine(gilt, 0.050, footprint);
    vec3 gold = vec3(1.0, 0.76, 0.36);
    deep = mix(deep, gold * (0.45 + 0.4 * lit), goldLine * 0.85);
    reflectivity *= 1.0 - goldLine * 0.6;
    emissive = gold * (goldLine * 0.42 + exp(-gilt * gilt * 14.0) * 0.16) * (1.0 - smoothstep(0.25, 0.9, footprint));
#endif
#elif defined(GOLDEN_RINGS)
    // Dark violet glass over a veined, marbled depth.
    vec2 under = p + parallax(face, view, normal, 1.45) * 0.55;
    vec2 warped = under * 0.16 + (vec2(noise(under * 0.21 + 5.0), noise(under * 0.21 + 31.0)) - 0.5) * 1.9;
    float marble = fbm(warped);
    float vein = pow(1.0 - abs(2.0 * marble - 1.0), 9.0) + 0.6 * pow(1.0 - abs(2.0 * fbm(warped * 2.3 + 11.0) - 1.0), 12.0);
    deep = (mix(vec3(0.020, 0.008, 0.050), vec3(0.070, 0.028, 0.150), marble) + vec3(0.40, 0.17, 0.80) * vein * 0.33) * lit;
    reflectivity = 0.16 + fresnel * 0.60;
    emissive = vec3(0.30, 0.12, 0.62) * vein * 0.06;
    // Rings leave the feet of the player and spread outward, each thinning and fading as it goes. Measured in
    // three dimensions, so a ring that reaches an edge carries on down the side.
    vec3 fromFeet = relativePosition - feetPosition();
    float reach = length(fromFeet);
    // 0.25 rings a second: a whole number over the 20-minute GameTime cycle, so the wrap is seamless.
    float wave = sqrt(reach) * 1.55 - GameTime * 300.0;
    float spacing = 1.55 * 0.5 / sqrt(max(reach, 0.05));
    float off = (fract(wave) - 0.5) / spacing;
    float glint = 0.40 + 0.60 * pow(0.5 + 0.5 * sin(atan(fromFeet.z, fromFeet.x) * 2.0 + floor(wave) * 2.4 + GameTime * TAU * 9.0), 2.0);
    float fade = smoothstep(0.25, 1.1, reach) * exp(-reach * 0.075);
    float ringLine = thinLine(off, 0.017 + reach * 0.0012, footprint) * fade;
    emissive += vec3(1.0, 0.72, 0.30) * (ringLine * glint * 1.5 + exp(-off * off * 28.0) * fade * glint * 0.20)
              + vec3(1.0, 0.93, 0.74) * ringLine * glint * glint * 0.5;
#elif defined(LOTUS)
    // Lilac glass, milky in slow drifts, over flowers of glass petals fixed in the world every 24 blocks.
    vec2 under = p + parallax(face, view, normal, 1.3) * 0.35;
    vec3 sky = mix(skyAverage(), FogColor.rgb, 0.35);
    float drift = fbm(under * 0.06 + orbit(2.0, 0.8, 0.3) * motion);
    deep = mix(mix(vec3(0.22, 0.19, 0.42), vec3(0.50, 0.44, 0.74), drift), sky, 0.25) * lit;
    reflectivity = 0.26 + fresnel * 0.55;
    vec2 cell = under - (floor(under / 24.0) + 0.5) * 24.0, between = under - floor(under / 24.0 + 0.5) * 24.0;
    float phase = hash12(floor(under / 24.0)) * TAU + GameTime * TAU * 6.0;
    vec4 flower = glassFlower(cell, 8.0, 11.3, 0.0, footprint, phase);
    vec3 veins = flower.rgb; float milk = flower.a;
    flower = glassFlower(cell, 8.0, 7.6, TAU / 16.0, footprint, phase + 1.7);
    veins = veins * (1.0 - flower.a) + flower.rgb; milk = max(milk, flower.a);
    flower = glassFlower(cell, 6.0, 4.0, 0.4, footprint, phase + 3.1);
    veins = veins * (1.0 - flower.a) + flower.rgb; milk = max(milk, flower.a);
    flower = glassFlower(between, 6.0, 5.6, 0.2, footprint, phase + 4.4);
    veins += flower.rgb; milk = max(milk, flower.a);
    deep = mix(deep, vec3(0.86, 0.82, 1.0) * lit, milk * 0.55);
    emissive = veins * (0.55 + 0.25 * lit);
    // Sparkles: sparse points that twinkle in and out.
    vec2 grain = floor(under * 0.8);
    vec2 at = fract(under * 0.8) - 0.25 - 0.5 * vec2(hash12(grain + 3.7), hash12(grain + 9.1));
    float twinkle = pow(0.5 + 0.5 * sin(GameTime * TAU * (60.0 + floor(hash12(grain + 1.3) * 60.0)) + hash12(grain) * TAU), 4.0);
    float star = step(0.80, hash12(grain + 5.5)) * exp(-dot(at, at) * 260.0) * twinkle;
    emissive += iridescent(hash12(grain + 7.7) * 9.0) * star * 1.3 * (1.0 - smoothstep(0.08, 0.35, footprint));
    // A few small pale lotus flowers lying on the glass.
    vec2 bed = floor(p / 7.0);
    vec2 bloom = p - (bed + 0.3 + 0.4 * vec2(hash12(bed + 2.2), hash12(bed + 6.6))) * 7.0;
    float bloomR = length(bloom) / 0.62, bloomA = atan(bloom.y, bloom.x) + hash12(bed) * TAU;
    float outer = 1.0 - smoothstep(-0.06, 0.06, bloomR - (0.55 + 0.45 * pow(abs(cos(bloomA * 4.0)), 0.7)));
    float inner = 1.0 - smoothstep(-0.06, 0.06, bloomR - 0.62 * (0.5 + 0.5 * pow(abs(sin(bloomA * 4.0)), 0.7)));
    float lotus = step(0.62, hash12(bed + 4.4)) * max(outer, inner);
    vec3 petal = mix(vec3(0.96, 0.80, 0.94), vec3(1.0, 0.97, 1.0), inner) * (1.0 - 0.25 * smoothstep(0.2, 1.0, bloomR) * (1.0 - inner));
    petal = mix(petal, vec3(1.0, 0.86, 0.45), 1.0 - smoothstep(0.10, 0.20, bloomR));
    deep = mix(deep, petal * lit, lotus);
    reflectivity *= 1.0 - lotus * 0.85;
    emissive = emissive * (1.0 - lotus) + petal * lotus * 0.22;
#elif defined(DUNES)
    // Red glass dunes: dark in the troughs, lit on the slope that faces the light, glowing along every crest.
    float slopeLight = clamp(0.5 - dot(duneSlope, vec2(0.62, 0.48)) * 1.9, 0.0, 1.0);
    deep = mix(vec3(0.050, 0.003, 0.010), vec3(0.74, 0.060, 0.075), smoothstep(0.0, 1.0, height * 0.40 + slopeLight * 0.60)) * lit;
    reflectivity = 0.05 + fresnel * 0.38;
    // Fine ripples run along the contours of the dune, parallel to its crest.
    float ripple = pow(0.5 + 0.5 * sin(field * TAU * 44.0), 6.0) * (1.0 - smoothstep(0.15, 0.6, fwidth(field) * 44.0))
                 * (0.30 + 0.70 * slopeLight) * (1.0 - height * 0.6);
    float crest = pow(height, 42.0) + 0.16 * pow(height, 9.0);
    emissive = vec3(1.0, 0.30, 0.22) * (crest * (0.75 + 0.25 * lit) + ripple * 0.16) + vec3(1.0, 0.80, 0.66) * pow(height, 120.0) * 0.6;
#endif
#ifdef ENTITY_REFLECTION
    vec2 entityUV = gl_FragCoord.xy / vec2(textureSize(EntityEnvironment, 0));
    entityUV.x = 1.0 - entityUV.x;
    vec4 entity = texture(EntityEnvironment, clamp(entityUV, vec2(0.0), vec2(1.0)));
    if (face.top) reflected = mix(reflected, entity.rgb, entity.a);
#endif
    vec3 color = mix(deep, reflected, reflectivity * reflectionStrength()) + emissive;
#ifdef SAKURA
    // Caustic light travels with two crossing wave systems instead of covering the floor uniformly.
    float ribbon = pow(max(0.0, cos(dot(p, vec2(0.74, 0.25)) * 2.6 - TAU * GameTime * 127.0)
                                    * cos(dot(p, vec2(-0.17, 0.91)) * 3.9 + TAU * GameTime * 173.0)), 14.0);
    ribbon *= (1.0 - smoothstep(0.10, 0.5, footprint)) * motion;
    color += vec3(0.24, 0.49, 0.36) * ribbon * 0.10 * light;
#endif
#ifndef GENTLE
    // Extra sparkle comes only from bright parts of the actual reflected sky, never a fake lamp.
    float reflectedLuminance = dot(reflected, vec3(0.2126, 0.7152, 0.0722));
    float glint = pow(clamp((reflectedLuminance - 0.58) / 0.42, 0.0, 1.0), 3.0);
    color += reflected * glint * reflectionStrength() * 0.20 * (0.35 + 0.65 * motion);
#endif
    color += vec3(0.74, 0.82, 0.91) * rings.z * 0.31 * (0.35 + light * 0.65);
    float dist = length(relativePosition);
    vec3 haze = neutral(FogColor.rgb);
#ifdef SAKURA
    haze = mix(haze, vec3(0.28, 0.26, 0.29), 0.24 * light);
#endif
    // Preserve the foreground reflection; haze gradually takes over near the arena horizon.
    color = mix(color, haze, mist * 0.42 * smoothstep(9.0, 55.0, dist));
    vec4 base = vec4(tintGround(color), 1.0) * ColorModulator;
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, base.a);
    #else
    #ifdef OIT_ACCUMULATE
    base = sampleColorForAccumulation(base);
    vec4 fogColor = vec4(FogColor.rgb * base.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif
    fragColor = apply_fog(base, fog_spherical_distance(relativePosition), fog_cylindrical_distance(relativePosition),
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
    #endif
}
#endif
