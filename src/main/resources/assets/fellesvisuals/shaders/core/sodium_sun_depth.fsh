#version 330
#extension GL_ARB_separate_shader_objects : require
layout(location=0) in vec2 atlasUV;
#ifdef CUTOUT
uniform sampler2D Atlas;
#endif
void main() {
#ifdef CUTOUT
    if (texture(Atlas,atlasUV).a < 0.5) discard;
#endif
}
