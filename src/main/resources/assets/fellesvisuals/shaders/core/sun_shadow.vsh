#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <minecraft:terrainglobals.glsl>
#ifndef MULTIDRAW_TERRAIN
    #include <minecraft:chunksection.glsl>
#endif

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) in ivec3 ChunkPosition;
layout(location = 5) in float ChunkVisibility;
#endif

#ifndef OIT_ALPHA_ONLY
uniform sampler2D Sampler2;
#endif

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;
layout(location = 4) out float chunkVisibility;

layout(std140) uniform ShadowData { mat4 ShadowProjection; vec4 ShadowSettings; };
layout(location = 5) out vec3 shadowPosition;
layout(location = 6) out vec3 sunlight;
#if !defined(SHADOW_CASTER) && !defined(OIT_ALPHA_ONLY)
#include <fellesvisuals:native_shader_data.glsl>
#include <fellesvisuals:native_foliage.glsl>
#endif
#if defined(ALPHA_CUTOUT) && !defined(OIT_ALPHA_ONLY)
#ifdef SHADOW_CASTER
#include <fellesvisuals:native_shader_data.glsl>
#endif
#include <fellesvisuals:native_shader_math.glsl>
#include <fellesvisuals:native_sway.glsl>
#endif
void main() {
    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;
#if defined(ALPHA_CUTOUT) && !defined(OIT_ALPHA_ONLY)
    pos += nsSway(pos, UV0);
#endif
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);

    shadowPosition = (ShadowProjection * vec4(pos, 1.0)).xyz;
#ifdef SHADOW_CASTER
    gl_Position = vec4(shadowPosition, 1.0);
    if (ShadowSettings.z < 0.5) gl_Position.z = gl_Position.z * 2.0 - 1.0;
#endif
    sphericalVertexDistance = fog_spherical_distance(pos);
    cylindricalVertexDistance = fog_cylindrical_distance(pos);
    #ifndef OIT_ALPHA_ONLY
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
    vec3 ambient = Color.rgb * sample_lightmap(Sampler2, ivec2(UV2.x, 0)).rgb;
    sunlight = max(vec3(0.0), vertexColor.rgb - ambient);
    #else
    vertexColor = Color;
    #endif
    texCoord0 = UV0;

    const float chunkFullyVisibleRange = 16.0;
    float dist = length(pos);
    chunkVisibility = mix(1.0, ChunkVisibility, clamp((dist - chunkFullyVisibleRange) / chunkFullyVisibleRange, 0.0, 1.0));
#if !defined(SHADOW_CASTER) && !defined(OIT_ALPHA_ONLY)
    float foliage = 0.0;
#ifdef ALPHA_CUTOUT
    foliage = nsFoliage(Color.rgb);
    vec3 through = nsTranslucency(sunlight, pos, foliage);
    vertexColor.rgb += through;
    sunlight += through;
#endif
    // A shadow removes less blue than red, which leaves cool skylight behind instead of grey.
    sunlight *= ShadowTint.rgb * (1.0 - 0.25 * min(foliage, 1.0));
#endif
}
