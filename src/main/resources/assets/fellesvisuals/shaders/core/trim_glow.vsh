#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// The armor model again, with the trim's texture. Color: r = halo size, g = shimmer on, a = strength / 2.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 settings;
layout(location = 3) out vec2 texCoord0;
layout(location = 4) out vec3 relativePosition;

void main() {
#ifdef TRIM_HALO
    vec3 position = Position + Normal * (0.02 + 0.05 * Color.r);
#else
    vec3 position = Position + Normal * 0.003;
#endif
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);
    sphericalVertexDistance = fog_spherical_distance(position);
    cylindricalVertexDistance = fog_cylindrical_distance(position);
    settings = Color;
    texCoord0 = UV0;
    relativePosition = position;
}
