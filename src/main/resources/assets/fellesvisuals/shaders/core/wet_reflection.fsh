#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform sampler2D WetGrid;
uniform sampler2D Traced;
layout(std140) uniform WetData {
    mat4 ViewProj;
    mat4 InvViewProj;
    vec4 CameraGrid; // camera position in the wet-ground grid, grid side
    vec4 Params;     // strength, puddle coverage, rain, seconds
    vec4 Screen;     // output size, 1 when clip depth runs 0..1, grid radius
    vec4 WorldOrigin; // periodic world origin (gridMinX mod 4096, gridMinZ mod 4096) so puddles stay world-locked
};
layout(location = 0) out vec4 fragColor;

const int STEPS = 22, REFINE = 5;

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

vec3 relativeAt(vec2 uv, float depth) {
    float z = Screen.z > 0.5 ? depth : depth * 2.0 - 1.0;
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, z, 1.0);
    return p.xyz / p.w;
}

// How wet this point of the ground is, or -1 when it is not wet ground. The grid stores each column's surface height.
float wetAt(vec3 relative, out vec2 worldPoint) {
    vec3 g = relative + CameraGrid.xyz;
    worldPoint = g.xz + WorldOrigin.xy;
    ivec2 cell = ivec2(floor(g.xz));
    if (cell.x < 0 || cell.y < 0 || cell.x >= int(CameraGrid.w) || cell.y >= int(CameraGrid.w)) return -1.0;
    vec4 t = texelFetch(WetGrid, cell, 0);
    if (t.a < 0.5 || t.b < 0.02) return -1.0;
    float height = (t.r * 255.0 + t.g * 255.0 * 256.0) / 256.0 - 128.0;
    if (abs(g.y - height) > 0.05) return -1.0;
    float fade = 1.0 - smoothstep(Screen.w - 4.0, Screen.w, length(g.xz - vec2(CameraGrid.w * 0.5)));
    return t.b * fade;
}

#ifdef COMPOSITE

void main() {
    vec2 uv = gl_FragCoord.xy / Screen.xy;
    float depth = texelFetch(SceneDepth, ivec2(gl_FragCoord.xy), 0).r;
    vec2 point;
    if (depth <= 0.0 || wetAt(relativeAt(uv, depth), point) < 0.0) discard;
    // A small blur over the half-resolution trace; the taps are rotated per pixel so no pattern shows.
    float a = hash12(gl_FragCoord.xy) * 6.2831853;
    // Rotate in pixel space so both axes stay 2.4 pixels long at every aspect ratio.
    vec2 axis = vec2(cos(a), sin(a)) * 2.4;
    vec2 ax = axis / Screen.xy, ay = vec2(-axis.y, axis.x) / Screen.xy;
    vec4 sum = texture(Traced, uv) * 0.32 + (texture(Traced, uv + ax) + texture(Traced, uv - ax) + texture(Traced, uv + ay) + texture(Traced, uv - ay)) * 0.17;
    if (sum.a < 0.004) discard;
    fragColor = vec4(sum.rgb / sum.a, sum.a);
}

#else

// Slow ripples, plus quick drop rings while it is raining. Evaluated in world-locked periodic coordinates.
vec2 surfaceSlope(vec2 p) {
    float t = Params.w;
    vec2 slope = vec2(periodicNoise(p * 1.7 + vec2(t * 0.22, 0.0), 4096.0) - 0.5, periodicNoise(p * 1.7 + vec2(4.1, t * 0.19), 4096.0) - 0.5) * 0.05;
    slope += vec2(periodicNoise(p * 7.0 + t * 0.5, 4096.0) - 0.5, periodicNoise(p * 7.0 - t * 0.43 + 9.0, 4096.0) - 0.5) * 0.022;
    if (Params.z > 0.01) {
        vec2 pScaled = p * 1.6;
        vec2 cell = floor(pScaled);
        float rainThresh = 1.0 - Params.z * 0.7;
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
            vec2 id = cell + vec2(x, y);
            float seed = hash12(mod(id, 2048.0));
            if (seed < rainThresh) continue;
            vec2 center = id + 0.2 + 0.6 * vec2(hash12(mod(id + 13.0, 2048.0)), hash12(mod(id + 29.0, 2048.0)));
            vec2 delta = pScaled - center;
            float d = length(delta), age = fract(t * 1.3 + seed * 17.0);
            float diff = (d - age * 0.8) * 12.5;
            float ring = exp(-(diff * diff));
            float oneMinusAge = 1.0 - age;
            slope += delta / max(d, 0.01) * ring * (oneMinusAge * oneMinusAge) * 0.16;
        }
    }
    return slope;
}

void main() {
    vec2 uv = gl_FragCoord.xy / Screen.xy;
    float depth = texture(SceneDepth, uv).r;
    if (depth <= 0.0) { fragColor = vec4(0.0); return; }
    vec3 origin = relativeAt(uv, depth);
    vec2 point;
    float wet = wetAt(origin, point);
    if (wet < 0.0) { fragColor = vec4(0.0); return; }

    // The same world-locked broad patches as weather_puddle.fsh: standing water reflects clearly, damp ground faintly.
    float field = periodicNoise(point * 0.125, 512.0) * 0.76 + periodicNoise(point * 0.5 + vec2(19.0, -7.0), 2048.0) * 0.24;
    float threshold = mix(0.82, 0.33, Params.y) + (1.0 - wet) * 0.18;
    float puddle = smoothstep(threshold - 0.05, threshold + 0.05, field) * smoothstep(0.15, 0.65, wet);
    float wetness = smoothstep(0.08, 0.6, wet);

    float baseReflectivity = Params.x * 1.35 * wetness * mix(0.42, 1.0, puddle);
    if (baseReflectivity < 0.01) { fragColor = vec4(0.0); return; }

    vec2 slope = surfaceSlope(point) * mix(1.5, 0.75, puddle);
    vec3 normal = normalize(vec3(slope.x, 1.0, slope.y));
    vec3 view = normalize(origin);
    vec3 direction = reflect(view, normal);
    direction.y = max(direction.y, 0.015);
    direction = normalize(direction);
    float facing = max(dot(-view, normal), 0.0);
    float oneMinusFacing = 1.0 - facing;
    float o2 = oneMinusFacing * oneMinusFacing;
    float fresnel = 0.03 + 0.97 * (o2 * o2 * oneMinusFacing);
    float reflectivity = baseReflectivity * mix(0.5, 1.0, fresnel);
    if (reflectivity < 0.01) { fragColor = vec4(0.0); return; }

    float jitter = hash12(gl_FragCoord.xy + fract(Params.w) * 61.0);
    float along = 0.08 + 0.1 * jitter, stride = 0.22;
    float prevAlong = 0.0;
    vec4 clipOrigin = ViewProj * vec4(origin, 1.0);
    vec4 clipDir = ViewProj * vec4(direction, 0.0);
    vec2 hitUv = vec2(0.0);
    bool hit = false;
    for (int i = 0; i < STEPS && !hit; i++) {
        vec4 clip = clipOrigin + clipDir * along;
        if (clip.w <= 0.0) break;
        vec3 ndc = clip.xyz / clip.w;
        vec2 sampleUv = ndc.xy * 0.5 + 0.5;
        if (sampleUv.x < 0.0 || sampleUv.x > 1.0 || sampleUv.y < 0.0 || sampleUv.y > 1.0) break;
        float ray = Screen.z > 0.5 ? ndc.z : ndc.z * 0.5 + 0.5;
        float scene = texture(SceneDepth, sampleUv).r;
        // Reverse-Z: a larger depth is nearer the camera, so the ray has passed behind something.
        if (scene > ray && scene > 0.0) {
            vec3 p = origin + direction * along;
            float gap = length(relativeAt(sampleUv, scene)) - length(p);
            if (gap > -(stride * 2.2 + 0.4)) {
                float a = prevAlong, b = along;
                for (int k = 0; k < REFINE; k++) {
                    float middle = (a + b) * 0.5;
                    vec4 c = clipOrigin + clipDir * middle;
                    vec3 n = c.xyz / c.w;
                    vec2 u = n.xy * 0.5 + 0.5;
                    float r = Screen.z > 0.5 ? n.z : n.z * 0.5 + 0.5;
                    if (texture(SceneDepth, u).r > r) { b = middle; hitUv = u; } else a = middle;
                }
                if (hitUv == vec2(0.0)) hitUv = sampleUv;
                hit = true;
            }
        }
        prevAlong = along;
        along += stride;
        stride *= 1.2;
    }
    if (!hit) {
        // Nothing in the way: the ray reaches the sky. Use the sky pixel it points at when that is on screen.
        if (clipDir.w > 0.0) {
            vec2 skyUv = clipDir.xy / clipDir.w * 0.5 + 0.5;
            if (skyUv.x > 0.0 && skyUv.x < 1.0 && skyUv.y > 0.0 && skyUv.y < 1.0 && texture(SceneDepth, skyUv).r <= 0.0) { hitUv = skyUv; hit = true; }
        }
        if (!hit) { fragColor = vec4(0.0); return; }
    }
    vec2 edge = min(hitUv, 1.0 - hitUv);
    float fade = smoothstep(0.0, 0.05, edge.x) * smoothstep(0.0, 0.08, edge.y);
    vec3 color = texture(SceneColor, hitUv).rgb;
    float alpha = clamp(reflectivity * fade, 0.0, 0.85);
    // Premultiplied so that blurring toward empty neighbours does not darken the reflection.
    fragColor = vec4(color * alpha, alpha);
}

#endif
