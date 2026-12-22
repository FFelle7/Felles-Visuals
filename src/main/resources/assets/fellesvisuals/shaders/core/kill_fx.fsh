#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 localUV;
layout(location = 4) flat in int shape;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1, 0)), u.x), mix(hash12(i + vec2(0, 1)), hash12(i + vec2(1, 1)), u.x), u.y);
}

// Energy reads as light: a warm core inside a coloured falloff, never a flat disc. Output is premultiplied.
// Shapes: 0 orb, 2 flame wisp, 3 ring, 4 bolt segment, 6 spark (quad already stretched along its motion), 7 smoke.
void main() {
    vec2 p = localUV;
    vec3 tint = vertexColor.rgb;
    float strength = vertexColor.a;
    float core, glow, veil = 0.0, whiten = 0.55;
    if (shape == 7) {
        // Soft smoke, eaten away by noise so it never reads as a circle.
        float t = GameTime * 1200.0;
        float r = length(p);
        float puff = (1.0 - smoothstep(0.25, 1.0, r));
        float n = noise(p * 2.3 + tint.rg * 37.0 + vec2(t * 0.25, -t * 0.12)) * 0.6 + noise(p * 5.1 + tint.b * 19.0) * 0.4;
        float body = puff * smoothstep(0.32, 0.72, n + puff * 0.3);
        float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance,
            FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
        float a = body * strength * 0.62 * (1.0 - fog);
        vec4 smokeOut = vec4(tint * 0.5 * a, a) * ColorModulator;
        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(gl_FragCoord.z, smokeOut.a);
        #elif defined(OIT_ACCUMULATE)
        fragColor = smokeOut * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - smokeOut.a);
        #else
        fragColor = smokeOut;
        #endif
        return;
    }
    if (shape == 8) {
        // A ripple on the ground: a fine leading edge with a soft wash of light just behind it, never a thick band.
        float t = GameTime * 1200.0;
        float r = length(p), a = atan(p.y, p.x);
        if (r > 1.0) discard;
        float arc = 0.55 + 0.75 * noise(vec2(a * 3.0 + tint.g * 13.0, t * 1.5));
        core = exp(-pow((r - 0.93) / 0.022, 2.0)) * arc;
        glow = smoothstep(0.62, 0.92, r) * (1.0 - smoothstep(0.92, 0.99, r)) * 0.16 * arc;
        whiten = 0.3;
    } else if (shape == 2) {
        // Flame: a teardrop that tapers upward and flickers.
        float t = GameTime * 1200.0;
        float y = p.y * 0.5 + 0.5;
        float wobble = (noise(vec2(p.y * 3.0 - t * 4.0, t * 0.7)) - 0.5) * 0.45 * y;
        float width = mix(0.75, 0.08, y * y);
        float d = abs(p.x - wobble) / width;
        float body = (1.0 - smoothstep(0.55, 1.0, d)) * (1.0 - smoothstep(0.65, 1.0, y)) * smoothstep(-1.0, -0.55, p.y);
        core = body * (1.0 - smoothstep(0.0, 0.5, d)) * (1.0 - y * 0.8);
        glow = body * 0.75;
    } else if (shape == 3) {
        float r = length(p);
        // A thin, uneven shock front: brighter arcs travel round it, and it trails light inward.
        float t = GameTime * 1200.0;
        float a = atan(p.y, p.x);
        float arc = 0.45 + 0.85 * noise(vec2(a * 2.6 + tint.r * 11.0, t * 1.8));
        float width = 0.028 + 0.03 * arc;
        core = exp(-pow((r - 0.86) / width, 2.0)) * arc;
        glow = exp(-pow((r - 0.8) / 0.16, 2.0)) * 0.42 * arc * step(r, 1.0);
        whiten = 0.4;
        veil = glow * 0.25;
    } else if (shape == 4) {
        // Bolt segment: u along (unused), v across.
        float a = abs(p.y);
        core = exp(-a * a * 60.0);
        glow = exp(-a * 3.5) * 0.55;
        whiten = 0.75;
    } else {
        float r2 = dot(p, p);
        if (shape == 6) {
            // Sparks burn hottest at their head and taper to nothing behind it.
            float along = p.x * 0.5 + 0.5, across = p.y;
            core = exp(-across * across * 16.0) * along * along;
            glow = exp(-abs(across) * 4.0) * along * 0.4;
        } else {
            core = exp(-r2 * 7.0) * 0.8;
            glow = exp(-r2 * 2.2) * 0.42 * (1.0 - smoothstep(0.75, 1.0, sqrt(r2)));
            whiten = 0.35;
        }
    }
    // The core burns white, the halo carries the colour.
    vec3 light = mix(tint, vec3(1.0), whiten) * core * 1.5 + tint * glow;
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    float visible = strength * (1.0 - fog);
    vec3 outRgb = light * visible * ColorModulator.rgb;
    float outAlpha = clamp(veil * visible, 0.0, 1.0);
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, outAlpha);
    #elif defined(OIT_ACCUMULATE)
    fragColor = vec4(outRgb, outAlpha) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - outAlpha);
    #else
    fragColor = vec4(outRgb, outAlpha);
    #endif
}
