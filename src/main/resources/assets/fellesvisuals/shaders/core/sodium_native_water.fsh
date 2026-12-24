#version 330
#extension GL_ARB_separate_shader_objects : require
#include <sodium:globals.glsl>
#include <sodium:fog.glsl>
#include <minecraft:texture_sampling.glsl>
#include <fellesvisuals:native_shader_data.glsl>
#include <fellesvisuals:native_shader_math.glsl>
#include <fellesvisuals:native_water.glsl>
uniform sampler2D u_BlockTex;
layout(location=0) in vec4 lit;
layout(location=1) in vec2 atlasUV;
layout(location=2) in vec2 fogDistance;
layout(location=3) in float visibility;
layout(location=4) in vec3 surfacePosition;
layout(location=5) in float skyLevel;
layout(location=6) in vec3 surfaceTint;
layout(location=7) in vec3 surfaceLight;
layout(location=0) out vec4 fragColor;

void main() {
    vec3 normal = cross(dFdx(surfacePosition), dFdy(surfacePosition));
    // Blocks covered by one pixel, taken before any branch.
    float footprint = max(length(dFdx(surfacePosition.xz)), length(dFdy(surfacePosition.xz)));
    vec4 color = (u_UseRGSS ? sampleRGSS(u_BlockTex,atlasUV,u_TexelSize) : sampleNearest(u_BlockTex,atlasUV,u_TexelSize)) * lit;
    color = nsWater(color, surfaceTint, surfaceLight, atlasUV, surfacePosition, normal, footprint, skyLevel);
#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) discard;
#endif
    fragColor = _linearFog(color, fogDistance, u_FogColor, u_EnvironmentFog, u_RenderFog, visibility);
}
