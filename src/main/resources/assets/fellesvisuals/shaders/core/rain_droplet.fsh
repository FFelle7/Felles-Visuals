#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif
// A small round drop: soft edge, a slightly brighter core, tinted by the vertex colour. texCoord0 covers the quad 0..1.
void main() {
    float d = length(texCoord0 * 2.0 - 1.0);
    float alpha = vertexColor.a * (1.0 - smoothstep(0.55, 1.0, d));
    if (alpha < 0.004) discard;
    vec3 colour = mix(vertexColor.rgb, vec3(1.0), (1.0 - smoothstep(0.0, 0.6, d)) * 0.35);
    vec4 base = vec4(colour, alpha) * ColorModulator;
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
