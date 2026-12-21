#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D SkyEnvironment;
#ifdef ENTITY_REFLECTION
uniform sampler2D EntityEnvironment;
#endif
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 worldUV;
layout(location = 4) in vec3 relativePosition;
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

const float TAU = 6.28318530718;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float periodicNoise(vec2 p, float period) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(mod(i, period)), hash12(mod(i + vec2(1, 0), period)), f.x),
               mix(hash12(mod(i + vec2(0, 1), period)), hash12(mod(i + vec2(1, 1), period)), f.x), f.y);
}
vec2 rainSlope(vec2 p, float rain, float footprint) {
    if (rain < 0.001 || footprint >= 0.28) return vec2(0);
    vec2 grid = p * 0.75, cell = floor(grid), result = vec2(0);
    float t = GameTime * 1200.0;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        vec2 id = cell + vec2(x, y);
        float seed = hash12(mod(id, 3072.0));
        float clock = t + seed * 17.0;
        vec2 key = mod(id, 3072.0) + mod(floor(clock), 1200.0) * vec2(2.6, 3.13);
        vec2 center = id + 0.18 + 0.64 * vec2(hash12(key + 13.0), hash12(key + 29.0));
        vec2 delta = grid - center;
        float distance = length(delta), age = fract(clock);
        float width = max(0.022, footprint * 0.65), radius = age * 0.65;
        float outer = (distance - radius) / width, inner = (distance - radius + 0.08) / width;
        float ring = exp(-outer * outer) - 0.56 * exp(-inner * inner);
        float envelope = smoothstep(0.02, 0.12, age) * pow(1.0 - age, 1.6);
        result += delta / max(distance, 0.01) * ring * envelope * smoothstep(0.0, 0.24, rain - 0.97 * seed) * 0.19;
    }
    return result * (1.0 - smoothstep(0.07, 0.28, footprint));
}
vec3 environment(vec3 direction, float roughness) {
    vec3 ray = normalize(direction); ray.y = -ray.y;
    vec4 clip = ProjMat * ModelViewMat * vec4(ray, 0.0);
    if (clip.w <= 0.0001) return FogColor.rgb;
    vec2 uv = clip.xy / clip.w / (2.0 * 1.4) + 0.5;
    float border = 1.0 - smoothstep(0.94, 1.0, max(abs(uv.x * 2.0 - 1.0), abs(uv.y * 2.0 - 1.0)));
    vec2 spread = vec2(0.002 + roughness * roughness * 0.025);
    vec4 sky = texture(SkyEnvironment, clamp(uv, vec2(0), vec2(1))) * 0.4;
    sky += texture(SkyEnvironment, clamp(uv + vec2(spread.x, 0), vec2(0), vec2(1))) * 0.15;
    sky += texture(SkyEnvironment, clamp(uv - vec2(spread.x, 0), vec2(0), vec2(1))) * 0.15;
    sky += texture(SkyEnvironment, clamp(uv + vec2(0, spread.y), vec2(0), vec2(1))) * 0.15;
    sky += texture(SkyEnvironment, clamp(uv - vec2(0, spread.y), vec2(0), vec2(1))) * 0.15;
    return sky.a > 0.5 ? mix(FogColor.rgb, sky.rgb, border) : FogColor.rgb;
}
void main() {
    float packedMaterial = floor(vertexColor.g * 255.0 + 0.5);
    float roughness = mod(packedMaterial, 16.0) / 15.0;
    float rain = floor(packedMaterial / 16.0) / 15.0 * 1.5;
    float packedLight = floor(vertexColor.r * 255.0 + 0.5);
    float light = 0.28 + mod(packedLight, 16.0) / 15.0 * 0.72;
    float reflection = floor(packedLight / 16.0) / 15.0;
    float packedWeather = floor(vertexColor.b * 255.0 + 0.5);
    float wet = mod(packedWeather, 16.0) / 15.0;
    float coverage = floor(packedWeather / 16.0) / 15.0;
    vec2 p = worldUV;
    float field = periodicNoise(p * 0.125, 512.0) * 0.72
                + periodicNoise(p * 0.5 + vec2(19, -7), 2048.0) * 0.22
                + periodicNoise(p * 2.0 + vec2(1, 23), 8192.0) * 0.06;
    float threshold = mix(0.82, 0.33, coverage) + (1.0 - wet) * 0.18;
    float footprint = max(length(dFdx(p)), length(dFdy(p)));
    float edge = max(0.025, footprint * 0.12);
    float wetness = smoothstep(0.15, 0.65, wet);
    float mask = smoothstep(threshold - edge, threshold + edge, field) * wetness;
    // A damp, darker rim soaks out around each puddle; only the standing water itself reflects.
    float rim = max(smoothstep(threshold - 0.12, threshold, field) * wetness - mask, 0.0);
    float fade = 1.0 - smoothstep(17.0, 21.5, length(relativePosition.xz));
    if ((mask + rim) * fade * vertexColor.a < 0.004) discard;
    float time = GameTime * TAU;
    vec2 slope = vec2(cos(p.x * 4.0 + time * 163.0), sin(p.y * 3.0 - time * 127.0)) * 0.006;
    vec2 ripples = rainSlope(p, rain, footprint);
    slope += ripples;
    vec3 normal = normalize(vec3(slope.x, 1, slope.y));
    vec3 view = normalize(relativePosition);
    float facing = clamp(dot(-view, normal), 0.0, 1.0);
    float fresnel = 0.025 + 0.975 * pow(1.0 - facing, 5.0);
    vec3 reflected = environment(reflect(view, normal), roughness);
#ifdef ENTITY_REFLECTION
    vec2 euv = gl_FragCoord.xy / vec2(textureSize(EntityEnvironment, 0)); euv.x = 1.0 - euv.x;
    vec4 entity = texture(EntityEnvironment, clamp(euv, vec2(0), vec2(1)));
    reflected = mix(reflected, entity.rgb, entity.a);
#endif
    // Standing water is darker where it is deep, toward the middle of the puddle.
    float deep = smoothstep(threshold, threshold + 0.2, field);
    vec3 film = mix(vec3(0.05, 0.065, 0.08), vec3(0.018, 0.026, 0.036), deep);
    vec3 color = mix(film, mix(film, reflected, reflection), clamp(mask * 2.0, 0.0, 1.0)) * light;
    // Translucent film preserves the underlying soaked block; grazing views reveal the sky.
    float alpha = fade * vertexColor.a * (mask * (0.2 + deep * 0.12 + fresnel * reflection * (0.80 - roughness * 0.2)) + rim * 0.16);
    float glint = pow(max(dot(normal, normalize(-view + vec3(0, 1, 0))), 0.0), mix(180.0, 24.0, roughness));
    color += reflected * glint * 0.035 * light * reflection;
    // Narrow meniscus catches the sky. A ripple remains legible even under uniform overcast.
    float lip = 4.0 * mask * (1.0 - mask) * wetness * (1.0 - smoothstep(0.03, 0.15, footprint));
    color += vec3(0.67, 0.83, 1.0) * light * reflection * (lip * 0.09 + length(ripples) * 1.45);
    vec4 base = vec4(color, alpha) * ColorModulator;
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, base.a);
    #else
    #ifdef OIT_ACCUMULATE
    base = sampleColorForAccumulation(base);
    vec4 fogColor = vec4(FogColor.rgb * base.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif
    fragColor = apply_fog(base, sphericalVertexDistance, cylindricalVertexDistance,
            FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
    #endif
}
