#version 330
#extension GL_ARB_separate_shader_objects : require
#include <fellesvisuals:native_shader_data.glsl>
#include <fellesvisuals:native_shader_math.glsl>

// One of NATIVE_OCCLUSION, NATIVE_GLOW, NATIVE_DOWN, NATIVE_BLUR_X, NATIVE_BLUR_Y or NATIVE_COMPOSITE is defined per
// pipeline, so no pass branches on what it is and each declares only the textures it reads. NATIVE_VOLUME makes the glow
// pass read the sun's shadow map for its light shafts.
layout(location = 0) out vec4 fragColor;

#if defined(NATIVE_OCCLUSION) || defined(NATIVE_GLOW) || defined(NATIVE_COMPOSITE)
uniform sampler2D SceneDepth; // reversed: 0 is the sky
#endif
#ifndef NATIVE_OCCLUSION
uniform sampler2D Scene;
#endif

#if defined(NATIVE_OCCLUSION) || defined(NATIVE_COMPOSITE) || defined(NATIVE_GLOW)
vec3 nsPosition(ivec2 pixel, float depth, out float viewDepth) {
    vec2 clip = (vec2(pixel) + 0.5) / Frame.xy * 2.0 - 1.0;
    vec4 h = InverseViewProjection * vec4(clip, Frame.w > 0.5 ? depth : depth * 2.0 - 1.0, 1.0);
    viewDepth = 1.0 / max(h.w, 0.00001);
    return h.xyz * viewDepth;
}
#endif

#ifdef NATIVE_OCCLUSION
void main() {
    ivec2 limit = ivec2(Frame.xy) - 1;
    ivec2 cell = ivec2(gl_FragCoord.xy);
    ivec2 pixel = min(cell * 2, limit);
    float depth = texelFetch(SceneDepth, pixel, 0).r;
    if (depth <= 0.0) { fragColor = vec4(1.0, 60000.0, 0.0, 1.0); return; }
    float eye;
    vec3 position = nsPosition(pixel, depth, eye);
    float near = 1.0 - nsRamp(eye, 40.0, 72.0);
    if (near <= 0.0) { fragColor = vec4(1.0, eye, 0.0, 1.0); return; }

    // Take the neighbour on the same surface on each axis, so silhouettes do not bend the normal.
    float eyeA, eyeB;
    ivec2 a = ivec2(max(pixel.x - 1, 0), pixel.y), b = ivec2(min(pixel.x + 1, limit.x), pixel.y);
    vec3 left = nsPosition(a, texelFetch(SceneDepth, a, 0).r, eyeA);
    vec3 right = nsPosition(b, texelFetch(SceneDepth, b, 0).r, eyeB);
    vec3 across = pixel.x > 0 && (pixel.x == limit.x || abs(eyeA - eye) < abs(eyeB - eye)) ? position - left : right - position;
    a = ivec2(pixel.x, max(pixel.y - 1, 0)); b = ivec2(pixel.x, min(pixel.y + 1, limit.y));
    left = nsPosition(a, texelFetch(SceneDepth, a, 0).r, eyeA);
    right = nsPosition(b, texelFetch(SceneDepth, b, 0).r, eyeB);
    vec3 along = pixel.y > 0 && (pixel.y == limit.y || abs(eyeA - eye) < abs(eyeB - eye)) ? position - left : right - position;
    vec3 normal = cross(across, along);
    normal *= inversesqrt(max(dot(normal, normal), 1e-20));
    if (dot(normal, position) > 0.0) normal = -normal;

    float reach = clamp(Occlusion.y * Occlusion.z / max(eye, 0.05), 3.0, Frame.y * 0.12);
    // Every pixel of a 3 by 3 tile turns the spiral differently. The composite averages exactly one tile,
    // so the pattern cancels instead of showing as grain.
    int tile = cell.x % 3 + 3 * (cell.y % 3);
    float turn = float((tile * 5) % 9) * 0.6981317;
    float shift = (float((tile * 7) % 9) + 0.5) / 9.0;
    int taps = int(clamp(Occlusion.w, 1.0, 18.0));
    float blocked = 0.0;
    for (int i = 0; i < 18; ++i) {
        if (i >= taps) break;
        float angle = float(i) * 2.3999632 + turn;
        ivec2 tap = clamp(pixel + ivec2(vec2(cos(angle), sin(angle)) * reach * (float(i) + shift) / float(taps)), ivec2(0), limit);
        float other = texelFetch(SceneDepth, tap, 0).r;
        if (other <= 0.0) continue;
        vec3 offset = nsPosition(tap, other, eyeA) - position;
        float square = dot(offset, offset);
        // Anything further than the radius is another object. Letting it darken this one is what draws halos.
        float inside = max(0.0, 1.0 - square / max(Occlusion.y * Occlusion.y, 0.0001));
        float raised = dot(offset, normal) - 0.015 - 0.0015 * eye;
        blocked += max(raised, 0.0) / sqrt(square + 0.0025) * inside;
    }
    float open = 1.0 - clamp(3.0 * blocked / float(taps), 0.0, 1.0);
    fragColor = vec4(mix(1.0, open, near), eye, 0.0, 1.0);
}
#endif

#ifdef NATIVE_GLOW
#ifdef NATIVE_VOLUME
layout(std140) uniform ShadowData { mat4 ShadowProjection; vec4 ShadowSettings; };
uniform sampler2D ShadowMap; // reversed as well

// Sunlit air between the eye and what it sees, tested against the same map that shadows the ground. Trees and hills cut
// real shafts out of it, wherever the sun stands.
float nsSunlitAir(vec3 ray, float range, float jitter) {
    float radius = max(ShadowSettings.y, 1.0);
    float reach = min(range, 0.92 * radius);
    float air = reach / (reach + 30.0); // thickens quickly at first, so a forest has shafts as well as a valley
    ivec2 limit = textureSize(ShadowMap, 0) - 1;
    float lit = 0.0;
    for (int i = 0; i < 14; ++i) {
        vec3 place = (ShadowProjection * vec4(ray * (reach * (float(i) + jitter) / 14.0), 1.0)).xyz;
        vec2 uv = place.xy * 0.5 + 0.5;
        if (uv.x <= 0.0 || uv.y <= 0.0 || uv.x >= 1.0 || uv.y >= 1.0 || place.z <= 0.0 || place.z >= 1.0) { lit += 1.0; continue; }
        lit += texelFetch(ShadowMap, min(ivec2(uv * vec2(limit + 1)), limit), 0).r > place.z + 0.0004 ? 0.0 : 1.0;
    }
    float towards = max(dot(ray, SunDir.xyz), 0.0);
    towards *= towards;
    // Squared, so that a gap in the trees stands out against the half-lit air around it.
    lit /= 14.0;
    return lit * lit * air * (0.22 + 0.78 * towards * towards);
}
#endif

// Beams under water: a slow pattern on the surface, followed down along the sun.
float nsBeams(vec3 ray, float range, float jitter) {
    vec2 slant = SunDir.xz / max(SunDir.y, 0.35);
    float reach = min(range, 28.0);
    float sum = 0.0;
    for (int i = 0; i < 8; ++i) {
        vec3 place = ray * (reach * (float(i) + jitter) / 8.0) + CameraWrap.xyz;
        vec2 top = place.xz - slant * place.y;
        float beam = cos(dot(top, vec2(97.0, 59.0)) * 0.02454369 + Frame.z * 5.0 * 0.09817477)
            + cos(dot(top, vec2(-73.0, 131.0)) * 0.02454369 - Frame.z * 7.0 * 0.09817477)
            + cos(dot(top, vec2(163.0, -107.0)) * 0.02454369 + Frame.z * 9.0 * 0.09817477);
        beam = max(beam * 0.3333333, 0.0);
        sum += beam * beam * nsRamp(beam, 0.1, 0.7);
    }
    return clamp(sum / 8.0 * 5.0 * reach / (reach + 10.0), 0.0, 1.0);
}

void main() {
    vec2 uv = gl_FragCoord.xy * 4.0 / Frame.xy;
    vec2 texel = 1.0 / Frame.xy;
    ivec2 pixel = min(ivec2(uv * Frame.xy), ivec2(Frame.xy) - 1);
    float depth = texelFetch(SceneDepth, pixel, 0).r;
    bool sky = depth <= 0.0;
    vec3 color = 0.25 * (textureLod(Scene, uv + texel * vec2(-1.0, -1.0), 0.0).rgb + textureLod(Scene, uv + texel * vec2(1.0, -1.0), 0.0).rgb
        + textureLod(Scene, uv + texel * vec2(-1.0, 1.0), 0.0).rgb + textureLod(Scene, uv + texel * vec2(1.0, 1.0), 0.0).rgb);
    float high = max(color.r, max(color.g, color.b));
    float low = min(color.r, min(color.g, color.b));
    // Fire and lava are bright and coloured. Snow is bright and white, and must not glow. In the sky only the sun disc may.
    float bright = sky ? nsRamp(low, 0.90, 1.0) : nsRamp(high - 0.5 * low, Glow.y, Glow.y + 0.3);
    float rays = 0.0;
    float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    if (Glow.z > 0.0 && Dive.x < 0.5 && SunScreen.z > 0.0) {
        vec2 path = SunScreen.xy - uv;
        float away = length(path * vec2(SunScreen.w, 1.0));
        float fade = max(0.0, 1.0 - away / 1.1);
        if (fade > 0.0) {
            for (int i = 0; i < 8; ++i) {
                vec2 at = uv + path * ((float(i) + jitter) / 8.0);
                if (at.x < 0.0 || at.y < 0.0 || at.x >= 1.0 || at.y >= 1.0) continue;
                rays += texelFetch(SceneDepth, ivec2(at * Frame.xy), 0).r <= 0.0 ? 0.125 : 0.0;
            }
            rays *= fade * fade * SunScreen.z;
        }
    }
    if (Glow.z > 0.0) {
        float eye;
        vec3 position = nsPosition(pixel, max(depth, 0.0000001), eye);
        float range = max(length(position), 0.001);
        if (Dive.x > 0.5) rays = nsBeams(position / range, range, jitter);
#ifdef NATIVE_VOLUME
        // The sun's own streaks, which reach beyond the shadow map, on top of the air it lights.
        else rays = min(nsSunlitAir(position / range, range, jitter) * (sky ? 0.55 : 1.0) + 0.45 * rays, 1.0);
#endif
    }
    fragColor = vec4(color * bright, rays);
}
#endif

#ifdef NATIVE_DOWN
// A quarter of the size: four filtered reads cover all sixteen texels.
void main() {
    vec2 size = vec2(textureSize(Scene, 0));
    vec2 uv = gl_FragCoord.xy * 4.0 / size;
    vec2 texel = 1.0 / size;
    fragColor = 0.25 * (textureLod(Scene, uv - texel, 0.0) + textureLod(Scene, uv + texel, 0.0)
        + textureLod(Scene, uv + texel * vec2(1.0, -1.0), 0.0) + textureLod(Scene, uv + texel * vec2(-1.0, 1.0), 0.0));
}
#endif

#if defined(NATIVE_BLUR_X) || defined(NATIVE_BLUR_Y)
void main() {
    vec2 size = vec2(textureSize(Scene, 0));
    vec2 uv = gl_FragCoord.xy / size;
#ifdef NATIVE_BLUR_X
    vec2 texel = vec2(1.0 / size.x, 0.0);
#else
    vec2 texel = vec2(0.0, 1.0 / size.y);
#endif
    // Nine Gaussian weights in five filtered reads; they sum to one.
    fragColor = textureLod(Scene, uv, 0.0) * 0.22702703
        + (textureLod(Scene, uv + texel * 1.38461538, 0.0) + textureLod(Scene, uv - texel * 1.38461538, 0.0)) * 0.31621622
        + (textureLod(Scene, uv + texel * 3.23076923, 0.0) + textureLod(Scene, uv - texel * 3.23076923, 0.0)) * 0.07027027;
}
#endif

#ifdef NATIVE_COMPOSITE
uniform sampler2D OcclusionTex;
uniform sampler2D GlowTex;
uniform sampler2D WideTex;

// One full tile of the half-size occlusion, taken only from samples on this surface.
float nsOpen(ivec2 pixel, float eye) {
    ivec2 limit = textureSize(OcclusionTex, 0) - 1;
    ivec2 centre = pixel / 2;
    float tolerance = 0.06 + eye * 0.04;
    float sum = 0.0, weight = 0.0;
    for (int y = -1; y <= 1; ++y) for (int x = -1; x <= 1; ++x) {
        vec2 value = texelFetch(OcclusionTex, clamp(centre + ivec2(x, y), ivec2(0), limit), 0).rg;
        float w = max(0.0, 1.0 - abs(value.g - eye) / tolerance);
        sum += value.r * w;
        weight += w;
    }
    return weight > 0.001 ? sum / weight : 1.0;
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec3 source = texelFetch(Scene, pixel, 0).rgb;
    float depth = texelFetch(SceneDepth, pixel, 0).r;
    float eye;
    vec3 position = nsPosition(pixel, max(depth, 0.0000001), eye);
    // Derivatives come first: they are undefined inside a branch that neighbouring pixels skip.
    vec3 normal = cross(dFdx(position), dFdy(position));
    normal *= inversesqrt(max(dot(normal, normal), 1e-20));
    vec3 color = source * source;
    float range = max(length(position), 0.001);
    vec3 ray = position / range;
    if (depth > 0.0) {
        if (Occlusion.x > 0.0) {
            float shade = (1.0 - nsOpen(pixel, eye)) * Occlusion.x;
            // Caves are dark already. Contact shade there may only hint at the shape.
            shade = min(shade * mix(0.30, 1.0, clamp(nsLuma(color) * 10.0, 0.0, 1.0)), KeyColor.w);
            color *= 1.0 - shade * (1.0 - 0.15 * min(FillColor.rgb, vec3(2.0)));
        }
        if (HandLight.w > 0.0) {
            float lit = nsFalloff(range, HandLight.w) * (0.35 + 0.65 * abs(dot(normal, ray)));
            // The light sits at the eye, so nothing it reaches can be in its shadow. Bright surfaces gain nothing.
            color += color * HandLight.rgb * (lit * (1.0 - clamp(nsLuma(color) * 1.8, 0.0, 1.0)));
        }
        for (int i = 0; i < 4; ++i) {
            if (float(i) >= CameraWrap.w) break;
            float near = nsFalloff(length(position - CoolLights[i].xyz), CoolLights[i].w);
            color = mix(color, nsLuma(color) * CoolColors[i].rgb, near * CoolColors[i].w);
        }
        if (Haze.x > 0.0) {
            float towards = max(dot(ray, SunDir.xyz), 0.0);
            towards *= towards;
            vec3 air = Horizon.rgb * mix(vec3(1.0), KeyColor.rgb, Haze.w * towards * towards);
            color = mix(color, air, Haze.x * nsRamp(range, Haze.y, Haze.z));
        }
    } else if (Grade.w > 0.0) {
        // The sky around a low sun burns in its colour, strongest along the horizon.
        float towards = max(dot(ray, SunDir.xyz), 0.0);
        towards *= towards;
        float band = 1.0 - nsRamp(abs(ray.y), 0.0, 0.55);
        color *= mix(vec3(1.0), KeyColor.rgb * 1.25, Grade.w * band * (0.25 + 0.75 * towards));
    }
    if (Dive.x > 0.5) {
        // Red fades first with distance; near things keep their own colours.
        color *= mix(vec3(1.0), vec3(0.58, 0.92, 1.0), nsRamp(range, 2.0, Dive.y));
    }
    if (Glow.x + Glow.z > 0.0) {
        vec4 glow = textureLod(GlowTex, gl_FragCoord.xy / Frame.xy, 0.0);
        color += glow.rgb * glow.rgb * Glow.x + (Dive.x > 0.5 ? vec3(0.30, 0.80, 1.0) : KeyColor.rgb) * (glow.a * Glow.z);
    }
    if (Glow.w > 0.0) {
        vec3 wide = textureLod(WideTex, gl_FragCoord.xy / Frame.xy, 0.0).rgb;
        color += wide * wide * Glow.w;
    }
    // Sunlit colours lean to the sun, shaded ones to the sky.
    if (FillColor.w > 0.0) color *= mix(vec3(1.0), mix(FillColor.rgb, KeyColor.rgb, nsRamp(nsLuma(color), 0.01, 0.22)), FillColor.w * (1.0 - nsRamp(nsLuma(color), 0.6, 0.95)));
    if (Grade.x > 0.0 && depth > 0.0) {
        // Night leans to indigo, except where a lamp reaches: warm or bright pixels keep their colour.
        float luma = nsLuma(color);
        float warm = clamp((color.r - color.b) * 8.0 / max(color.r + color.g + color.b, 0.0005), 0.0, 1.0);
        color = mix(color, luma * vec3(0.62, 0.84, 2.60), Grade.x * (1.0 - warm) * (1.0 - nsRamp(luma, 0.03, 0.18)));
    }
    color *= Tone.x;
    if (Grade.z != 1.0) color = max(mix(vec3(nsLuma(color)), color, Grade.z), vec3(0.0));
    if (Grade.y > 0.0) color = nsFilmColor(color, Tone.y, Tone.z, Grade.y);
    else if (Tone.w > 0.5) color = nsToneColor(color, Tone.y, Tone.z);
    if (any(isnan(color)) || any(isinf(color))) color = source * source;
    color = sqrt(clamp(color, 0.0, 1.0));
    // Just under half a step: breaks up bands in smooth gradients and can never change an untouched pixel.
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
    fragColor = vec4(color + noise * 0.96 / 255.0, 1.0);
}
#endif
