#version 330
#extension GL_ARB_separate_shader_objects : require

// The GUI pipeline has no fog block, so the GUI build must not declare one.
#ifndef PORTAL_GUI
#include <minecraft:fog.glsl>
#endif
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>

// Portal surfaces with depth. The settings live in a small texture (PortalParams.java), one row per use:
//   row 0 Nether portals, row 1 End portals, row 2 the lab's preview, row 3 the travel overlay.
//   texel 0: first colour, a = look (0 vortex, 1 rift, 2 starfield, 3 liquid)
//   texel 1: second colour, a = swirl speed (0..4)
//   texel 2: r = depth (0..2), g = edge glow (0..2), b = shimmer (0..1), a = mode (0 surface, 1 tunnel overlay, 2 veil)
//   texel 3: GUI only: r = yaw, g = pitch (0..1 for -90..90 degrees), b = aspect (width / height / 4), a = strength
uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 local;
layout(location = 4) in vec3 vertexPosition;
layout(location = 5) in vec3 vertexNormal;

layout(location = 0) out vec4 fragColor;

#define TAU 6.2831853

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1, 0)), u.x), mix(hash12(i + vec2(0, 1)), hash12(i + vec2(1, 1)), u.x), u.y);
}
float fbm(vec2 p) {
    float v = 0.0, a = 0.5;
    for (int i = 0; i < 5; i++) { v += a * noise(p); p = p * 2.03 + vec2(17.1, 9.2); a *= 0.5; }
    return v;
}

vec4 param(int x, int row) { return texelFetch(Sampler0, ivec2(x, row), 0); }

// One slice of the portal's interior at point p (blocks from the centre); later slices lie deeper.
vec3 slice(int look, vec2 p, float t, float speed, float layer, vec3 a, vec3 b) {
    float r = length(p), ang = atan(p.y, p.x);
    if (look == 1) {
        // Rift: dark energy split by bright, slowly crawling veins.
        float n = fbm(p * 1.6 + vec2(layer * 3.1, t * 0.15 * speed));
        float vein = exp(-abs(n - 0.5) * 38.0);
        return mix(b * 0.12, a, vein) * (0.55 + 0.45 * vein) + b * fbm(p * 0.7 - t * 0.05) * 0.12;
    }
    if (look == 2) {
        // Starfield: drifting nebula and stars that sit at different depths, like the End's own sky.
        vec2 q = p * (1.2 + layer * 0.35) + vec2(layer * 7.3, t * 0.02 * speed);
        vec2 cell = floor(q * 6.0), f = fract(q * 6.0) - 0.5;
        float star = hash12(cell + layer);
        float twinkle = 0.6 + 0.4 * sin(t * 2.0 + star * 40.0);
        float point = (1.0-smoothstep(0.0,0.12,length(f + (vec2(hash12(cell + 3.1), hash12(cell + 7.7)) - 0.5) * 0.6))) * step(0.82, star) * twinkle;
        float cloud = fbm(q * 0.8 + t * 0.03 * speed);
        return mix(b, a, cloud) * cloud * 0.55 + vec3(point) * mix(vec3(1.0), a, 0.3) * 1.4;
    }
    if (look == 3) {
        // Liquid: a rippling surface with caustic light running across it.
        vec2 q = p * 2.2 + layer;
        float w = fbm(q + vec2(t * 0.25 * speed, -t * 0.18 * speed));
        float caustic = pow(1.0 - abs(sin((w + fbm(q * 1.7 - t * 0.1)) * TAU)), 6.0);
        return mix(b * 0.35, a, w) + vec3(caustic) * mix(a, vec3(1.0), 0.5) * 0.6;
    }
    // Vortex: a logarithmic spiral turning in toward a bright centre, its arms frayed by noise.
    float spiral = ang + log(r + 0.06) * 2.4 - t * 0.6 * speed + layer * 0.9;
    float arms = 0.5 + 0.5 * sin(spiral * 3.0 + fbm(p * 1.4 + layer) * 4.0);
    float core = exp(-r * 2.2);
    return mix(b * 0.25, a, arms * arms) * (0.45 + 0.55 * arms) + mix(a, vec3(1.0), 0.6) * core * 0.9;
}

// The interior seen along `view` (portal space: x, y in the plane, z into it), as stacked slices.
vec3 interior(int look, vec2 p, vec3 view, float t, float speed, float depth, vec3 a, vec3 b) {
    vec2 drift = view.xy / max(view.z, 0.3);
    vec3 col = vec3(0.0);
    float weight = 1.0, total = 0.0;
    for (int i = 0; i < 6; i++) {
        float z = float(i) * 0.32 * depth;
        col += slice(look, p + drift * z, t + float(i) * 1.7, speed, float(i), a, b) * weight;
        total += weight;
        weight *= 0.6;
    }
    return col / total * 1.6;
}

// Light rushing past during travel: streaks pouring out from the centre of the screen.
vec3 tunnel(vec2 p, float t, float speed, vec3 a, vec3 b) {
    float r = length(p), ang = atan(p.y, p.x);
    float streak = pow(noise(vec2(ang * 18.0, log(r + 0.02) * 3.0 - t * 2.5 * max(0.5, speed))), 5.0);
    float swirl = 0.5 + 0.5 * sin(ang * 4.0 + log(r + 0.05) * 3.0 - t * 1.5);
    return mix(b * 0.3, a, swirl) * (0.4 + 0.6 * smoothstep(0.0, 1.0, r)) + vec3(streak) * mix(a, vec3(1.0), 0.6) * 2.0;
}

void main() {
    float t = GameTime * 1200.0;
    int code = int(vertexColor.b * 255.0 + 0.5);
#ifdef PORTAL_GUI
    int row = code;
#else
    // b = axis + 4 * row: row 0 Nether, 1 End, 4..7 the portal capes.
    int row = code >> 2;
#endif
    vec4 p0 = param(0, row), p1 = param(1, row), p2 = param(2, row), p3 = param(3, row);
    int look = int(p0.a * 255.0 + 0.5);
    vec3 a = p0.rgb, b = p1.rgb;
    float speed = p1.a * 4.0, depth = p2.r * 2.0, glow = p2.g * 2.0, shimmer = p2.b;
    int mode = int(p2.a * 255.0 + 0.5);

    vec2 extent;
    vec2 p;
    vec3 view;
#ifdef PORTAL_GUI
    float aspect = max(0.1, p3.b * 4.0);
    extent = vec2(1.5 * aspect, 1.5);
    p = (local - 0.5) * 2.0 * extent * vec2(1.0, -1.0);
    float yaw = (p3.r - 0.5) * 3.14159, pitch = (p3.g - 0.5) * 3.14159;
    view = normalize(vec3(sin(yaw) + p.x * 0.18, sin(pitch) + p.y * 0.18, 1.0));
    if (mode == 1 || mode == 2) {
        float strength = p3.a * vertexColor.a;
        vec2 q = (local - 0.5) * vec2(aspect * 2.0, 2.0);
        float r = length(q);
        vec3 col = mode == 1 ? tunnel(q, t, speed, a, b) : mix(b, a, 0.5 + 0.5 * sin(t * 0.8 + r * 3.0)) * 0.8;
        // The centre clears first as the effect fades, so the world shows through from the middle out.
        float cover = clamp(strength * 1.6 - (1.0 - smoothstep(0.0, 1.2, r)) * (1.0 - strength) * 1.4, 0.0, 1.0);
        fragColor = vec4(col, cover) * ColorModulator;
        return;
    }
#else
    extent = vec2(vertexColor.r, vertexColor.g) * 25.5;
    p = local;
    int axis = code & 3;
    vec3 tangent = axis == 0 ? vec3(1, 0, 0) : axis == 1 ? vec3(0, 0, 1) : vec3(1, 0, 0);
    vec3 bitangent = axis == 2 ? vec3(0, 0, 1) : vec3(0, 1, 0);
    vec3 normal = axis == 0 ? vec3(0, 0, 1) : axis == 1 ? vec3(1, 0, 0) : vec3(0, 1, 0);
    if (axis == 3) {
        // A cape: the surface turns with the cloth, so its frame comes from the cloth's own normal.
        normal = normalize(vertexNormal);
        tangent = normalize(cross(abs(normal.y) < 0.95 ? vec3(0, 1, 0) : vec3(1, 0, 0), normal));
        bitangent = cross(normal, tangent);
    }
    vec3 ray = normalize(vertexPosition);
    view = vec3(dot(ray, tangent), dot(ray, bitangent), abs(dot(ray, normal)));
#endif
    // How far inside the frame this point is (blocks); the edge shimmers and glows.
    float edge = min(extent.x - abs(p.x), extent.y - abs(p.y));
    float nearEdge = exp(-max(edge, 0.0) * 3.0);
    p += (vec2(noise(p * 3.0 + t * 0.9), noise(p * 3.0 - t * 0.8 + 5.0)) - 0.5) * shimmer * (0.08 + 0.35 * nearEdge);
    vec3 col = interior(look, p, view, t, speed, depth, a, b);
#ifndef PORTAL_GUI
    if (axis == 3 && look == 2) {
        // A diagonal stellar band gives the cloth a composition while the deeper stars retain their parallax.
        vec2 sky = local + view.xy*0.10*depth;
        float dust = fbm(sky*2.2+vec2(3.2,t*speed*0.012));
        float lane = sky.x-0.46*sky.y + 0.35*(dust-0.5);
        float band = exp(-3.8*lane*lane);
        col *= 0.66+0.35*band;
        col += mix(a,b,0.42) * (band*0.48*smoothstep(0.31,0.7,dust))
               * (1.0-0.83*exp(-24.0*abs(lane+0.09)));
    }
#endif
    float rim = exp(-max(edge, 0.0) * 9.0) * (0.75 + 0.25 * sin(t * 3.0 + (p.x + p.y) * 4.0));
    col += mix(a, vec3(1.0), 0.35) * rim * glow;
    vec4 result = vec4(col, vertexColor.a) * ColorModulator;
#ifdef PORTAL_GUI
    fragColor = result;
#else
    fragColor = apply_fog(result, sphericalVertexDistance, cylindricalVertexDistance,
                          FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
#endif
}
