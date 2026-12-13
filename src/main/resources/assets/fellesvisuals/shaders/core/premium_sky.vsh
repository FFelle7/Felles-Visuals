#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) out vec2 screenPosition;

void main() {
    // Oversized triangle has no internal diagonal and never samples a sky texture.
    vec2 p = vec2(float((gl_VertexIndex << 1) & 2), float(gl_VertexIndex & 2));
    screenPosition = p * 2.0 - 1.0;
    gl_Position = vec4(screenPosition, 1.0, 1.0);
}
