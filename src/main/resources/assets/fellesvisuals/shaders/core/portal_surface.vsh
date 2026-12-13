#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// Portal surfaces in the world. UV0: the point in the portal's plane, in blocks from its centre.
// Color: r, g = the portal's half width and height (blocks / 25.5), b = axis (0: spans x, faces z;
// 1: spans z, faces x; 2: lies flat) + 4 for End portals, a = opacity.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 local;
layout(location = 4) out vec3 vertexPosition;
layout(location = 5) out vec3 vertexNormal;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color;
    local = UV0;
    vertexPosition = Position;
    vertexNormal = vec3(0.0);
}
