#version 330
#extension GL_ARB_separate_shader_objects : require
#include <sodium:globals.glsl>
#include <sodium:fog.glsl>
#include <minecraft:texture_sampling.glsl>
layout(std140) uniform ShadowData { mat4 ShadowProjection; vec4 ShadowSettings; };
uniform sampler2D u_BlockTex;
#ifndef SHADOW_CASTER
uniform sampler2D ShadowMap;
#include <fellesvisuals:sun_visibility.glsl>
layout(location=0) out vec4 fragColor;
#endif
layout(location=0) in vec4 lit;
layout(location=1) in vec2 atlasUV;
layout(location=2) in vec2 fogDistance;
layout(location=3) in float visibility;
layout(location=4) in vec3 shadowPosition;
layout(location=5) in vec3 sunlight;
void main() {
    vec4 texel = u_UseRGSS ? sampleRGSS(u_BlockTex,atlasUV,u_TexelSize) : sampleNearest(u_BlockTex,atlasUV,u_TexelSize);
    vec4 color = texel * lit;
#if !defined(SHADOW_CASTER) && !defined(OIT_ALPHA_ONLY)
    float shadowAmount = sunlightOcclusion(shadowPosition, max(fogDistance.x,fogDistance.y), sunlight);
#endif
#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) discard;
#endif
#ifndef SHADOW_CASTER
#ifndef OIT_ALPHA_ONLY
    color.rgb -= texel.rgb * sunlight * shadowAmount;
#endif
    fragColor = _linearFog(color, fogDistance, u_FogColor, u_EnvironmentFog, u_RenderFog, visibility);
#endif
}
