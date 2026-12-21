#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 tint;
layout(location = 3) in vec3 localPosition;
layout(location = 4) flat in int packedData;
layout(location = 5) flat in vec3 secondColor;
layout(location = 6) in vec3 eyeRay;
layout(location = 7) flat in vec3 shellNormal;

uniform sampler2D Sampler0;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

// Must match AuraRenderer.
#define FLAMES 1
#define LIGHTNING 2
#define PULSE 4
const vec3 HALF[6] = vec3[6](vec3(.25, .25, .25), vec3(.25, .375, .125), vec3(.125, .375, .125), vec3(.125, .375, .125), vec3(.125, .375, .125), vec3(.125, .375, .125));
const float SLIM_ARM_HALF = 0.09375;
// Must match AuraPoseTexture.
const int HEADER_TEXELS = 7, TEXELS_PER_PART = 6;
const float AXIS_RANGE = 2.0, OFFSET_RANGE = 8.0;
const int QUAD_BASE = 43, TEXELS_PER_QUAD = 9, MAX_QUADS = 80;

vec2 raw16(int x, int row) {
    vec4 t = texelFetch(Sampler0, ivec2(x, row), 0) * 255.0;
    return round(vec2(t.r * 256.0 + t.g, t.b * 256.0 + t.a));
}
vec2 fixed2(vec2 raw, vec2 range) { return (raw / 65535.0 * 2.0 - 1.0) * range; }

float hash31(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}
float noise3(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash31(i), hash31(i + vec3(1, 0, 0)), f.x), mix(hash31(i + vec3(0, 1, 0)), hash31(i + vec3(1, 1, 0)), f.x), f.y),
               mix(mix(hash31(i + vec3(0, 0, 1)), hash31(i + vec3(1, 0, 1)), f.x), mix(hash31(i + vec3(0, 1, 1)), hash31(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}
float fbm(vec3 p) {
    return noise3(p) * 0.55 + noise3(p * 2.07 + 11.3) * 0.3 + noise3(p * 4.3 + 5.1) * 0.15;
}
float sdBox(vec3 p, vec3 b) {
    vec3 q = abs(p) - b;
    return length(max(q, vec3(0.0))) + min(max(q.x, max(q.y, q.z)), 0.0);
}
// Squared distance between the ray o + t*dir (t >= 0, dir normalised) and the segment ab.
float raySegment2(vec3 o, vec3 dir, vec3 a, vec3 b, out float t) {
    vec3 ab = b - a, ao = o - a;
    float e = dot(ab, ab), f = dot(ab, ao), c = dot(dir, ao), along = dot(dir, ab);
    float denom = e - along * along;
    float s = denom > 1e-8 ? clamp((f - along * c) / denom, 0.0, 1.0) : 0.0;
    t = along * s - c;
    if (t < 0.0) {
        t = 0.0;
        s = e > 1e-10 ? clamp(f / e, 0.0, 1.0) : 0.0;
    }
    vec3 gap = ao + dir * t - ab * s;
    return dot(gap, gap);
}
bool rayTriangle(vec3 o, vec3 dir, vec3 a, vec3 b, vec3 c) {
    vec3 e1 = b - a, e2 = c - a, p = cross(dir, e2);
    float det = dot(e1, p);
    if (abs(det) < 1e-9) return false;
    vec3 from = o - a;
    float u = dot(from, p) / det;
    if (u < 0.0 || u > 1.0) return false;
    vec3 q = cross(from, e1);
    float v = dot(dir, q) / det;
    return v >= 0.0 && u + v <= 1.0 && dot(e2, q) / det > 0.0;
}

void main() {
    int flags = packedData & 15;
    int row = (packedData >> 4) & 31;
    float radius = float((packedData >> 9) & 63) / 32.0;

    int shown = int(raw16(0, row).y);
    vec3 toEye;
    for (int axis = 0; axis < 3; axis++) {
        vec2 xy = fixed2(raw16(1 + axis * 2, row), vec2(AXIS_RANGE));
        float z = fixed2(raw16(2 + axis * 2, row), vec2(AXIS_RANGE)).x;
        toEye[axis] = dot(vec3(xy, z), eyeRay);
    }
    if (dot(shellNormal, toEye) > 0.0) discard;
    toEye = normalize(toEye);
    bool slim = (shown & 128) != 0;

    // For every part: walk the ray and find where it passes closest. The nearest part of all sets the glow, so the
    // parts join into one field around the silhouette instead of each drawing a halo of its own.
    float d = 1e3, along = 0.0;
    for (int part = 0; part < 6 && d > -0.016; part++) {
        if ((shown & (1 << part)) == 0) continue;
        vec3 half_ = HALF[part];
        if (slim && (part == 2 || part == 3)) half_.x = SLIM_ARM_HALF;
        mat3 turn;
        vec3 offset;
        for (int axis = 0; axis < 3; axis++) {
            int x = HEADER_TEXELS + part * TEXELS_PER_PART + axis * 2;
            vec2 a = fixed2(raw16(x, row), vec2(AXIS_RANGE));
            vec2 b = fixed2(raw16(x + 1, row), vec2(AXIS_RANGE, OFFSET_RANGE));
            turn[0][axis] = a.x; turn[1][axis] = a.y; turn[2][axis] = b.x;
            offset[axis] = b.y;
        }
        vec3 from = turn * localPosition + offset, dir = turn * toEye;
        // Intersect the expanded box first. Most rays miss most limbs, especially with wings.
        vec3 inv = 1.0 / mix(vec3(1e-7), dir, greaterThan(abs(dir), vec3(1e-7)));
        vec3 mid = -from * inv;
        vec3 span = (half_ + max(0.0, min(d, radius)) + 0.002) * abs(inv);
        vec3 enter = mid - span, leave = mid + span;
        float lo = max(0.0, max(enter.x, max(enter.y, enter.z)));
        float hi = min(leave.x, min(leave.y, leave.z));
        if (hi < lo) continue;
        // A ray crossing the inset box is fully masked even at maximum edge AA.
        vec3 inner = (half_ - 0.017) * abs(inv);
        enter = mid - inner; leave = mid + inner;
        if (max(0.0, max(enter.x, max(enter.y, enter.z))) < min(leave.x, min(leave.y, leave.z))) {
            d = -0.017;
            break;
        }
        // Golden-section search reuses one distance at each step.
        float a = mix(lo, hi, 0.381966), b = mix(lo, hi, 0.618034);
        float da = sdBox(from + dir*a, half_), db = sdBox(from + dir*b, half_);
        for (int i = 0; i < 9; i++) {
            bool left = da < db;
            if (left) { hi = b; b = a; db = da; }
            else { lo = a; a = b; da = db; }
            float nextAt = mix(lo, hi, left ? 0.381966 : 0.618034);
            float nextD = sdBox(from + dir*nextAt, half_);
            if (left) { a = nextAt; da = nextD; }
            else { b = nextAt; db = nextD; }
        }
        float at = (lo + hi) * 0.5, here = sdBox(from + dir * at, half_);
        if (here < d) { d = here; along = at; }
    }
    // Worn cosmetics: quads (or rounded solids) in the same space. A ray through one is inside the silhouette.
    int quads = min(int(raw16(QUAD_BASE, row).x), MAX_QUADS);
    const int GROUP_BASE = QUAD_BASE + 1 + MAX_QUADS * TEXELS_PER_QUAD;
    vec3 invEye = 1.0 / mix(vec3(1e-7), toEye, greaterThan(abs(toEye), vec3(1e-7)));
    for (int first = 0; first < quads && d > -0.016; first += 8) {
        int base = GROUP_BASE + (first / 8) * 3;
        vec2 gx = fixed2(raw16(base, row), vec2(OFFSET_RANGE));
        vec2 gy = fixed2(raw16(base+1, row), vec2(OFFSET_RANGE));
        vec2 gz = fixed2(raw16(base+2, row), vec2(OFFSET_RANGE));
        float pad = max(0.0, min(d, radius));
        vec3 a0 = (vec3(gx.x, gy.x, gz.x) - pad - localPosition) * invEye;
        vec3 a1 = (vec3(gx.y, gy.y, gz.y) + pad - localPosition) * invEye;
        vec3 nearT = min(a0,a1), farT = max(a0,a1);
        if (max(0.0,max(nearT.x,max(nearT.y,nearT.z))) > min(farT.x,min(farT.y,farT.z))) continue;
        for (int q = first; q < min(first+8,quads) && d > -0.016; q++) {
            int x = QUAD_BASE + 1 + q * TEXELS_PER_QUAD;
            vec2 s0 = fixed2(raw16(x, row), vec2(OFFSET_RANGE)), s1 = fixed2(raw16(x + 1, row), vec2(OFFSET_RANGE));
            vec3 to = vec3(s0, s1.x) - localPosition;
            // Skip a quad whose bounding sphere cannot come closer than what is already found.
            vec3 nearest = to - toEye * max(dot(to, toEye), 0.0);
            float limit = s1.y + min(d, radius);
            if (limit <= 0.0 || dot(nearest, nearest) >= limit * limit) continue;
            vec2 p0 = fixed2(raw16(x + 2, row), vec2(OFFSET_RANGE)), p1 = fixed2(raw16(x + 3, row), vec2(OFFSET_RANGE));
            vec2 p2 = fixed2(raw16(x + 4, row), vec2(OFFSET_RANGE)), p3 = fixed2(raw16(x + 5, row), vec2(OFFSET_RANGE));
            vec2 p4 = fixed2(raw16(x + 6, row), vec2(OFFSET_RANGE)), p5 = fixed2(raw16(x + 7, row), vec2(OFFSET_RANGE));
            vec3 a = vec3(p0, p1.x), b = vec3(p1.y, p2), c = vec3(p3, p4.x), e = vec3(p4.y, p5);
            float thick = fixed2(raw16(x + 8, row), vec2(OFFSET_RANGE)).x;
            if (rayTriangle(localPosition, toEye, a, b, c) || rayTriangle(localPosition, toEye, a, c, e)) { d = -1.0; break; }
            float t0, t1, t2, t3;
            float g0 = raySegment2(localPosition, toEye, a, b, t0), g1 = raySegment2(localPosition, toEye, b, c, t1);
            float g2 = raySegment2(localPosition, toEye, c, e, t2), g3 = raySegment2(localPosition, toEye, e, a, t3);
            float g = g0, t = t0;
            if (g1 < g) { g = g1; t = t1; }
            if (g2 < g) { g = g2; t = t2; }
            if (g3 < g) { g = g3; t = t3; }
            float here = sqrt(g) - thick;
            if (here < d) { d = here; along = t; }
        }
    }
    // Cover the silhouette to subpixel precision. Padding all six boxes creates an empty ring around bare skin.
    float aa = clamp(fwidth(d), 0.001, 0.016);
    if (d >= radius || d <= -aa) discard;
    float coverageAtSkin = smoothstep(-aa, 0.0, d);
    d = max(0.0, d);
    vec3 p = localPosition + toEye * along;

    float t = GameTime * 1200.0;
    float edge = 1.0 - d / radius;
    float core = exp(-pow(d / max(0.008,0.072*radius),2.0));
    float haze = edge*edge*edge*0.37;
    float hot = core*0.65;
    float light = core*0.68+haze;
    float coverage = core*0.5+haze*0.47;

    if ((flags & FLAMES) != 0) {
        // Lift a warped field up the posed silhouette. A narrow foot joins the tongues to the body.
        // A common plane through the torso keeps the noise continuous where the nearest limb changes.
        vec3 flowPos = localPosition + toEye*dot(vec3(0.0,0.45,0.0)-localPosition,toEye);
        float upper = 1.0-smoothstep(-0.15,0.78,flowPos.y);
        vec3 q = flowPos*vec3(7.5,3.4,7.5) + vec3(0.0,t*2.1,0.0);
        float draft = noise3(q*0.53+vec3(5.2,0.0,1.4));
        q.xz += vec2(draft-0.5,0.5-draft)*1.8;
        float fuel = fbm(q);
        float reach = radius*(0.10+mix(0.40,0.86,upper)*smoothstep(0.32,0.73,fuel));
        float signedHeat = (reach-d)/max(radius,0.001);
        float flame = smoothstep(-0.045,0.20,signedHeat);
        light = core*0.35 + haze*0.58 + flame*(0.42+0.35*fuel);
        hot = core*0.34+0.50*smoothstep(0.08,0.62,signedHeat);
        coverage = core*0.38 + flame*0.56;
    }
    if ((flags & LIGHTNING) != 0) {
        float beat = t*2.6, step_ = floor(beat);
        vec3 a = p * vec3(16.0, 9.0, 16.0) + vec3(step_ * 3.1, -step_ * 1.7, step_ * 2.3);
        float line = max(1.0 - abs(noise3(a) - 0.5) * 26.0, 0.0);
        float gate = smoothstep(0.5, 0.66, noise3(p * 2.6 + vec3(step_ * 0.7)));
        float phase = fract(beat);
        float arc = line * line * gate * edge * edge * smoothstep(0.0,0.08,phase) * (1.0-smoothstep(0.14,0.82,phase));
        light += arc * 2.2;
        hot = max(hot, arc);
    }
    if ((flags & PULSE) != 0) {
        float wave = fract(p.y * 0.9 + t * 0.75) - 0.5;
        light *= 0.8 + 1.1 * exp(-wave * wave * 42.0);
    }

    vec3 color = mix(tint.rgb, secondColor, clamp(hot, 0.0, 1.0));
    color = mix(color, vec3(1.0), core * 0.14);
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
                                FogRenderDistanceStart, FogRenderDistanceEnd);
    // Intensity arrives halved in the 8-bit alpha, so values above 1 can overdrive into bloom.
    float strength = tint.a * 2.0 * (1.0 - fog) * coverageAtSkin;
    vec3 outRgb = color * light * strength * ColorModulator.rgb;
    float outAlpha = clamp(coverage * strength, 0.0, 1.0);
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, outAlpha);
    #elif defined(OIT_ACCUMULATE)
    float tOit = sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - outAlpha);
    fragColor = vec4(outRgb, outAlpha) * tOit;
    #else
    fragColor = vec4(outRgb, outAlpha);
    #endif
}
