#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// Portal capes: the cloth cape's vertices (entity format) feeding portal_surface.fsh. UV0 is the vanilla 64x32
// cape layout; its outside face (pixels 1..11 across, 1..17 down) becomes the portal plane, in blocks from its
// centre. Color.b names the parameter row. The surface frame comes from the cloth's normal (axis 3).
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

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
    int row = int(Color.b * 255.0 + 0.5);
    // The cape's face (10 by 16 pixels) shows a portal three times its size, so a whole swirl fits on it.
    vertexColor = vec4(0.9375 / 25.5, 1.5 / 25.5, float(3 + 4 * row) / 255.0, 1.0);
    vec2 px = UV0 * vec2(64.0, 32.0);
    float across = px.x >= 12.0 ? px.x - 17.0 : 6.0 - px.x;
    local = clamp(vec2(across, 9.0-px.y),vec2(-5.0,-8.0),vec2(5.0,8.0)) * (3.0/16.0);
    vertexPosition = Position;
    vertexNormal = Normal;
}
