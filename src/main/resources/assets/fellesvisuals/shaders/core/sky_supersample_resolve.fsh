#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SkyTexture;
layout(std140) uniform SkyResolveData {
    vec4 ResolveSize; // native width, native height, integer sky resolution scale (0: upscale a half-size sky), reserved
};
layout(location = 0) out vec4 fragColor;

void main() {
    // Scale 0 is the 0x mode: the sky was drawn at half size and is stretched back with bilinear filtering.
    // A sky is soft gradients and clouds, so this costs a quarter of the shading for almost no visible change.
    if (ResolveSize.z < 0.5) {
        fragColor = vec4(texture(SkyTexture, gl_FragCoord.xy / ResolveSize.xy).rgb, 1.0);
        return;
    }
    int scale = int(ResolveSize.z + 0.5);
    // RenderPearl keeps fragment and texture pixel origins consistent on both backends.
    // Integer fetches cover every high-resolution sample once, including viewport edges.
    ivec2 base = ivec2(gl_FragCoord.xy) * scale;
    vec3 sum = vec3(0.0);
    for (int y = 0; y < scale; ++y) {
        for (int x = 0; x < scale; ++x) {
            // Sky shading applies its display transfer function before output: filter light,
            // not display values, so tiny bright stars retain their energy when reduced.
            sum += pow(texelFetch(SkyTexture, base + ivec2(x, y), 0).rgb, vec3(2.2));
        }
    }
    fragColor = vec4(pow(sum / float(scale * scale), vec3(1.0 / 2.2)), 1.0);
}
