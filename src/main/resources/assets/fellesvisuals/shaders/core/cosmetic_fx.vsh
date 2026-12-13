#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// Cosmetic light (premultiplied). UV0: local shape coordinates (-1..1). UV1: (shape, seed).
// UV2.x > 0 turns the quad into a camera-facing sprite of half width UV2.x / 1000 and aspect UV2.y / 100,
// centred on Position, so sparkles stay round from any angle and in GUI previews.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 localUV;
layout(location = 4) flat out ivec2 shapeSeed;

void main() {
    vec3 pos = Position;
    if (UV2.x > 0) {
        mat3 view = mat3(ModelViewMat);
        // Rows of the view rotation are the camera axes in the space of Position.
        vec3 right = normalize(vec3(view[0][0], view[1][0], view[2][0]));
        vec3 up = normalize(vec3(view[0][1], view[1][1], view[2][1]));
        float size = float(UV2.x) / 1000.0;
        pos += right * (UV0.x * size) + up * (UV0.y * size * float(UV2.y) / 100.0);
    }
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    sphericalVertexDistance = fog_spherical_distance(pos);
    cylindricalVertexDistance = fog_cylindrical_distance(pos);
    vertexColor = Color;
    localUV = UV0;
    shapeSeed = UV1;
}
