#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 glowUV;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

#ifdef RIBBON
#include <minecraft:globals.glsl>
// End light ribbons: aurora-like curtains. UV.x runs along the ribbon, UV.y from its lower edge (-1) to its top (1).
// A bright lower hem fades upward; soft bands drift along it and fine vertical rays shimmer.
void main() {
    float t = GameTime * 1200.0;
    float y = glowUV.y * 0.5 + 0.5;
    float hem = smoothstep(0.0, 0.12, y) * pow(1.0 - y, 1.6);
    float bands = 0.72 + 0.28 * sin(glowUV.x * 1.7 - t * 0.25) * sin(glowUV.x * 0.6 + t * 0.09);
    float rays = 0.82 + 0.18 * sin(glowUV.x * 23.0 + sin(glowUV.x * 3.1 + t * 0.4) * 2.0);
    float a = hem * bands * rays * vertexColor.a;
    // The lower hem burns a touch whiter.
    vec3 color = mix(vertexColor.rgb, vec3(1.0), 0.25 * (1.0 - smoothstep(0.0, 0.35, y)));
    vec4 base = vec4(color * a, 1.0) * ColorModulator;
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, min(0.99, a));
    #elif defined(OIT_ACCUMULATE)
    fragColor = vec4(base.rgb, 0.0) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0);
    #else
    fragColor = base;
    #endif
}
#elif defined(PUFF)
#include <minecraft:globals.glsl>

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x), mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x), u.y);
}

// A soft, ragged fog bank: radial falloff broken up by slowly churning noise. UV.x carries a per-puff seed.
void main() {
    float seed = floor((glowUV.x + 1.0) / 10.0 + 0.5);
    vec2 uv = vec2(glowUV.x - seed * 10.0, glowUV.y);
    float d = length(uv);
    if (d >= 1.0) discard;
    float churn = GameTime * 1200.0 * 0.05;
    float n = noise(uv * 2.2 + vec2(seed * 7.1 + churn, seed * 3.3)) * 0.6 + noise(uv * 4.7 - vec2(churn * 0.7, seed)) * 0.4;
    float alpha = pow(1.0 - d, 1.6) * smoothstep(0.15, 0.75, n) * vertexColor.a;
    vec3 color = mix(FogColor.rgb, vertexColor.rgb, 0.55);
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    fragColor = vec4(mix(color, FogColor.rgb, fog), alpha * (1.0 - fog * 0.6)) * ColorModulator;
}
#elif defined(SHAFT)
#include <minecraft:globals.glsl>
// Sun shafts under water. UV.x runs across the shaft (-1..1), UV.y down its length (0 at the surface, 1 at its end).
// A soft core that fades in just under the surface and dies away with depth; ripples slide down it.
void main() {
    float t = GameTime * 1200.0;
    float across = pow(max(0.0, 1.0 - abs(glowUV.x)), 1.7);
    float along = smoothstep(0.0, 0.1, glowUV.y) * pow(1.0 - glowUV.y, 1.5);
    float ripple = 0.72 + 0.28 * sin(glowUV.y * 10.0 - t * 1.3 + glowUV.x * 1.5) * sin(glowUV.y * 3.7 + t * 0.6);
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    float a = across * along * ripple * vertexColor.a * (1.0 - fog * 0.8);
    vec4 base = vec4(vertexColor.rgb * a, 1.0) * ColorModulator;
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, min(0.99, a));
    #elif defined(OIT_ACCUMULATE)
    fragColor = vec4(base.rgb, 0.0) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0);
    #else
    fragColor = base;
    #endif
}
#else
// Additive soft light: bright core, long smooth falloff, faded out by fog.
void main() {
    float d = length(glowUV);
    if (d >= 1.0) discard;
    float falloff = pow(1.0 - d, 2.2) * (0.6 + 0.4 * exp(-d * 6.0));
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd);
    vec4 base = vec4(vertexColor.rgb * vertexColor.a * falloff * (1.0 - fog), 1.0) * ColorModulator;
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, min(0.99, vertexColor.a * falloff));
    #elif defined(OIT_ACCUMULATE)
    fragColor = vec4(base.rgb, 0.0) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0);
    #else
    fragColor = base;
    #endif
}
#endif
