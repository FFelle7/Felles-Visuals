#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

// The real entity model and texture, re-used for three effects:
// FX_DISSOLVE: the body vanishing behind a falling front. UV1: front height, hot colour (RGB565).
// FX_IMPACT:   a shell of energy over the body. UV1: height of the blow, progress * 4095. Color: rgb, a = strength.
// FX_DUST:     one skin texel flying off as a particle. Color: rgb = hot colour, a = heat.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec4 lightMapColor;
layout(location = 4) out vec2 texCoord0;
layout(location = 5) out vec3 relativePosition;
layout(location = 6) out vec3 vertexNormal;
layout(location = 7) flat out vec2 effectData;

void main() {
    vec3 position = Position;
    effectData = vec2(float(UV1.x & 0xFFFF), float(UV1.y & 0xFFFF));
#ifdef FX_IMPACT
    // The shell swells outward for an instant and settles.
    float progress = effectData.y / 4095.0;
    position += Normal * (0.012 + 0.05 * (1.0 - progress) * (1.0 - progress));
#endif
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);
    sphericalVertexDistance = fog_spherical_distance(position);
    cylindricalVertexDistance = fog_cylindrical_distance(position);
#ifdef FX_DISSOLVE
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color);
#else
    vertexColor = Color;
#endif
    lightMapColor = sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;
    relativePosition = position;
    vertexNormal = Normal;
}
