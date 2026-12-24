#version 330
#extension GL_ARB_separate_shader_objects : require
#include <sodium:chunk_vertex.glsl>
layout(std140) uniform ShadowData { mat4 ShadowProjection; vec4 ShadowSettings; };
layout(std140) uniform Region { vec4 Offset; };
layout(location=0) out vec2 atlasUV;
#ifdef CUTOUT
#include <fellesvisuals:native_shader_data.glsl>
#include <fellesvisuals:native_shader_math.glsl>
#include <fellesvisuals:native_sway.glsl>
#endif
void main() {
    _vert_init();
    vec3 section = vec3((uvec3(_draw_id) >> uvec3(5,0,2)) & uvec3(7,3,7));
    vec3 pos = Offset.xyz + section * 16.0 + _vert_position;
#ifdef CUTOUT
    pos += nsSway(pos, _vert_tex_diffuse_coord);
#endif
    gl_Position = ShadowProjection * vec4(pos, 1.0);
    if (ShadowSettings.z < 0.5) gl_Position.z = gl_Position.z * 2.0 - 1.0;
    atlasUV = _vert_tex_diffuse_coord;
}
