#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 petalUV;
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif
void main() {
    vec2 p = petalUV * 2.0 - 1.0;
    // Rounded, tapered sakura petal with the small split at its broad tip.
    float width = mix(0.42, 0.88, smoothstep(-0.9, 0.25, p.y));
    float outline = length(vec2(p.x / width, (p.y + 0.04) / 0.94)) - 1.0;
    float notch = 0.19 - length(vec2(p.x * 1.7, (p.y - 0.92) * 1.2));
    float shape = max(outline, notch);
    float aa = max(fwidth(shape), 0.012);
    float alpha = (1.0 - smoothstep(-aa, aa, shape)) * vertexColor.a;
    if (alpha < 0.003) discard;
    float vein = exp(-abs(p.x + 0.045 * sin(p.y * 4.0)) * 22.0) * 0.10;
    float curl = 0.83 + 0.17 * smoothstep(-0.9, 0.5, p.y) + vein;
    vec3 color = vertexColor.rgb * curl;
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
