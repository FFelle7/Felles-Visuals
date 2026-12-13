#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// UV0 and UV1 encode shell position and material. The untransformed normal identifies the box face.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 tint;
layout(location = 3) out vec3 localPosition;
layout(location = 4) flat out int packedData;
layout(location = 5) flat out vec3 secondColor;
layout(location = 6) out vec3 eyeRay;
layout(location = 7) flat out vec3 shellNormal;

void main() {
    mat4 clip = ProjMat * ModelViewMat;
    gl_Position = clip * vec4(Position, 1.0);
    // A change in clip depth at fixed screen xy points toward the eye (Minecraft uses reversed Z).
    // This includes camera bob, off-axis projections and the orthographic GUI projection.
    vec4 eye = inverse(clip)[2];
    eyeRay = eye.xyz - Position * eye.w;
    shellNormal = Normal;
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    tint = Color;
    localPosition = vec3(UV0, float(UV1.x) / 2048.0);
    packedData = UV1.y & 0xFFFF;
    int rg = UV2.x & 0xFFFF;
    secondColor = vec3(float(rg & 255), float(rg >> 8 & 255), float(UV2.y & 255)) / 255.0;
}
