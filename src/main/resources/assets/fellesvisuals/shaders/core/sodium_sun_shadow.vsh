#version 330
#extension GL_ARB_separate_shader_objects : require
#include <sodium:globals.glsl>
#include <sodium:fog.glsl>
#include <sodium:chunk_vertex.glsl>
layout(std140) uniform ShadowData { mat4 ShadowProjection; vec4 ShadowSettings; };
uniform sampler2D u_LightTex;
uniform isamplerBuffer u_SectionTimeInfo;
#ifdef VULKAN
layout(push_constant) uniform PC { vec3 u_RegionOffset; int u_CurrentTime; uint u_RegionID; };
#else
uniform vec3 u_RegionOffset;
uniform int u_CurrentTime;
uniform uint u_RegionID;
#endif
layout(location=0) out vec4 lit;
layout(location=1) out vec2 atlasUV;
layout(location=2) out vec2 fogDistance;
layout(location=3) out float visibility;
layout(location=4) out vec3 shadowPosition;
layout(location=5) out vec3 sunlight;
#ifndef SHADOW_CASTER
#include <fellesvisuals:native_shader_data.glsl>
#include <fellesvisuals:native_foliage.glsl>
#ifdef ALPHA_CUTOUT
#include <fellesvisuals:native_shader_math.glsl>
#include <fellesvisuals:native_sway.glsl>
#endif
#endif

void main() {
    _vert_init();
    uvec3 section = (uvec3(_draw_id) >> uvec3(5,0,2)) & uvec3(7,3,7);
    vec3 pos = _vert_position + u_RegionOffset + vec3(section) * 16.0;
#ifdef FELLES_CAMERA_OFFSET
    pos -= u_CameraOffset;
#endif
#if defined(ALPHA_CUTOUT) && !defined(SHADOW_CASTER)
    pos += nsSway(pos, _vert_tex_diffuse_coord);
#endif
    shadowPosition = (ShadowProjection * vec4(pos,1.0)).xyz;
#ifdef SHADOW_CASTER
    gl_Position = vec4(shadowPosition.xy, ShadowSettings.z < 0.5 ? shadowPosition.z * 2.0 - 1.0 : shadowPosition.z, 1.0);
#else
    gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(pos,1.0);
#endif
    lit = _vert_color * texture(u_LightTex, _vert_tex_light_coord);
    sunlight = max(vec3(0.0), lit.rgb - _vert_color.rgb * texture(u_LightTex, vec2(_vert_tex_light_coord.x,0.03125)).rgb);
    atlasUV = _vert_tex_diffuse_coord + _vert_tex_diffuse_coord_bias * u_TexCoordShrink;
    fogDistance = getFragDistance(pos);
    int appear = texelFetch(u_SectionTimeInfo, int(u_RegionID * 256u + uint(_draw_id))).r;
    visibility = appear < 0 ? 1.0 : clamp(float(u_CurrentTime - appear) * u_FadePeriodInv, 0.0, 1.0);
#ifndef SHADOW_CASTER
    float foliage = 0.0;
#ifdef ALPHA_CUTOUT
    foliage = nsFoliage(_vert_color.rgb);
    vec3 through = nsTranslucency(sunlight, pos, foliage);
    lit.rgb += through;
    sunlight += through;
#endif
    // A shadow removes less blue than red, which leaves cool skylight behind instead of grey.
    sunlight *= ShadowTint.rgb * (1.0 - 0.25 * min(foliage, 1.0));
#endif
}
