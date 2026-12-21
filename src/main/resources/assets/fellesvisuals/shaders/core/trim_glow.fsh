#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 settings;
layout(location = 3) in vec2 texCoord0;
layout(location = 4) in vec3 relativePosition;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

// Light spreading from the trim: taps in three rings around this point, weighted toward the nearest.
vec4 spread(vec2 uv, vec2 texel, float radius) {
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int ring = 1; ring <= 3; ring++) {
        float r = radius * float(ring) / 3.0, weight = 4.0 - float(ring);
        for (int i = 0; i < 8; i++) {
            float a = (float(i) + float(ring) * 0.5) * 0.7853982;
            vec4 c = texture(Sampler0, uv + vec2(cos(a), sin(a)) * r * texel);
            sum += vec4(c.rgb * c.a, c.a) * weight;
            total += weight;
        }
    }
    return sum / total;
}

// The trim's own colour at full brightness, so dark materials like netherite still give off light.
vec3 hue(vec3 premultiplied, float alpha) {
    vec3 c = premultiplied / max(alpha, 0.001);
    float peak = max(c.r, max(c.g, c.b));
    return mix(c, c / max(peak, 0.001), 0.7);
}

void main() {
    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
    float haloSize = settings.r, strength = settings.a * 2.0;
    float t = GameTime * 1200.0;
    float breathe = 0.9 + 0.1 * sin(t * 1.6);
    float sweep = 1.0;
    if (settings.g > 0.5) {
        // A band of light that travels slowly up the armor, in world height so it crosses all the pieces together.
        float wave = fract((relativePosition.y + relativePosition.x * 0.3) * 0.5 - t * 0.28) - 0.5;
        sweep += 0.85 * exp(-wave * wave * 90.0);
    }
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
                                FogRenderDistanceStart, FogRenderDistanceEnd);
#ifdef TRIM_HALO
    vec4 wide = spread(texCoord0, texel, 3.0 + 3.0 * haloSize);
    if (wide.a < 0.004) discard;
    float light = wide.a * 0.5 * haloSize * breathe * sweep * strength * (1.0 - fog);
    vec3 outRgb = hue(wide.rgb, wide.a) * light * ColorModulator.rgb;
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, min(0.99, light));
    #elif defined(OIT_ACCUMULATE)
    fragColor = vec4(outRgb, 0.0) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0);
    #else
    fragColor = vec4(outRgb, 0.0);
    #endif
#else
    vec4 own = texture(Sampler0, texCoord0);
    vec4 near = spread(texCoord0, texel, 1.6 + 2.4 * haloSize);
    if (own.a < 0.1 && near.a < 0.004) discard;
    float core = step(0.1, own.a);
    vec3 color = core > 0.5 ? hue(own.rgb, 1.0) : hue(near.rgb, near.a);
    color = mix(color, vec3(1.0), core * 0.28 * (sweep - 1.0) + core * 0.12);
    float light = (core * 0.85 + near.a * (0.42 + 0.38 * haloSize)) * breathe * sweep * strength * (1.0 - fog);
    vec3 outRgb = color * light * ColorModulator.rgb;
    float outAlpha = clamp(core * 0.35 * strength, 0.0, 0.6);
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, outAlpha);
    #elif defined(OIT_ACCUMULATE)
    fragColor = vec4(outRgb, outAlpha) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - outAlpha);
    #else
    fragColor = vec4(outRgb, outAlpha);
    #endif
#endif
}
