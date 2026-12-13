#version 330
#extension GL_ARB_separate_shader_objects : require

// A copy of dynamicimports.glsl, as vanilla's GUI shaders carry it.
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

// Recolours a HUD icon: its shading is kept as brightness and the colour comes from the vertex colour. Dark outlines
// stay dark, the body takes the colour, and the brightest pixels (the little highlights) lean toward white.
void main() {
    vec4 texel = texture(Sampler0, texCoord0);
    if (texel.a == 0.0) discard;
    float light = max(texel.r, max(texel.g, texel.b));
    vec3 body = vertexColor.rgb * smoothstep(0.0, 0.85, light) * 1.08;
    vec3 colour = mix(body, vec3(1.0), smoothstep(0.86, 1.0, light) * 0.6);
    fragColor = vec4(colour, texel.a * vertexColor.a) * ColorModulator;
}
