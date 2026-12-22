#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec4 lightMapColor;
layout(location = 4) in vec2 texCoord0;
layout(location = 5) in vec3 relativePosition;
layout(location = 6) in vec3 vertexNormal;
layout(location = 7) flat in vec2 effectData;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 unpack565(float value) {
    int v = int(value + 0.5);
    return vec3(float(v >> 11 & 31) / 31.0, float(v >> 5 & 63) / 63.0, float(v & 31) / 31.0);
}

float fogAmount() {
    return total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
                           FogRenderDistanceStart, FogRenderDistanceEnd);
}

void main() {
    vec4 skin = texture(Sampler0, texCoord0);
#ifdef FX_DISSOLVE
    if (skin.a < 0.1) discard;
    // The front is cut per skin texel, so the body breaks into its own pixels; each one becomes a particle.
    vec2 texel = floor(texCoord0 * vec2(textureSize(Sampler0, 0)));
    float front = effectData.x / 32.0 - 512.0 + (hash12(texel) - 0.5) * 0.24;
    float above = relativePosition.y - front;
    if (above > 0.0) discard;
    float heat = smoothstep(-0.2, 0.0, above);
    vec3 lit = (skin * vertexColor * lightMapColor * ColorModulator).rgb;
    vec3 hot = unpack565(effectData.y);
    vec3 color = mix(lit, hot * (1.0 + heat * 1.4), heat * heat);
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, 1.0);
    #elif defined(OIT_ACCUMULATE)
    fragColor = apply_fog(sampleColorForAccumulation(vec4(color, 1.0)), sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart,
                          FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, vec4(FogColor.rgb, FogColor.a));
    #else
    fragColor = apply_fog(vec4(color, 1.0), sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart,
                          FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
    #endif
#elif defined(FX_DUST)
    if (skin.a < 0.1) discard;
    vec3 lit = skin.rgb * lightMapColor.rgb * ColorModulator.rgb;
    vec3 color = mix(lit, vertexColor.rgb * 1.8, vertexColor.a);
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, 1.0);
    #elif defined(OIT_ACCUMULATE)
    fragColor = apply_fog(sampleColorForAccumulation(vec4(color, 1.0)), sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart,
                          FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, vec4(FogColor.rgb, FogColor.a));
    #else
    fragColor = apply_fog(vec4(color, 1.0), sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart,
                          FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
    #endif
#else
    if (skin.a < 0.05) discard;
    float progress = effectData.y / 4095.0;
    float luminance = dot(skin.rgb, vec3(0.3, 0.59, 0.11));
    vec3 view = normalize(-relativePosition);
    float facing = abs(dot(normalize(vertexNormal), view));
    float rim = pow(1.0 - facing, 2.0);
    // Two fronts run out from the height of the blow, up and down the body, with fine ripples behind them.
    float y = relativePosition.y - (effectData.x / 32.0 - 512.0);
    float reach = progress * 2.4;
    float up = (y - reach) / 0.2, down = (y + reach) / 0.2;
    float fronts = exp(-up * up) + exp(-down * down);
    float ripples = (0.5 + 0.5 * sin(y * 34.0 - progress * 40.0)) * (1.0 - smoothstep(reach - 0.5, reach + 0.1, abs(y)));
    float fade = pow(1.0 - progress, 1.5) * smoothstep(0.0, 0.05, progress);
    float fill = (0.3 + 0.95 * luminance + ripples * 0.35) * fade;
    float flare = fronts * fade * 1.15 + rim * fade * 0.8;
    vec3 light = vertexColor.rgb * fill + mix(vertexColor.rgb, vec3(1.0), 0.72) * flare;
    float strength = vertexColor.a * (1.0 - fogAmount());
    vec3 outRgb = light * strength * ColorModulator.rgb;
    float outAlpha = clamp((fill * 0.62 + flare * 0.3) * strength, 0.0, 0.92);
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, outAlpha);
    #elif defined(OIT_ACCUMULATE)
    fragColor = vec4(outRgb, outAlpha) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - outAlpha);
    #else
    fragColor = vec4(outRgb, outAlpha);
    #endif
#endif
}
