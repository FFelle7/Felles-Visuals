#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// The Portal Lab's preview and the travel overlays: the same outputs as portal_surface.vsh, with UV0 running
// 0..1 across the drawn rectangle and Color.b naming the parameter row (see portal_surface.fsh).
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
    sphericalVertexDistance = 0.0;
    cylindricalVertexDistance = 0.0;
    vertexColor = Color;
    local = UV0;
    vertexPosition = vec3(0.0);
    vertexNormal = vec3(0.0);
}
