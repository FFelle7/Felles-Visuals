#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

// Solid cosmetic surfaces (wing membranes and bones, headband cloth and gems).
// UV0: part-local coordinates, UV1: (style, part), Color: rgb tint, a = part-specific shading data.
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
layout(location = 5) out vec3 vertexNormal;
layout(location = 6) out vec3 vertexPosition;
layout(location = 7) flat out ivec2 material;
layout(location = 8) flat out vec3 lightDir0;
layout(location = 9) flat out vec3 lightDir1;
layout(location = 10) flat out vec3 orthoView;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color;
    lightMapColor = sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;
    vertexNormal = Normal;
    vertexPosition = Position;
    material = UV1;
    // The lighting block is bound for the vertex stage, as in the vanilla entity shader.
    lightDir0 = Light0_Direction;
    lightDir1 = Light1_Direction;
    // GUI previews project orthographically: every pixel looks along the same line, so hand the fragment shader
    // that one direction (view +z in this vertex space). Zero means perspective: use the fragment's position.
    orthoView = ProjMat[3][3] == 1.0 ? normalize(vec3(ModelViewMat[0][2], ModelViewMat[1][2], ModelViewMat[2][2])) : vec3(0.0);
}
