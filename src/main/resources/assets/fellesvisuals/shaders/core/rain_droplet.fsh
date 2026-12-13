#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
layout(location = 0) out vec4 fragColor;
// A small round drop: soft edge, a slightly brighter core, tinted by the vertex colour. texCoord0 covers the quad 0..1.
void main() {
    float d = length(texCoord0 * 2.0 - 1.0);
    float alpha = vertexColor.a * (1.0 - smoothstep(0.55, 1.0, d));
    if (alpha < 0.004) discard;
    vec3 colour = mix(vertexColor.rgb, vec3(1.0), (1.0 - smoothstep(0.0, 0.6, d)) * 0.35);
    fragColor = apply_fog(vec4(colour, alpha), sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor) * ColorModulator;
}
