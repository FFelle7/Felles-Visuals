#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:texture_sampling.glsl>
#include <minecraft:terrainglobals.glsl>
#ifndef MULTIDRAW_TERRAIN
    #include <minecraft:chunksection.glsl>
#endif
#include <fellesvisuals:native_shader_data.glsl>
#include <fellesvisuals:native_shader_math.glsl>
#include <fellesvisuals:native_water.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
layout(location = 4) in float chunkVisibility;
layout(location = 5) in vec3 surfacePosition;
layout(location = 6) in float skyLevel;
layout(location = 7) in vec3 surfaceTint;
layout(location = 8) in vec3 surfaceLight;

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 normal = cross(dFdx(surfacePosition), dFdy(surfacePosition));
    // Blocks covered by one pixel, taken before any branch.
    float footprint = max(length(dFdx(surfacePosition.xz)), length(dFdy(surfacePosition.xz)));
    vec4 color = (UseRgss == 1 ? sampleRGSS(Sampler0, texCoord0, 1.0f / TextureSize) : sampleNearest(Sampler0, texCoord0, 1.0f / TextureSize)) * vertexColor;
    color = nsWater(color, surfaceTint, surfaceLight, texCoord0, surfacePosition, normal, footprint, skyLevel);
    color = mix(FogColor * vec4(1, 1, 1, color.a), color, chunkVisibility);
#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) discard;
#endif
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
        FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
