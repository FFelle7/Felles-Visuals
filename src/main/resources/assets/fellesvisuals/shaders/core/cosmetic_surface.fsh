#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec4 lightMapColor;
layout(location = 4) in vec2 texCoord0;
layout(location = 5) in vec3 vertexNormal;
layout(location = 6) in vec3 vertexPosition;
layout(location = 7) flat in ivec2 material;
layout(location = 8) flat in vec3 lightDir0;
layout(location = 9) flat in vec3 lightDir1;
layout(location = 10) flat in vec3 orthoView;

layout(location = 0) out vec4 fragColor;

#define TAU 6.2831853

// Must match CosmeticStyle.id() and CosmeticMesh part ids.
#define S_SOLID 0
#define S_FIRE 1
#define S_GALAXY 2
#define S_STORM 3
#define S_GOLD 4
#define S_ECLIPSE 5
#define S_PRISMATIC 6
#define S_DIAMOND 7
#define S_SILVER 8
#define S_BLOODMOON 9
#define S_DARKNESS 10
#define S_SERAPH 11
#define S_AURORA 12
#define S_SAKURA 13
#define S_NEON 14
#define S_ROSE_QUARTZ 15
#define S_TIDEPOOL 16
#define S_THE_ABYSS 17
#define S_THORNROSE 18
#define S_BLEEDING_HEART 19
#define S_GHOST_ORCHID 20
#define S_EMBER_PETAL 21
#define S_NIGHTSHADE 22
#define S_BLACK_VELVET 23

#define P_MEMBRANE 0
#define P_BONE 1
#define P_BAND 2
#define P_TAIL 3
#define P_GEM 4
#define P_CAPE 5
#define P_HAT 6
#define P_FEATHER 7

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
vec2 hash22(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1, 0)), u.x), mix(hash12(i + vec2(0, 1)), hash12(i + vec2(1, 1)), u.x), u.y);
}
// Octaves finer than a pixel fade to their mean instead of aliasing into glitter.
float fbm(vec2 p) {
    float footprint = length(fwidth(p));
    float sum = 0.0, amp = 0.5, freq = 1.0;
    for (int i = 0; i < 5; i++) {
        float keep = 1.0 - smoothstep(0.25, 0.7, footprint * freq);
        sum += amp * mix(0.5, noise(p), keep);
        p = mat2(1.6, 1.2, -1.2, 1.6) * p + 7.13;
        amp *= 0.5;
        freq *= 2.0;
    }
    return sum / 0.96875;
}
// Exact distance to the nearest Voronoi border (x), the cell's random id (y) and distance to its centre (z).
vec3 voronoi(vec2 x) {
    vec2 n = floor(x), f = fract(x), mg = vec2(0.0), mr = vec2(0.0);
    float md = 8.0;
    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
        vec2 g = vec2(float(i), float(j));
        vec2 r = g + hash22(n + g) - f;
        float d = dot(r, r);
        if (d < md) { md = d; mr = r; mg = g; }
    }
    float border = 8.0;
    for (int j = -2; j <= 2; j++) for (int i = -2; i <= 2; i++) {
        vec2 g = mg + vec2(float(i), float(j));
        vec2 r = g + hash22(n + g) - f;
        if (dot(mr - r, mr - r) > 0.00001) border = min(border, dot(0.5 * (mr + r), normalize(r - mr)));
    }
    return vec3(border, hash12(n + mg), sqrt(md));
}
// An anti-aliased line of half width w around d = 0, constant in screen space at minimum.
float stroke(float d, float w) {
    float aa = fwidth(d) * 1.1 + 1e-5;
    return 1.0 - smoothstep(max(w - aa, 0.0), w + aa, abs(d));
}
float starField(vec2 p, float density, float t) {
    // Cells smaller than a few pixels would read as noise; let them fade out with distance.
    float visible = 1.0 - smoothstep(0.12, 0.35, length(fwidth(p)));
    if (visible <= 0.0) return 0.0;
    vec2 c = floor(p), f = fract(p);
    float light = 0.0;
    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
        vec2 g = vec2(float(i), float(j));
        float h = hash12(c + g);
        if (h > density) continue;
        float d = length(g + hash22(c + g + 3.7) - f);
        float twinkle = 0.55 + 0.45 * sin(t * (1.3 + 3.0 * fract(h * 17.0)) + h * 40.0);
        float size = 0.07 + 0.11 * fract(h * 13.0);
        light += (1.0 - smoothstep(0.0, size, d)) * twinkle * (0.35 + 0.65 * fract(h * 7.0));
    }
    return light * visible;
}
// Thin-film interference kept to the reference's pink -> violet -> blue -> mint cycle (no greens or yellows).
vec3 holo(float x) {
    return clamp(vec3(0.62, 0.52, 0.86) + vec3(0.38, 0.32, 0.18) * cos(TAU * (x + vec3(0.0, 0.25, 0.5))), 0.0, 1.0);
}
// Surface-gradient bump mapping from a scalar height field; needs no tangents.
vec3 bump(vec3 n, float h, float strength) {
    vec3 dpdx = dFdx(vertexPosition), dpdy = dFdy(vertexPosition);
    vec3 r1 = cross(dpdy, n), r2 = cross(n, dpdx);
    float det = dot(dpdx, r1);
    vec3 grad = sign(det) * (dFdx(h) * r1 + dFdy(h) * r2) * strength;
    return normalize(abs(det) * n - grad);
}
// Tuned crack lines: the iso-contour of warped fbm reads as branching lightning or gilded crackle.
float crackDistance(vec2 p, float t) {
    vec2 w = p + (vec2(fbm(p * 1.3 + vec2(t * 0.13, 0.0)), fbm(p * 1.3 + vec2(5.2, -t * 0.11))) - 0.5) * 1.3;
    return abs(fbm(w) - 0.5);
}

// A heart: two quick beats and a rest, travelling outward as the wave reaches further from the heart.
float heartbeat(float t, float distance_) {
    float phase = fract(t * 0.55 - distance_);
    float first = (phase - 0.08) / 0.035, second = (phase - 0.24) / 0.042;
    return exp(-first * first) + 0.7 * exp(-second * second);
}

struct Mat {
    vec3 albedo;   // lit diffuse colour
    vec3 env;      // mirror-like reflection of a simple sky
    vec3 spec;     // highlight colour from the two scene lights
    float gloss;
    vec3 glow;     // emissive light, independent of the world's light
    float height;  // bump height
    float bumpAmount;
    vec3 mirror;   // a perfect mirror's tint: reflects the studio() surroundings, for polished metal
};
Mat mat(vec3 albedo) { return Mat(albedo, vec3(0.0), vec3(0.0), 16.0, vec3(0.0), 0.0, 0.0, vec3(0.0)); }

// What polished metal mirrors: a dark floor, a bright softbox overhead, a crisp glint along the horizon and two
// tall strip lights at the sides, so every curve reads as clean, sharp bands of light and dark.
vec3 studio(vec3 r) {
    vec3 c = mix(vec3(0.1, 0.105, 0.12), vec3(0.36, 0.38, 0.42), smoothstep(-0.7, 0.05, r.y));
    c = mix(c, vec3(1.0), smoothstep(0.42, 0.8, r.y));
    c += vec3(0.9) * exp(-pow((r.y - 0.08) * 14.0, 2.0));
    float strip = smoothstep(0.8, 0.94, abs(r.x)) * smoothstep(-0.3, 0.15, r.y) * (1.0 - smoothstep(0.5, 0.68, r.y));
    return c + vec3(0.85, 0.9, 1.0) * strip;
}

// 0 for black, grey or white picks, 1 for a clearly coloured one: built-in accent colours fade out with it.
float colourfulness(vec3 c) {
    return smoothstep(0.08, 0.35, max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b)));
}

vec3 emissiveTint(vec3 c) {
    float m = max(max(c.r, c.g), c.b);
    return m < 0.04 ? vec3(1.0) : c / m;
}
// Turns a colour round the colour wheel by `turns` (a rotation about the grey axis); greys stay grey.
vec3 hueShift(vec3 c, float turns) {
    float a = turns * TAU;
    vec3 k = vec3(0.57735);
    return c * cos(a) + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - cos(a));
}

/**
 * Deep space: a crisp two-armed spiral galaxy carved by dark cosmic dust lanes, nested inside rich
 * layered nebula clouds and sharp multi-scale starlight. Colours shift harmoniously around `hue`.
 */
vec3 galaxySpace(vec2 p, vec2 centre, float radius, vec3 hue, float t) {
    vec2 d = p - centre;
    float spin = t * 0.035;
    d = mat2(cos(spin), -sin(spin), sin(spin), cos(spin)) * d;
    d.y *= 1.32;
    float r = length(d) / radius;
    float angle = atan(d.y, d.x);
    float warp = (fbm(p * 6.5 + vec2(t * 0.015, -t * 0.01)) - 0.5) * 0.55;
    float phase = 2.0 * angle - log(r + 0.025) * 4.8 + warp;
    float armWave = 0.5 + 0.5 * cos(phase);
    float arms = pow(armWave, 3.8) * exp(-r * 2.15) * smoothstep(0.0, 0.08, r);
    // Dark absorbing dust lane hugging the concave inner side of each arm gives real cosmic contrast.
    float dustLane = pow(0.5 + 0.5 * cos(phase + 1.18), 3.6) * exp(-r * 1.7) * smoothstep(0.05, 0.28, r);
    float knots = fbm(p * 17.0 + vec2(t * 0.018, 0.0));
    float core = exp(-r * r * 38.0);
    float innerHalo = exp(-r * 4.2);
    vec2 q = p * 2.5 + vec2(t * 0.012, -t * 0.008);
    vec2 w = vec2(fbm(q + 1.3), fbm(q + 8.1));
    float nebula = smoothstep(0.38, 0.86, fbm(q + 1.9 * w));
    float wisps = smoothstep(0.52, 0.92, fbm(q * 2.2 + 2.8 * w + 4.7));
    float colourful = colourfulness(hue);
    vec3 magenta = mix(hue, emissiveTint(clamp(hueShift(hue, 0.12), 0.0, 1.0)), 0.78 * colourful);
    vec3 indigo = mix(hue, emissiveTint(clamp(hueShift(hue, -0.09), 0.0, 1.0)), 0.65 * colourful);
    vec3 coreLight = mix(magenta, vec3(1.0, 0.95, 1.0), 0.78);
    float stars = starField(p * 42.0, 0.15, t) * 0.75 + starField(p * 19.0 + 7.0, 0.07, t) * 1.35;
    vec3 bg = mix(vec3(0.010), vec3(0.016, 0.004, 0.038), colourful);
    vec3 cloud = indigo * nebula * 0.34 + magenta * wisps * 0.52;
    vec3 spiral = mix(hue, magenta, 0.58) * arms * (0.90 + 1.05 * knots) * 1.55
                + magenta * innerHalo * 0.42 + coreLight * core * 2.1;
    vec3 outCol = (bg + cloud + spiral) * (1.0 - 0.62 * dustLane);
    return outCol + vec3(0.97, 0.94, 1.0) * stars;
}

// The second tube of a neon piece: the chosen colour a third of the wheel on (cyan pairs with magenta).
vec3 neonSecond(vec3 hue) {
    return emissiveTint(clamp(hueShift(hue, 0.36), 0.0, 1.0));
}
// An anti-aliased grid line at every integer of x.
float gridLine(float x, float w) {
    float d = abs(fract(x - 0.5) - 0.5);
    float aa = fwidth(x) * 1.1 + 1e-5;
    return 1.0 - smoothstep(max(w - aa, 0.0), w + aa, d);
}
// Hexagonal cells: distance to the cell's edge (0 on it, 0.5 at the centre) and the cell's random id.
vec2 hexGrid(vec2 p) {
    const vec2 s = vec2(1.0, 1.7320508);
    vec4 centre = floor(vec4(p, p - vec2(0.5, 1.0)) / s.xyxy) + 0.5;
    vec4 off = vec4(p - centre.xy * s, p - (centre.zw + 0.5) * s);
    bool first = dot(off.xy, off.xy) < dot(off.zw, off.zw);
    vec2 local = abs(first ? off.xy : off.zw);
    vec2 id = first ? centre.xy : centre.zw + 0.5;
    return vec2(0.5 - max(dot(local, s * 0.5), local.x), hash12(id * 7.0 + 0.5));
}
// A five-petal cherry blossom of radius ~1 around the origin: x is its coverage, y runs 0 at the heart to 1 at
// the petal edge. Petals are rounded, with the small cleft at each tip that makes it a sakura and not a star.
vec2 blossom(vec2 q, float turn) {
    float r = length(q), a = atan(q.y, q.x) + turn;
    float lobe = abs(cos(a * 2.5));
    float edge = 0.42 + 0.58 * pow(lobe, 0.45) - 0.13 * smoothstep(0.93, 1.0, lobe);
    float aa = fwidth(r) * 1.2 + 1e-4;
    return vec2(1.0 - smoothstep(edge - aa, edge + aa, r), r / max(edge, 1e-3));
}
// Northern lights. q.x runs across in curtain widths; q.y is the height above the hems' resting line, 1 at the
// top of the display. Two curtains at different depths: each a wandering bright hem with rays streaming up
// from it, green at the foot, through teal, to violet where it thins out. Returns emitted light.
vec3 auroraLight(vec2 q, float t) {
    vec3 sky = vec3(0.0);
    for (int layer = 0; layer < 2; layer++) {
        float k = float(layer);
        float x = q.x * (1.0 + 0.31 * k) + k * 3.7;
        float phase = 2.18 * x + 0.23 * t + 0.54 * sin(3.4 * x - 0.17 * t);
        float hem = 0.09 + k * 0.20 + 0.16 * sin(phase) + 0.045 * sin(2.9 * phase);
        float above = q.y - hem;
        float reach = 0.42 + 0.27 * noise(vec2(x * 1.7 + t * 0.1, 6.0 + k));
        float altitude = clamp(above / reach, 0.0, 1.0);
        float rayX = x + 0.15 * altitude * cos(phase);
        float rays = noise(vec2(13.0 * rayX - 0.25 * t, k + 2.0));
        float strands = 0.5 + 0.5 * cos(71.0 * rayX + 2.8 * rays);
        strands = mix(strands, 0.5, smoothstep(1.0, 3.0, 71.0 * fwidth(rayX)));
        float drape = smoothstep(-0.014, 0.045, above) * pow(1.0 - altitude, 1.65);
        vec3 foot = mix(vec3(0.06, 0.90, 0.53), vec3(0.13, 0.48, 0.98), k);
        vec3 crown = mix(vec3(0.22, 0.54, 1.0), vec3(0.83, 0.23, 0.90), k);
        vec3 colour = mix(foot, crown, smoothstep(0.02, 0.67, altitude));
        sky += colour * drape * (0.25 + 0.83 * rays + 0.35 * strands);
        sky += foot * exp(-abs(above) * 38.0) * (0.20 + 0.46 * rays);
    }
    return sky;
}
// The aurora cape: a winter night. Curtains over a starry sky, a far ridge catching their light on its snow,
// and a line of black spruce in front. u across, v down, both 0..1.
vec3 auroraScene(float u, float v, float t) {
    vec3 lights = auroraLight(vec2(u * 2.2 + 1.0, (0.7 - v) / 0.72), t);
    vec3 col = mix(vec3(0.008, 0.016, 0.045), vec3(0.02, 0.07, 0.1), smoothstep(0.15, 0.85, v)) + lights * 1.1;
    vec2 sp = vec2(u * 10.0, v * 16.0);
    col += vec3(0.9, 0.95, 1.0) * (starField(sp * 2.2, 0.14, t) + starField(sp * 1.1 + 4.0, 0.07, t) * 1.3) * (1.0 - clamp(dot(lights, vec3(0.6)), 0.0, 1.0));
    float ridge = 0.79 - 0.13 * fbm(vec2(u * 3.0 + 2.0, 0.5)) - 0.04 * abs(sin(u * 5.0 + 1.0));
    float mountain = smoothstep(ridge - 0.004, ridge + 0.004, v);
    vec3 snow = vec3(0.02, 0.045, 0.07) + vec3(0.1, 0.5, 0.36) * exp(-(v - ridge) * 30.0) * 0.5;
    col = mix(col, snow, mountain);
    float tx = u * 13.0 + 0.3;
    float height = 0.05 + 0.06 * hash12(vec2(floor(tx), 3.0));
    float spruce = 0.955 - height * (1.0 - abs(fract(tx) - 0.5) * 2.0) + 0.006 * sin(v * 300.0);
    return mix(col, vec3(0.003, 0.007, 0.011), smoothstep(spruce - 0.004, spruce + 0.004, v));
}
// The sakura cape: blossoming branches against a soft rose dusk, petals drifting down past them.
vec3 sakuraScene(float u, float v, float t) {
    vec2 p = vec2(u, v * 1.6);
    vec3 col = mix(vec3(0.27, 0.22, 0.56), vec3(1.0, 0.66, 0.72), smoothstep(0.0, 1.0, v));
    // The last of the light, low and warm, and a veil of pink haze above it.
    col += vec3(1.0, 0.72, 0.60) * exp(-length((p - vec2(0.64, 1.3)) * vec2(1.0, 1.35)) * 2.3) * 0.42;
    col += vec3(0.95, 0.55, 0.75) * smoothstep(0.42, 0.78, fbm(vec2(u * 2.0 + t * 0.012, v * 3.0))) * 0.09;
    // The branch climbs from the lower left; a twig forks off it, and a second bough reaches in from the top right.
    float by = 1.2 - 0.62 * u + 0.05 * sin(u * 6.0), ty = 1.02 - 0.95 * (u - 0.32);
    float bark = (1.0 - smoothstep(0.0, 0.006, abs(p.y - by) - mix(0.03, 0.009, u)))
               + (1.0 - smoothstep(0.0, 0.005, abs(p.y - ty) - 0.008)) * step(0.32, u) * step(u, 0.74);
    float bough = 0.16 + 0.62 * (1.0 - u) * (1.0 - u);
    bark += (1.0 - smoothstep(0.0, 0.005, abs(p.y - bough) - mix(0.006, 0.02, u))) * step(0.42, u);
    col = mix(col, vec3(0.13, 0.055, 0.07), clamp(bark, 0.0, 1.0));
    for (int i = 0; i < 14; i++) {
        float fi = float(i), h = hash12(vec2(fi, 4.0));
        bool twig = i > 5 && i < 9, high = i >= 9;
        float bu = high ? 0.47 + 0.115 * (fi - 9.0) + 0.04 * h : twig ? 0.4 + 0.11 * (fi - 6.0) + 0.05 * h : 0.07 + 0.165 * fi + 0.04 * h;
        float cy = high ? 0.16 + 0.62 * (1.0 - bu) * (1.0 - bu) : twig ? 1.02 - 0.95 * (bu - 0.32) : 1.2 - 0.62 * bu + 0.05 * sin(bu * 6.0);
        vec2 centre = vec2(bu, cy + (hash12(vec2(fi, 9.0)) - 0.5) * 0.09);
        vec2 b = blossom((p - centre) / (0.075 + 0.04 * h), h * 12.0 + 0.2 * sin(t * 0.5 + fi));
        vec3 petal = mix(vec3(0.96, 0.4, 0.62), vec3(1.0, 0.93, 0.96), smoothstep(0.08, 0.7, b.y));
        petal = mix(vec3(1.0, 0.8, 0.42), petal, smoothstep(0.1, 0.18, b.y));
        col = mix(col, petal, b.x);
    }
    vec2 g = vec2(u * 3.0 + 0.25 * sin(v * 5.0 + t * 0.3), v * 4.8 - t * 0.09);
    vec2 cell = floor(g), f = fract(g) - 0.5 - (hash22(cell) - 0.5) * 0.5;
    float turn = hash12(cell + 5.0) * TAU + t * 0.6;
    f = mat2(cos(turn), -sin(turn), sin(turn), cos(turn)) * f;
    float fall = (1.0 - smoothstep(0.7, 1.0, length(f * vec2(9.0, 16.0)))) * step(hash12(cell + 1.0), 0.72);
    col = mix(col, vec3(1.0, 0.86, 0.92), fall * 0.9);
    // A nearer, sparser layer of larger petals.
    g = vec2(u * 1.9 - 0.2 * sin(v * 4.0 + t * 0.26), v * 3.0 - t * 0.14);
    cell = floor(g); f = fract(g) - 0.5 - (hash22(cell + 9.0) - 0.5) * 0.5;
    turn = hash12(cell + 15.0) * TAU - t * 0.5;
    f = mat2(cos(turn), -sin(turn), sin(turn), cos(turn)) * f;
    fall = (1.0 - smoothstep(0.7, 1.0, length(f * vec2(6.5, 11.5)))) * step(hash12(cell + 11.0), 0.42);
    return mix(col, vec3(1.0, 0.78, 0.88), fall * 0.92);
}
// The neon cape: a striped sun sinking behind wire mountains over a grid that rushes toward you.
vec3 neonScene(float u, float v, vec3 hue, vec3 hue2, float t) {
    vec2 p = vec2(u - 0.5, v * 1.6);
    float horizon = 1.0;
    vec3 col;
    if (p.y < horizon) {
        float k = p.y / horizon;
        col = mix(vec3(0.012, 0.006, 0.04), hue2 * 0.3, pow(k, 2.4));
        col += vec3(0.9, 0.92, 1.0) * starField(p * 26.0, 0.12, t) * (1.0 - k);
        vec2 d = p - vec2(0.0, 0.62);
        float r = length(d), radius = 0.31;
        float disc = 1.0 - smoothstep(radius - 0.006, radius + 0.006, r);
        float band = (d.y + radius) / (2.0 * radius);
        float slit = step(0.42, band) * step(fract(band * 9.0 - t * 0.06), 0.14 + 0.34 * band);
        vec3 sun = mix(mix(hue, vec3(1.0), 0.35), hue2, smoothstep(0.1, 0.95, band));
        col = mix(col + hue2 * exp(-max(r - radius, 0.0) * 8.0) * 0.4, sun * 1.15, disc * (1.0 - slit));
        float peaks = 0.05 + 0.13 * abs(fract(p.x * 2.3 + 0.2) - 0.5) + 0.05 * abs(fract(p.x * 5.1 + 0.4) - 0.5);
        float ridge = horizon - peaks * smoothstep(0.1, 0.32, abs(p.x) + 0.04);
        col = mix(col, vec3(0.012, 0.006, 0.035), smoothstep(ridge - 0.004, ridge + 0.004, p.y));
        col += hue * stroke(p.y - ridge, 0.007) * 0.9 * step(0.001, horizon - ridge);
    } else {
        float depth = p.y - horizon;
        float z = 0.12 / (depth + 0.02);
        float gx = p.x * z * 4.0, gz = z * 1.6 + t * 0.6;
        float keep = 1.0 - smoothstep(0.25, 0.7, fwidth(gx) + fwidth(gz));
        float lines = max(gridLine(gx, 0.04), gridLine(gz, 0.06)) * keep;
        col = vec3(0.012, 0.005, 0.035) + hue * lines * (0.3 + 0.9 * smoothstep(0.0, 0.45, depth)) + hue2 * exp(-depth * 9.0) * 0.45;
    }
    return col + mix(hue2, vec3(1.0), 0.5) * stroke(p.y - horizon, 0.008);
}

// The Divine family shares its geometry and filigree but has distinct materials.
bool divineFamily(int style) {
    return style == S_GOLD || style == S_DIAMOND || style == S_SILVER || style == S_BLOODMOON || style == S_DARKNESS;
}
vec3 divineAccent(int style) {
    if (style == S_DIAMOND) return vec3(0.54, 0.82, 1.0);
    if (style == S_SILVER) return vec3(0.83, 0.86, 1.0);
    if (style == S_BLOODMOON) return vec3(1.0, 0.035, 0.07);
    if (style == S_DARKNESS) return vec3(0.72, 0.76, 0.84);
    return vec3(1.0, 0.77, 0.3);
}

// The selected reference sets keep the classic bat mesh. Only their materials and fine, attached light change.
vec3 capeArtwork(int style, vec2 uv) {
    int index = style - S_ROSE_QUARTZ;
    vec2 cell = vec2(float(index % 4), float(index / 4));
    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
    vec2 lo = cell / vec2(4.0, 2.0) + texel;
    vec2 hi = (cell + 1.0) / vec2(4.0, 2.0) - texel;
    return texture(Sampler0, mix(lo, hi, clamp(uv, vec2(0.0), vec2(1.0)))).rgb;
}

bool selectedSet(int style) { return style >= S_ROSE_QUARTZ && style <= S_NIGHTSHADE; }
vec3 selectedAccent(int style) {
    if (style == S_ROSE_QUARTZ) return vec3(0.95, 0.65, 0.74);
    if (style == S_TIDEPOOL) return vec3(0.30, 0.95, 0.83);
    if (style == S_THE_ABYSS) return vec3(0.06, 0.72, 0.89);
    if (style == S_THORNROSE) return vec3(0.95, 0.03, 0.075);
    if (style == S_BLEEDING_HEART) return vec3(0.92, 0.018, 0.045);
    if (style == S_GHOST_ORCHID) return vec3(0.84, 0.85, 0.79);
    if (style == S_EMBER_PETAL) return vec3(1.0, 0.30, 0.035);
    return vec3(0.53, 0.06, 0.83);
}
vec3 selectedBase(int style) {
    if (style == S_ROSE_QUARTZ) return vec3(0.50, 0.30, 0.36);
    if (style == S_TIDEPOOL) return vec3(0.012, 0.12, 0.14);
    if (style == S_THE_ABYSS) return vec3(0.004, 0.012, 0.023);
    if (style == S_THORNROSE) return vec3(0.16, 0.006, 0.024);
    if (style == S_BLEEDING_HEART) return vec3(0.025, 0.001, 0.004);
    if (style == S_GHOST_ORCHID) return vec3(0.17, 0.18, 0.19);
    if (style == S_EMBER_PETAL) return vec3(0.17, 0.018, 0.008);
    return vec3(0.025, 0.002, 0.045);
}
float selectedDots(vec2 p, float density, float t) {
    vec2 q = p * vec2(16.0, 12.0), cell = floor(q);
    vec2 f = fract(q) - (0.2 + 0.6 * hash22(cell + 8.0));
    float width = max(0.055, length(fwidth(q)) * 0.6);
    float dot_ = 1.0 - smoothstep(width * 0.35, width, length(f));
    float pulse = 0.62 + 0.38 * sin(t * 0.7 + hash12(cell) * TAU);
    return dot_ * step(1.0 - density, hash12(cell + 17.0)) * pulse;
}
// v in the frame whose +x points along angle a.
vec2 turned(vec2 v, float a) {
    float c = cos(a), s = sin(a);
    return vec2(c * v.x + s * v.y, c * v.y - s * v.x);
}
// A rose seen from above (q in rose radii): rings of overlapping petals closing round a heart.
// x = coverage, y = light on the petal: dark in the fold under the next ring, bright along its lip.
vec2 rose(vec2 q) {
    float r = length(q), a = atan(q.y, q.x);
    float aa = fwidth(r) * 1.2 + 1e-4;
    float cover = 0.0, light = 0.0;
    for (int ring = 0; ring < 5; ring++) {
        float k = float(ring);
        float size = 1.0 - k * 0.19;
        float petals = ring < 2 ? 5.0 : 3.0;
        // Each ring is turned against the last and wound a little tighter, so the petals spiral into the heart.
        float lobe = abs(cos((a + k * 2.4 + r * (1.2 + k * 0.5)) * petals * 0.5));
        float edge = size * (0.74 + 0.26 * pow(lobe, 0.6));
        float inside = 1.0 - smoothstep(edge - aa, edge + aa, r);
        float shade = smoothstep(0.62, 0.98, r / max(edge, 1e-3)) * (0.35 + 0.65 * lobe);
        cover = max(cover, inside);
        light = mix(light, shade, inside);
    }
    return vec2(cover, light);
}
// A pointed leaf from its stem end along +x (q in leaf lengths): x = coverage, y = midrib and side veins.
vec2 leaf(vec2 q, float width) {
    float x = clamp(q.x, 0.0, 1.0);
    float half_ = width * sin(pow(x, 0.75) * 3.14159);
    float aa = fwidth(q.y) * 1.2 + 1e-4;
    float inside = (1.0 - smoothstep(half_ - aa, half_ + aa, abs(q.y))) * step(0.0, q.x) * step(q.x, 1.0);
    float veins = max(stroke(q.y, 0.035), 0.6 * stroke(fract(q.x * 6.0 - abs(q.y) * 5.0) - 0.5, 0.08));
    return vec2(inside, veins * inside);
}
// A thorned stem from a to b: x = stem, y = thorns. It wavers between its ends and tapers toward b; the thorns
// stand on alternate sides and lean toward the tip.
vec2 thornVine(vec2 p, vec2 a, vec2 b, float width, float waves) {
    vec2 ab = b - a;
    float len = length(ab);
    vec2 dir = ab / len;
    float s = dot(p - a, dir) / len;
    if (s < -0.02 || s > 1.02) return vec2(0.0);
    float off = dot(p - a, vec2(-dir.y, dir.x)) - sin(s * waves) * 0.022 * sin(clamp(s, 0.0, 1.0) * 3.14159);
    float body = width * (1.0 - 0.55 * s);
    float ends = step(0.0, s) * step(s, 1.0);
    float count = max(2.0, floor(len / 0.06));
    float side = mod(floor(s * count), 2.0) < 1.0 ? 1.0 : -1.0;
    float local = (fract(s * count) - 0.4) * len / count;
    float h = off * side - body * 0.5;
    float reach = 0.024 * (1.0 - 0.4 * s);
    float thorn = step(0.0, h) * step(h, reach) * (1.0 - smoothstep(0.0, 0.003, abs(local - h * 0.5) - 0.009 * (1.0 - h / reach)));
    return vec2(stroke(off, body), thorn) * ends;
}
// Light through moving water: the distance to the nearest line of a drifting caustic net (x) and of a finer one
// beneath it (y).
vec2 tidepoolNet(vec2 p, float t) {
    vec2 water = p * 5.2 + vec2(t * 0.035, -t * 0.025);
    water += (vec2(fbm(p * 3.0 + t * 0.02), fbm(p * 3.0 + vec2(5.0, -t * 0.02))) - 0.5) * 0.65;
    return vec2(voronoi(water).x, voronoi(water * 1.45 + 4.0).x);
}
// Crop the Ember Petal cape's diagonal spray into the garment, excluding the rectangular picture frame.
Mat emberPetalFabric(vec2 uv) {
    vec3 dye = capeArtwork(S_EMBER_PETAL, clamp(uv, vec2(0.036), vec2(0.964)));
    Mat m = mat(dye * 0.62);
    m.glow = dye * 0.35;
    m.spec = vec3(0.012);
    return m;
}

Mat selectedMembrane(int style, vec2 p, float interior, float t, float ndv) {
    if (style == S_EMBER_PETAL) {
        float along = clamp((p.x - 0.11) / 0.94, 0.0, 1.0);
        return emberPetalFabric(vec2(0.10 + 0.80 * along, 0.86 - 0.73 * along + (p.y - 0.17) * 1.7));
    }
    vec3 base = selectedBase(style), accent = selectedAccent(style);
    vec2 q = p - vec2(0.12, 0.015);
    float out_ = length(q);
    float broad = fbm(p * 3.4 + 1.7);
    float fan = atan(q.y, max(q.x, 0.001)) * 12.0 + (fbm(p * 3.0 + 4.0) - 0.5) * 1.4;
    float fold = stroke(sin(fan), 0.12) * smoothstep(0.05, 0.25, out_);
    float fine = 0.0;
    if (style == S_ROSE_QUARTZ || style == S_THORNROSE || style == S_BLEEDING_HEART || style == S_GHOST_ORCHID)
        fine = stroke(crackDistance(p * 3.6 + 7.3, 0.0), 0.0045);
    float rim = 1.0 - smoothstep(0.0, 0.18, interior);
    Mat m = mat(base * (0.67 + broad * 0.55) * (1.0 - fold * 0.26));
    m.env = base * 0.06;
    m.spec = vec3(0.10);
    m.gloss = 36.0;
    m.glow = base * 0.12 + accent * rim * 0.10;
    if (style == S_ROSE_QUARTZ) {
        vec3 rose = mix(base * 0.67, vec3(0.70, 0.46, 0.52), broad);
        m.albedo = rose * (1.0 - fold * 0.18);
        m.env = rose * 0.10;
        m.spec = vec3(0.19, 0.16, 0.17); m.gloss = 48.0;
        m.glow = rose * 0.13 + vec3(0.95, 0.73, 0.78) * fine * 0.22 + accent * rim * 0.08;
    } else if (style == S_TIDEPOOL) {
        vec2 net = tidepoolNet(p, t);
        float caustic = stroke(net.x, 0.024), secondary = stroke(net.y, 0.016) * 0.26;
        m.albedo = base * (0.7 + broad * 0.6);
        m.spec = vec3(0.16, 0.23, 0.23); m.gloss = 60.0;
        m.glow = base * 0.25 + accent * (caustic + secondary) * 0.66 + vec3(0.57, 1.0, 0.92) * caustic * caustic * 0.15 + accent * rim * 0.14;
    } else if (style == S_THE_ABYSS) {
        // Deep pelagic trench membrane: near-black near the shoulder, lighting softly along the scalloped hem
        // like the jellyfish cape, crossed by undulating translucent comb-jelly filaments and drifting plankton.
        float hem = smoothstep(0.14, 0.42, p.y) * 0.55 + rim * 0.85;
        float drift = sin(out_ * 9.0 - t * 1.15) * 0.35;
        float filAngle = atan(q.y, max(q.x, 0.001)) * 18.0 + drift + (fbm(p * 3.8 + vec2(0.0, t * 0.02)) - 0.5) * 2.2;
        float filaments = stroke(sin(filAngle), 0.075) * smoothstep(0.07, 0.28, out_) * (1.0 - smoothstep(0.82, 1.05, out_) * 0.4);
        float ripple = 0.35 + 0.65 * pow(0.5 + 0.5 * cos(out_ * 7.5 - t * 1.55), 3.0);
        float fineDots = selectedDots(p * 1.35 + vec2(0.0, -t * 0.006), 0.26, t);
        float brightDots = selectedDots(p * 0.80 + vec2(3.1, -t * 0.009), 0.20, t) * (0.35 + 0.65 * hem);
        vec3 trench = mix(vec3(0.002, 0.007, 0.016), vec3(0.008, 0.036, 0.056), clamp(broad * 0.6 + hem * 0.5, 0.0, 1.0));
        vec3 aqua = vec3(0.32, 0.94, 0.98);
        m.albedo = trench;
        m.env = vec3(0.008, 0.035, 0.048);
        m.spec = vec3(0.04, 0.14, 0.18);
        m.gloss = 52.0;
        m.glow = vec3(0.006, 0.048, 0.075) * (broad * 0.55 + hem * 0.9)
               + accent * (hem * 0.36 + filaments * 0.42 * ripple + fineDots * 0.55)
               + aqua * (brightDots * 1.25 + filaments * ripple * hem * 0.30 + pow(1.0 - ndv, 2.8) * 0.18);
    } else if (style == S_THORNROSE) {
        // Crimson velvet. Gilded thorn stems cross the leaf, and two roses bloom on the outer panel among their leaves.
        vec3 gold = vec3(0.62, 0.46, 0.13), green = vec3(0.12, 0.30, 0.065);
        float velvet = fbm(p * 7.0 + 2.3);
        vec3 crimson = mix(vec3(0.20, 0.004, 0.018), vec3(0.50, 0.012, 0.045), clamp(broad * 0.8 + velvet * 0.3, 0.0, 1.0)) * (1.0 - fold * 0.30);
        m.albedo = crimson;
        m.glow = crimson * 0.22 + accent * (rim * 0.50 + fine * 0.10);
        vec2 vine = thornVine(p, vec2(0.17, 0.05), vec2(0.97, 0.21), 0.0065, 9.0);
        vine = max(vine, thornVine(p, vec2(0.50, 0.15), vec2(0.60, 0.37), 0.0050, 6.0));
        vine = max(vine, thornVine(p, vec2(0.27, 0.10), vec2(0.40, 0.36), 0.0050, 7.0));
        vine = max(vine, thornVine(p, vec2(0.16, 0.09), vec2(0.20, 0.34), 0.0045, 6.0));
        float stem = max(vine.x, vine.y);
        vec3 gilt = gold * (0.75 + 0.5 * velvet);
        m.albedo = mix(m.albedo, gilt, stem);
        m.glow = mix(m.glow, gilt * 0.42, stem);
        vec2 foliage = leaf(turned(p - vec2(0.45, 0.20), 2.25) / 0.11, 0.27);
        foliage = max(foliage, leaf(turned(p - vec2(0.60, 0.22), 1.35) / 0.12, 0.26));
        foliage = max(foliage, leaf(turned(p - vec2(0.78, 0.25), 0.75) / 0.10, 0.27));
        foliage = max(foliage, leaf(turned(p - vec2(0.42, 0.10), 3.45) / 0.09, 0.28));
        vec3 leafColour = green * (0.75 + 0.5 * velvet) + vec3(0.10, 0.16, 0.03) * foliage.y;
        m.albedo = mix(m.albedo, leafColour, foliage.x);
        m.glow = mix(m.glow, leafColour * 0.30, foliage.x);
        vec2 bloom = rose((p - vec2(0.52, 0.14)) / 0.10);
        vec2 bud = rose(turned(p - vec2(0.72, 0.20), 0.8) / 0.075);
        bloom = bud.x > bloom.x ? bud : bloom;
        vec3 petal = mix(vec3(0.085, 0.0, 0.006), vec3(0.88, 0.035, 0.065), bloom.y) + vec3(0.9, 0.35, 0.30) * smoothstep(0.88, 1.0, bloom.y) * 0.18;
        m.albedo = mix(m.albedo, petal * 0.8, bloom.x);
        m.glow = mix(m.glow, petal * 0.55, bloom.x);
    } else if (style == S_BLEEDING_HEART) {
        float veins = clamp(fine * 0.65 + stroke(sin(fan + out_ * 3.0), 0.035) * smoothstep(0.08, 0.3, out_), 0.0, 1.0);
        float beat = 0.72 + 0.28 * heartbeat(t * 0.65, out_ * 0.7);
        m.albedo = base * (0.6 + broad * 0.5);
        m.spec = vec3(0.11, 0.05, 0.05);
        m.glow = accent * (veins * 0.38 * beat + rim * 0.18);
        if (material.y == P_MEMBRANE) m.glow = m.glow * 1.13 + accent * 0.032;
    } else if (style == S_GHOST_ORCHID) {
        float veins = max(fine * 0.75, stroke(sin(fan * 0.70 + out_ * 1.5), 0.055) * smoothstep(0.12, 0.45, out_));
        m.albedo = base * (0.6 + broad * 0.75);
        m.env = vec3(0.035); m.spec = vec3(0.12);
        m.glow = accent * (veins * 0.32 + rim * 0.24) + base * 0.12;
    } else {
        float pollen = selectedDots(p, 0.23, t);
        m.albedo = base * (0.6 + broad * 0.65);
        m.spec = vec3(0.05, 0.02, 0.08);
        m.glow = accent * (pollen * 0.45 + rim * 0.28) + base * 0.12;
    }
    return m;
}
// ------------------------------------------------------------------ Black Velvet
// Near-black velvet with the cape's faint pinstripe weave, embroidered in matte antique-gold thread.
const vec3 VELVET_GOLD = vec3(0.74, 0.57, 0.20);
vec3 velvetPile(vec2 p, float stripes) {
    float pile = fbm(p * 11.0 + 3.1);
    // Stripes finer than a pixel melt into the cloth instead of shimmering.
    float pin = smoothstep(0.55, 1.0, sin(p.x * stripes)) * (1.0 - smoothstep(0.25, 0.8, fwidth(p.x * stripes)));
    return vec3(0.022, 0.021, 0.027) * (0.65 + 0.6 * pile) + vec3(0.040, 0.038, 0.050) * pin;
}
// Satin stitches laid slantwise, so the gold reads as thread rather than as paint.
vec3 goldThread(vec2 p, float light) {
    float stitch = 0.5 + 0.5 * sin((p.x * 0.6 - p.y) * 520.0);
    stitch = mix(0.5, stitch, 1.0 - smoothstep(0.2, 0.8, fwidth((p.x * 0.6 - p.y) * 520.0)));
    return VELVET_GOLD * (0.42 + 0.68 * light) * (0.82 + 0.30 * stitch);
}
float fourPointStar(vec2 q) {
    float r = sqrt(abs(q.x)) + sqrt(abs(q.y));
    return 1.0 - smoothstep(0.86, 1.0, r);
}
Mat blackVelvetMembrane() {
    return mat(vec3(0.006, 0.005, 0.008));
}
Mat blackVelvetBone(vec2 uv) {
    vec3 gold = goldThread(uv, 0.58);
    Mat m = mat(gold * 0.76);
    m.glow = gold * 0.19;
    m.spec = vec3(0.08, 0.06, 0.025);
    return m;
}
Mat blackVelvetCloth(float s, float c, bool tail) {
    Mat m = mat(velvetPile(vec2(s, c * 0.04), tail ? 900.0 : 700.0));
    float gilt = stroke(c - 0.09, 0.045) + stroke(c - 0.91, 0.045);
    if (tail) gilt = max(gilt * 0.6, fourPointStar(vec2((c - 0.5) * 0.05, abs(s) - 0.185) / 0.021));
    vec3 gold = goldThread(vec2(s, c * 0.05), 0.7);
    m.albedo = mix(m.albedo, gold, gilt);
    m.spec = mix(vec3(0.07, 0.07, 0.09), vec3(0.30, 0.24, 0.10), gilt); m.gloss = mix(10.0, 26.0, gilt);
    m.glow = m.albedo * 0.25;
    return m;
}

// ------------------------------------------------------------------ wing membranes (wing-space X out, Y down)
Mat membrane(int style, vec2 p, float interior, vec3 tint, float t, float ndv) {
    if (style == S_BLACK_VELVET) return blackVelvetMembrane();
    if (selectedSet(style)) return selectedMembrane(style, p, interior, t, ndv);
    vec3 hue = emissiveTint(tint);
    if (divineFamily(style)) {
        // Molten gold leaf lit from within: a hot core fading to amber at the bones, one broad soft sheen (no fine
        // stripes, which shimmer into scanlines at a distance) and a web of glowing veins with soft halos. Detail
        // smaller than a pixel melts into the glow instead of breaking up into jagged noise.
        float broad = fbm(p * 1.6 + 1.7);
        float lit = clamp(0.62 - p.y * 0.8 + (broad - 0.5) * 0.6, 0.0, 1.0);
        float core = smoothstep(0.0, 0.9, interior * 0.6 + lit * 0.55);
        vec3 gold = mix(vec3(0.46, 0.22, 0.03), vec3(1.0, 0.68, 0.18), core);
        float sheen = smoothstep(0.35, 0.95, broad + 0.25 * sin((p.x - p.y) * 3.0 + ndv * 2.0 + t * 0.12)) * core;
        gold = mix(gold, vec3(1.0, 0.9, 0.6), sheen * 0.5);
        vec2 q = p * 8.0 + (vec2(fbm(p * 3.0 + 2.0), fbm(p * 3.0 - 4.0)) - 0.5) * 2.0;
        float resolvable = 1.0 - smoothstep(0.12, 0.35, length(fwidth(q)));
        float border = voronoi(q).x;
        float web = (stroke(border, 0.03) + exp(-border * 22.0) * 0.45) * (0.55 + 0.45 * smoothstep(0.3, 0.7, fbm(p * 4.0)));
        float d = crackDistance(p * 2.4 + 3.0, 0.0);
        float vein = clamp(web + stroke(d, 0.007) + exp(-d * 90.0) * 0.3, 0.0, 1.4) * resolvable;
        float shimmer = 0.85 + 0.15 * sin(t * 1.7 + p.x * 9.0);
        Mat m = mat(gold * 0.4);
        m.env = gold * 0.45;
        m.spec = vec3(1.0, 0.92, 0.72) * 0.6;
        m.gloss = 24.0;
        m.glow = gold * (0.42 + 0.25 * interior) * (1.0 - 0.25 * (1.0 - resolvable))
               + vec3(1.0, 0.82, 0.42) * vein * 1.05 * shimmer + vec3(1.0, 0.93, 0.7) * sheen * 0.35;
        if (style == S_DIAMOND) {
            // A blue-white fractured crystal with independently shimmering facets.
            vec3 crystal = voronoi(p * 6.0 + 8.0);
            float facets = 0.38 + 0.62 * crystal.y;
            vec3 ice = mix(vec3(0.13, 0.40, 0.78), vec3(0.64, 0.87, 1.0), facets);
            float fissures = stroke(crystal.x, 0.024) * resolvable;
            m.albedo = ice * 0.40; m.env = ice * 0.55;
            m.spec = vec3(0.83, 0.94, 1.0); m.gloss = 70.0;
            m.glow = ice * (0.55 + 0.20 * interior) + vec3(0.75, 0.92, 1.0) * (vein * 0.65 + fissures * 0.62) * shimmer;
        } else if (style == S_SILVER) {
            vec3 silver = mix(vec3(0.34, 0.35, 0.46), vec3(0.82, 0.84, 0.98), core);
            m.albedo = silver * 0.38; m.env = silver * 0.55;
            m.spec = vec3(1.0); m.gloss = 60.0;
            m.glow = silver * (0.39 + 0.22 * interior) + vec3(0.95, 0.95, 1.0) * vein * 0.95 * shimmer + silver * sheen * 0.24;
        } else if (style == S_BLOODMOON) {
            // Velvety dark-gothic hide: deep obsidian-oxblood at the margins, rich arterial garnet at the heart,
            // with crisp organic branching vessels pulsing on a slow, regal heartbeat.
            vec2 hub = p - vec2(0.12, 0.0);
            float away = length(hub);
            vec2 flow = vec2(t * 0.009, -t * 0.006);
            float mottled = fbm(p * 3.4 + flow);
            float clot = smoothstep(0.56, 1.15, away + (fbm(p * 2.5 + 4.0) - 0.5) * 0.65);
            float rays = sin(atan(hub.y, hub.x) * 8.0 + (fbm(p * 2.5 + 8.0) - 0.5) * 6.5);
            float trunks = stroke(rays, mix(0.085, 0.020, smoothstep(0.1, 1.1, away))) * smoothstep(0.04, 0.16, away);
            float branches = stroke(crackDistance(p * 4.6 + vec2(1.4, 5.0), 0.0), 0.0055) * smoothstep(0.1, 0.42, away);
            float capillaries = stroke(voronoi(p * 11.5 + (vec2(fbm(p * 4.0), fbm(p * 4.0 + 6.0)) - 0.5) * 2.0).x, 0.026) * 0.24;
            float arteries = clamp(trunks + branches * 0.75 + capillaries, 0.0, 1.0) * resolvable;
            float beat = heartbeat(t * 0.78, away * 0.68);
            vec3 flesh = mix(vec3(0.042, 0.002, 0.006), vec3(0.28, 0.007, 0.018), smoothstep(0.26, 0.82, mottled));
            flesh = mix(flesh, vec3(0.010, 0.001, 0.003), clot);
            m.albedo = flesh * 0.75;
            m.env = vec3(0.055, 0.006, 0.010) * (1.0 - clot * 0.5);
            m.spec = vec3(0.68, 0.20, 0.18) * 0.42;
            m.gloss = 50.0;
            m.height = arteries * 0.65 + mottled * 0.25;
            m.bumpAmount = 0.005;
            m.glow = flesh * (0.28 + 0.24 * beat) + vec3(0.84, 0.016, 0.032) * arteries * (0.30 + 1.35 * beat) * (1.0 - clot * 0.55)
                   + vec3(1.0, 0.28, 0.16) * arteries * arteries * beat * 0.42 + vec3(0.45, 0.006, 0.016) * pow(1.0 - ndv, 2.6) * 0.34;
        } else if (style == S_DARKNESS) {
            // Not a colour but an absence: light goes in and nothing comes back. Faint stars spiral slowly
            // toward the shoulder and go out, and at grazing angles the void has the thinnest cold edge.
            vec2 hub = p - vec2(0.12, 0.0);
            float away = length(hub) + 1e-3;
            vec2 spiral = vec2(log(away) * 7.0 + t * 0.20, atan(hub.y, hub.x) * 5.0 + log(away) * 2.2);
            float falling = starField(spiral, 0.34, t) * smoothstep(0.05, 0.3, away) * (1.0 - smoothstep(0.95, 1.3, away));
            float drift = fbm(p * 3.0 + vec2(t * 0.016, -t * 0.012));
            m.albedo = vec3(0.0004); m.env = vec3(0.0); m.spec = vec3(0.0);
            m.glow = vec3(0.72, 0.78, 1.0) * falling * 0.85 + vec3(0.018, 0.019, 0.03) * smoothstep(0.45, 0.8, drift)
                   + vec3(0.42, 0.46, 0.62) * pow(1.0 - ndv, 6.0) * 0.5;
        }
        return m;
    }
    if (style == S_AURORA) {
        // A pane of arctic night: curtains of northern lights wander across it over faint stars, and hairline
        // fissures in the dark glass catch their glow. All of the colour is light; the pane itself is near black.
        vec3 lights = auroraLight(vec2(p.x * 2.4, (0.5 - p.y) / 0.95), t);
        vec3 night = mix(vec3(0.006, 0.016, 0.03), vec3(0.016, 0.045, 0.06), interior);
        float stars = starField(p * 26.0, 0.12, t) + starField(p * 12.0 + 4.0, 0.06, t) * 1.3;
        float horizon = exp(-abs(p.y - 0.47 - 0.08 * sin(p.x * 6.0)) * 14.0);
        Mat m = mat(night);
        m.env = vec3(0.04, 0.08, 0.09);
        m.spec = vec3(0.12, 0.18, 0.22);
        m.gloss = 40.0;
        m.glow = night * 0.6 + lights * 1.2 + vec3(0.85, 0.95, 1.0) * stars * (1.0 - clamp(dot(lights, vec3(0.6)), 0.0, 1.0))
               + vec3(0.14, 0.12, 0.35) * horizon * 0.23;
        return m;
    }
    if (style == S_SAKURA) {
        // One great petal: a luminous white heart deepening to rose at the margin, fine veins fanning out from
        // the shoulder, and whole blossoms scattered over it, each with a deeper heart.
        vec2 fromHub = p - vec2(0.12, 0.02);
        float reach = length(fromHub), fan = atan(fromHub.y, fromHub.x) * 26.0 + fbm(p * 5.0) * 2.5;
        float depth = smoothstep(0.1, 1.05, reach + (fbm(p * 2.0) - 0.5) * 0.3);
        vec3 col = mix(vec3(1.0, 0.9, 0.93), vec3(1.0, 0.5, 0.72), depth);
        col = mix(col, vec3(0.86, 0.2, 0.5), smoothstep(0.7, 1.25, reach) * 0.75);
        float veins = stroke(sin(fan), 0.1) * smoothstep(0.1, 0.5, reach) * (1.0 - smoothstep(0.15, 0.5, fwidth(fan)));
        col = mix(col, vec3(0.9, 0.3, 0.56), veins * 0.45);
        // Silk catches the light in slow diagonal bands, and the ribs show through as paler lines.
        float sheen = pow(0.5 + 0.5 * sin((p.x + p.y) * 5.0 + fbm(p * 3.0) * 3.0 + ndv * 3.0 - t * 0.15), 3.0);
        col = mix(col, vec3(1.0, 0.95, 0.97), sheen * 0.2 + (1.0 - smoothstep(0.0, 0.5, interior)) * 0.18);
        vec2 g = p * 5.2 + vec2(0.3, 0.1);
        vec2 cell = floor(g), f = fract(g) - 0.5;
        float h = hash12(cell), flowers = 0.0, heart = 0.0;
        if (h < 0.62) {
            vec2 b = blossom((f - (hash22(cell + 2.0) - 0.5) * 0.28) / (0.2 + 0.13 * fract(h * 9.0)), h * 20.0 + sin(t * 0.3 + h * 30.0) * 0.15);
            flowers = b.x;
            heart = b.x * (1.0 - smoothstep(0.05, 0.45, b.y));
        }
        col = mix(col, vec3(1.0, 0.975, 0.985), flowers * 0.9);
        col = mix(col, vec3(0.97, 0.4, 0.62), heart * 0.85);
        Mat m = mat(col * 0.5);
        m.env = col * 0.12;
        m.spec = vec3(1.0, 0.9, 0.95) * 0.4;
        m.gloss = 30.0;
        m.glow = col * (0.25 + 0.08 * interior) + vec3(1.0, 0.82, 0.9) * exp(-reach * 3.2) * 0.1
               + vec3(1.0, 0.9, 0.95) * starField(p * 24.0, 0.07, t) * 0.5;
        return m;
    }
    if (style == S_NEON) {
        // Black hex glass. A scan wave sweeps out along the blade lighting the lattice as it passes, single cells
        // blink on and off, and data pulses race down circuit traces. Two neon colours grade from root to tip.
        vec3 hue2 = neonSecond(hue);
        float along = (p.x + (0.4 - p.y) * 0.35) / 1.5;
        vec3 grad = mix(hue, hue2, smoothstep(0.1, 1.0, along + (fbm(p * 2.0) - 0.5) * 0.2));
        vec2 hx = hexGrid(p * 13.0);
        float resolvable = 1.0 - smoothstep(0.15, 0.45, length(fwidth(p * 13.0)));
        float wire = stroke(hx.x, 0.035) * resolvable;
        float sweep = fract(t * 0.2);
        float wave = exp(-pow((along - sweep * 1.3 + 0.15) * 6.0, 2.0));
        float blink = step(0.74, fract(hx.y * 7.3 + floor(t * 1.5 + hx.y * 5.0) * 0.37)) * smoothstep(0.03, 0.1, hx.x) * resolvable;
        float row = floor(p.y * 9.0), rowSeed = hash12(vec2(row, 7.0));
        float trace = gridLine(p.y * 9.0 - 0.5, 0.05) * step(0.5, rowSeed);
        float head = pow(1.0 - fract(p.x * 0.8 - t * (0.25 + 0.4 * rowSeed) + rowSeed), 14.0);
        float rim = 1.0 - smoothstep(0.0, 0.3, interior);
        Mat m = mat(vec3(0.012, 0.014, 0.03));
        m.env = mix(vec3(0.1), grad * 0.25, 0.5);
        m.spec = vec3(1.0) * 1.2;
        m.gloss = 90.0;
        m.glow = grad * (wire * (0.2 + 1.2 * wave) + blink * (0.3 + 0.5 * wave) + rim * 0.45 + 0.03 + 0.1 * wave)
               + mix(grad, vec3(1.0), 0.6) * trace * (0.1 + 1.4 * head);
        return m;
    }
    if (style == S_ECLIPSE) {
        // A night sky held in the leaf: slate-blue storm clouds drifting over deep navy, faint stars, and a large
        // glowing crescent moon with a soft halo. It carries a little light of its own so it reads at night.
        vec2 drift = vec2(t * 0.012, 0.0);
        float cloud = fbm(p * 2.6 + drift);
        float wisp = fbm(p * 5.5 + vec2(cloud * 1.5, -t * 0.008));
        float clouds = smoothstep(0.42, 0.85, cloud * 0.7 + wisp * 0.5);
        vec3 night = mix(vec3(0.025, 0.03, 0.05), vec3(0.09, 0.1, 0.14), interior * 0.5 + smoothstep(0.1, 0.45, p.y) * 0.3);
        vec3 sky = mix(night, vec3(0.2, 0.22, 0.28), clouds * 0.7);
        float vein = stroke(crackDistance(p * 3.2 + 1.0, 0.0), 0.004) * 0.35;
        Mat m = mat(sky * 0.45);
        m.env = vec3(0.06, 0.07, 0.1);
        m.spec = vec3(0.85, 0.88, 1.0) * 0.5;
        m.gloss = 30.0;
        // The crescent opens toward the body; mirrored geometry mirrors it for the other wing.
        vec2 c = p - vec2(0.56, 0.14);
        float r = 0.092;
        float outer = length(c), inner = length(c + vec2(0.04, 0.014));
        float moon = clamp(stroke(max(outer - r, 0.0), 0.0006) - stroke(max(inner - r * 0.86, 0.0), 0.0006), 0.0, 1.0);
        float crescentDistance = max(max(outer - r, r * 0.86 - inner), 0.0);
        vec3 moonLight = vec3(1.0, 0.96, 0.86);
        // The fog carries its own soft light, so the clouds read in a dark world, not only in daylight.
        m.glow = sky * 0.2 + vec3(0.42, 0.45, 0.52) * clouds * 0.28 + vec3(0.7, 0.74, 0.85) * vein
               + moonLight * moon * 1.6 + moonLight * exp(-crescentDistance * 35.0) * 0.3 * (1.0 - moon)
               + vec3(0.92, 0.94, 1.0) * (starField(p * 22.0, 0.1, t) * 1.2 + starField(p * 11.0 + 3.0, 0.05, t) * 1.4);
        return m;
    }
    if (style == S_PRISMATIC) {
        // A crystal full of nebula: magenta and violet clouds flowing into electric blue, cyan-white light bursting
        // from within, thin lightning, and a pink glow gathering toward the rims. Almost all of it is emitted light.
        vec2 flow = vec2(fbm(p * 1.5 + vec2(t * 0.03, 0.0)), fbm(p * 1.5 + vec2(4.1, -t * 0.025)));
        float cloud = fbm(p * 2.4 + flow * 1.6);
        float mist = fbm(p * 5.0 + flow * 2.5 + 7.0);
        vec3 magenta = vec3(0.95, 0.22, 0.85), violet = vec3(0.45, 0.2, 1.0), blue = vec3(0.15, 0.5, 1.0);
        vec3 col = mix(mix(magenta, violet, smoothstep(0.3, 0.55, cloud)), blue, smoothstep(0.5, 0.78, cloud + mist * 0.2));
        float burst = smoothstep(0.6, 0.9, fbm(p * 3.0 + flow * 2.0 + 13.0) * 0.7 + interior * 0.35);
        float bolt = stroke(crackDistance(p * 3.0 + 2.0, t * 0.5), 0.0045);
        float edgeGlow = 1.0 - smoothstep(0.0, 0.8, interior);
        float facet = stroke(voronoi(p * 4.0 + flow).x, 0.006);
        Mat m = mat(col * 0.12);
        m.env = col * 0.12;
        m.spec = vec3(1.0);
        m.gloss = 60.0;
        float light = smoothstep(0.3, 0.85, mist * 0.55 + burst * 0.6 + cloud * 0.25);
        m.glow = col * (0.18 + 0.7 * light) + vec3(0.45, 0.8, 1.0) * burst * 0.5 + vec3(1.0, 0.7, 1.0) * bolt * 1.3
               + vec3(1.0, 0.25, 0.8) * edgeGlow * 0.55 + vec3(facet * 0.12);
        return m;
    }
    if (style == S_FIRE) {
        vec2 flow = p * vec2(3.9,2.4) + vec2(0.0,t*0.22);
        float broad = fbm(flow);
        float seam = noise(flow*2.4 + vec2(2.1*broad,1.5*broad)) - 0.49;
        float aa = max(fwidth(seam),0.006);
        float joint = 1.0-smoothstep(0.009,0.027+aa,abs(seam));
        float under = exp(-11.0*abs(seam)) * smoothstep(0.27,0.65,broad);
        float rim = 1.0-smoothstep(0.015,0.17,interior);
        vec3 coal = mix(vec3(0.030,0.023,0.029), hue*0.18+0.018, broad);
        Mat m = mat(coal * (0.7+0.3*broad));
        m.env = vec3(0.035); m.spec = vec3(0.32); m.gloss = 44.0;
        m.glow = hue*(0.48*under + 0.30*rim) + sqrt(hue)*joint*(0.30+0.62*broad);
        m.height = broad*0.36 - under*0.18;
        m.bumpAmount = 0.003;
        return m;
    }
    if (style == S_GALAXY) {
        // Luminous cosmic nebula held in gossamer wing panels: a vivid spiral vortex, dark space pockets,
        // translucent orchid-lavender edge glow along the scallops and crisp pinpoint stars without plastic glare.
        vec3 space = galaxySpace(p, vec2(0.70, 0.15), 0.38, hue, t);
        float cf = colourfulness(hue);
        vec3 magenta = mix(hue, emissiveTint(clamp(hueShift(hue, 0.12), 0.0, 1.0)), 0.75 * cf);
        vec3 edgeVeil = mix(hue, vec3(0.95, 0.78, 1.0), 0.42);
        float rim = 1.0 - smoothstep(0.0, 0.28, interior);
        float outerMist = smoothstep(0.32, 0.85, fbm(p * 3.8 + vec2(t * 0.012, 0.0))) * (0.35 + 0.65 * rim);
        Mat m = mat(space * 0.14);
        m.env = mix(vec3(0.015), hue * 0.04, cf);
        m.spec = mix(hue, vec3(1.0), 0.45) * 0.12;
        m.gloss = 42.0;
        m.glow = space * 0.94 + magenta * outerMist * 0.20 + edgeVeil * rim * (0.30 + 0.22 * (1.0 - ndv))
               + vec3(0.98, 0.95, 1.0) * (starField(p * 19.0, 0.20, t) * 1.45 + starField(p * 9.5 + 5.0, 0.10, t) * 1.65);
        return m;
    }
    if (style == S_STORM) {
        // Storm-dark membrane with crisp electric veins; they pulse smoothly rather than flicker in blocks.
        // Billowing storm clouds lit from inside by the lightning running through them.
        float cloud = fbm(p * 3.0 + vec2(t * 0.05, -t * 0.03));
        float billow = smoothstep(0.35, 0.8, fbm(p * 6.0 + cloud * 2.0 + vec2(t * 0.03, 0.0)));
        float cf = colourfulness(hue);
        vec3 col = mix(mix(vec3(0.03), vec3(0.03, 0.03, 0.09), cf), mix(hue * 0.6, mix(vec3(0.5), vec3(0.45, 0.5, 0.75), cf), 0.35), billow * 0.85);
        float d = crackDistance(p * 3.0, t * 1.2);
        float d2 = crackDistance(p * 6.5 + 4.0, t * 1.8);
        float d3 = crackDistance(p * 4.4 + 9.0, t * 1.5);
        float pulse = 0.7 + 0.3 * sin(t * 6.0 + hash12(floor(p * 3.0)) * TAU);
        float bolt = stroke(d, 0.005) + stroke(d2, 0.0035) * 0.8 + stroke(d3, 0.004) * 0.7;
        float halo = exp(-d * 35.0) * 0.8 + exp(-d2 * 50.0) * 0.4 + exp(-d3 * 45.0) * 0.4;
        Mat m = mat(col);
        m.env = vec3(0.09, 0.08, 0.13);
        m.spec = vec3(0.8, 0.8, 1.0) * 0.8;
        m.gloss = 48.0;
        m.glow = (mix(hue, vec3(1.0), 0.7) * bolt * 1.6 + hue * halo * 1.1) * pulse
               + col * 1.1 + hue * billow * (0.12 + halo * 0.6);
        m.height = cloud * 0.4;
        m.bumpAmount = 0.004;
        return m;
    }
    // Solid: a leathery, lightly veined membrane in the chosen colour.
    // Solid: living leather in the chosen colour. It is thinner and paler between the bones, darker along them,
    // creased by long folds fanning from the shoulder and netted with fine veins, with a satin sheen. A trace
    // of its own colour at grazing angles keeps a dark wing's shape readable at night.
    float leather = fbm(p * 14.0);
    vec2 hub = p - vec2(0.12, 0.0);
    float rays = sin(atan(hub.y, hub.x) * 13.0 + fbm(p * 5.0) * 2.0);
    vec2 q = p * 7.5 + (vec2(fbm(p * 3.0 + 2.0), fbm(p * 3.0 - 4.0)) - 0.5) * 1.6;
    float veinlets = stroke(voronoi(q).x, 0.022) * (1.0 - smoothstep(0.12, 0.35, length(fwidth(q))));
    float body = mix(0.6, 1.05, smoothstep(0.0, 0.9, interior)) * (0.84 + 0.24 * leather);
    Mat m = mat(tint * body * (1.0 - stroke(rays, 0.05) * 0.2 - veinlets * 0.24));
    m.env = tint * 0.16 + vec3(0.025);
    m.spec = vec3(0.5);
    m.gloss = 28.0;
    m.glow = (tint + vec3(0.06)) * pow(1.0 - ndv, 2.5) * 0.12;
    m.height = leather * 0.5 - veinlets * 0.4 - stroke(rays, 0.05) * 0.3;
    m.bumpAmount = 0.005;
    return m;
}

// ------------------------------------------------------------------ wing bones (along 0..1, across -1..1)
Mat bone(int style, vec2 uv, vec3 tint, float t, float ndv) {
    if (style == S_BLACK_VELVET) return blackVelvetBone(uv);
    if (selectedSet(style)) {
        vec3 accent = selectedAccent(style), base = selectedBase(style);
        float edge = smoothstep(0.78, 1.0, abs(uv.y));
        float seam = 1.0 - smoothstep(0.05, 0.18, abs(uv.y));
        Mat m = mat(style == S_ROSE_QUARTZ ? base * 0.65 : base * 0.34);
        m.spec = vec3(style == S_ROSE_QUARTZ || style == S_TIDEPOOL ? 0.15 : 0.045);
        m.gloss = 45.0;
        float pins = style == S_THE_ABYSS ? pow(max(0.0, cos(uv.x * 26.0 - t * 2.1)), 18.0) * 1.45 : 0.0;
        float brightness = style == S_NIGHTSHADE ? 0.48 : style == S_THE_ABYSS ? 0.44 : style == S_GHOST_ORCHID ? 0.32 : 0.22;
        m.glow = accent * (edge * brightness + seam * 0.10 + seam * pins) + (style == S_THE_ABYSS ? vec3(0.35, 0.94, 0.98) * seam * pins * 0.35 : vec3(0.0));
        if (style == S_THORNROSE) {
            // A gilded stem winds around each crimson finger, with pale thorn nodes; the finger's edges burn red.
            float stem = stroke(uv.y - sin(uv.x * 17.0) * 0.40, 0.25);
            float node = pow(max(0.0, cos(uv.x * 31.0)), 18.0) * stem;
            vec3 gold = vec3(0.58, 0.44, 0.13);
            m.albedo = mix(gold * 0.30, gold, stem * 0.9);
            m.glow += accent * edge * 0.30 + gold * (0.05 + stem * 0.28 + node * 0.45);
        }
        if (style == S_EMBER_PETAL) {
            m.albedo = vec3(0.036, 0.004, 0.010);
            m.glow = vec3(0.22, 0.023, 0.009) * edge;
        }
        return m;
    }
    vec3 hue = emissiveTint(tint);
    float edge = abs(uv.y);
    float inlay = stroke(edge - 0.78, 0.07);
    float lip = smoothstep(0.86, 1.0, edge);
    // A seam down the ridge that faces the viewer: wide enough to read when the bone is only a few pixels across.
    float seam = 1.0 - smoothstep(0.08, 0.3, edge);
    Mat m;
    if (divineFamily(style)) {
        // Charcoal lacquer with a soft sheen on the bevel, edged in glowing gold, with gilded claw tips.
        float tipGilt = smoothstep(0.9, 0.97, uv.x);
        m = mat(vec3(0.055, 0.05, 0.048));
        m.env = vec3(0.2, 0.18, 0.16);
        m.spec = vec3(1.0, 0.9, 0.75) * 0.4;
        m.gloss = 30.0;
        m.glow = vec3(1.0, 0.76, 0.28) * (inlay * 0.75 + lip * 0.7 + tipGilt * 1.0);
        if (style != S_GOLD) {
            vec3 accent = divineAccent(style);
            m.albedo = style == S_DIAMOND || style == S_SILVER ? vec3(0.15, 0.16, 0.20) : vec3(0.012, 0.012, 0.016);
            m.env = accent * (style == S_DARKNESS ? 0.22 : 0.30);
            m.spec = mix(accent, vec3(1.0), 0.6) * (style == S_DARKNESS ? 0.65 : 0.85);
            m.gloss = 70.0;
            float edgeLight = style == S_DARKNESS ? 1.45 : (style == S_BLOODMOON ? 1.70 : 0.95);
            m.glow = accent * (inlay * 0.7 + lip * 0.7 + tipGilt * 0.8) * edgeLight;
            if (style == S_BLOODMOON) {
                // Forged blackened volcanic bone split by crisp smoldering crimson fissures and dark garnet tips.
                float charred = fbm(vec2(uv.x * 20.0, uv.y * 3.0));
                float cracks = stroke(crackDistance(vec2(uv.x * 14.0, uv.y * 1.4) + 2.0, 0.0), 0.017);
                float heat = 0.48 + 0.28 * sin(t * 1.6 + uv.x * 9.0);
                m = mat(mix(vec3(0.012, 0.007, 0.008), vec3(0.044, 0.018, 0.020), charred));
                m.env = vec3(0.04, 0.012, 0.014);
                m.spec = vec3(0.55, 0.28, 0.25) * 0.38;
                m.gloss = 34.0;
                m.glow = vec3(0.92, 0.035, 0.03) * (cracks * 1.45 * heat + lip * 0.28) + vec3(1.0, 0.24, 0.08) * cracks * cracks * 0.26
                       + vec3(0.74, 0.012, 0.025) * tipGilt * 0.95;
            } else if (style == S_DARKNESS) {
                // Bones of the same void, drawn only by a hairline of cold light down their edges.
                m = mat(vec3(0.0015));
                m.glow = vec3(0.70, 0.75, 0.96) * (lip * 0.78 + tipGilt * 0.5);
            }
        }
    } else if (style == S_ECLIPSE) {
        // Lacquered night sky: deep navy-black with its own faint stars, a hairline of silver inlay down each side
        // and a thin moonlit edge. Dark like the sky the moon hangs in, not a bright chrome frame.
        float stars = starField(vec2(uv.x * 20.0, uv.y * 3.0), 0.35, t);
        float cloud = smoothstep(0.45, 0.85, fbm(vec2(uv.x * 7.0 + t * 0.01, uv.y * 0.8)));
        m = mat(vec3(0.025, 0.03, 0.05) + vec3(0.03, 0.035, 0.05) * cloud);
        m.env = vec3(0.1, 0.11, 0.15);
        m.spec = vec3(0.9, 0.92, 1.0) * 0.7;
        m.gloss = 60.0;
        m.glow = vec3(0.75, 0.8, 0.95) * (lip * 0.14 + inlay * 0.32 + seam * 0.22) + vec3(0.9, 0.93, 1.0) * stars * 1.8
               + vec3(0.12, 0.13, 0.18) * cloud * 0.25;
    } else if (style == S_PRISMATIC) {
        // Clear crystal with a chrome-blue core and glowing iridescent edges.
        vec3 iri = holo(uv.x * 1.3 + ndv + t * 0.05);
        float ridge = 1.0 - smoothstep(0.0, 0.35, edge);
        m = mat(vec3(0.25, 0.27, 0.45));
        m.env = mix(vec3(0.45, 0.5, 0.8), iri * 0.7, 0.5);
        m.spec = vec3(1.0) * 1.4;
        m.gloss = 70.0;
        m.glow = iri * (lip * 1.2 + inlay * 0.6) + vec3(0.6, 0.75, 1.0) * ridge * 0.3;
    } else if (style == S_FIRE) {
        // Glossy black, with thin threads of flame licking along it the way the fire runs through the leaf.
        vec2 q = vec2(uv.x * 6.0 - t * 0.25, uv.y * 0.9);
        float flow = fbm(q + 1.6 * vec2(fbm(q + 2.3), fbm(q + 7.1)));
        float threads = exp(-abs(flow - 0.5) * 22.0) * (0.35 + 0.65 * smoothstep(0.2, 0.8, edge));
        m = mat(vec3(0.025, 0.025, 0.028));
        m.env = vec3(0.1);
        m.spec = vec3(0.8);
        m.gloss = 60.0;
        m.glow = hue * (lip * 0.75 + inlay * 0.3 + threads * 1.2 + seam * (0.25 + 0.9 * threads));
    } else if (style == S_AURORA) {
        // Dark arctic glass with the lights running along its edges, green turning to violet and back.
        vec3 flow = mix(vec3(0.16, 1.0, 0.52), vec3(0.62, 0.3, 1.0), 0.5 + 0.5 * sin(uv.x * 4.0 - t * 0.5));
        m = mat(vec3(0.012, 0.02, 0.03));
        m.env = vec3(0.08, 0.14, 0.16);
        m.spec = vec3(0.8, 1.0, 0.95);
        m.gloss = 80.0;
        m.glow = flow * (lip * 0.9 + inlay * 0.5 + seam * 0.25);
    } else if (style == S_SAKURA) {
        // Rose pearl ribs, like the midrib of a petal: pale and softly iridescent, deepening to cherry at the
        // edges, with rose-gold tips.
        vec3 pearl = mix(vec3(1.0, 0.86, 0.9), vec3(0.78, 0.3, 0.5), smoothstep(0.62, 1.0, edge)) + holo(uv.x * 0.8 + ndv + t * 0.03) * 0.06;
        m = mat(pearl * 0.72);
        m.env = pearl * 0.3;
        m.spec = vec3(1.0, 0.92, 0.95) * 0.8;
        m.gloss = 55.0;
        m.glow = pearl * 0.3 + vec3(1.0, 0.7, 0.82) * seam * 0.2 + vec3(1.0, 0.84, 0.7) * smoothstep(0.9, 0.97, uv.x) * 0.7;
    } else if (style == S_NEON) {
        // Black chrome carrying neon tubes along its edges; a pulse of light runs down the ridge.
        vec3 tube = mix(hue, neonSecond(hue), smoothstep(0.0, 1.0, uv.x));
        float run = pow(1.0 - fract(uv.x * 1.5 - t * 0.6), 10.0);
        m = mat(vec3(0.02, 0.02, 0.03));
        m.env = vec3(0.14);
        m.spec = vec3(1.2);
        m.gloss = 90.0;
        m.glow = tube * (lip * 1.1 + inlay * 0.5) + mix(tube, vec3(1.0), 0.6) * seam * (0.15 + 1.2 * run);
    } else if (style == S_GALAXY || style == S_STORM) {
        // A dark, glossy frame with life inside it: a dusting of stars and a faint nebula seam for the galaxy,
        // a crackle of lightning running along for the storm. A thin edge catches the colour of its light.
        m = mat(mix(vec3(0.03), vec3(0.03, 0.025, 0.04), colourfulness(hue)));
        m.env = mix(vec3(0.12), hue * 0.2, 0.4 * colourfulness(hue));
        m.spec = vec3(1.0) * 1.2;
        m.gloss = 80.0;
        if (style == S_GALAXY) {
            // Sculpted dark violet-obsidian ribs with crisp lilac ridge highlights and delicate edge gleam.
            float cf = colourfulness(hue);
            vec3 lilac = mix(hue, vec3(0.95, 0.84, 1.0), 0.55);
            vec3 magenta = mix(hue, emissiveTint(clamp(hueShift(hue, 0.11), 0.0, 1.0)), 0.65 * cf);
            float stars = starField(vec2(uv.x * 24.0, uv.y * 3.0), 0.24, t);
            float ridge = 1.0 - smoothstep(0.04, 0.24, edge);
            m = mat(mix(vec3(0.03), vec3(0.055, 0.028, 0.095), cf));
            m.env = mix(vec3(0.08), hue * 0.28, cf);
            m.spec = mix(vec3(0.85), lilac, 0.6) * 0.72;
            m.gloss = 64.0;
            m.glow = magenta * (lip * 0.52 + inlay * 0.45) + lilac * ridge * 0.52 + vec3(0.98, 0.94, 1.0) * stars * 1.4;
        } else {
            float d = crackDistance(vec2(uv.x * 4.0, uv.y * 0.35), t * 1.3);
            float pulse = 0.65 + 0.35 * sin(t * 5.0 + uv.x * 7.0);
            m.glow = hue * (lip * 0.5 + inlay * 0.3 + seam * 0.3 * pulse) + mix(hue, vec3(1.0), 0.6) * stroke(d, 0.018) * pulse * 1.5 + hue * exp(-d * 20.0) * 0.45 * pulse;
        }
    } else {
        m = mat(tint * 0.42);
        m.spec = vec3(0.4);
        m.gloss = 28.0;
    }
    m.height = edge * 0.2;
    return m;
}

// ------------------------------------------------------------------ headband cloth (s along in blocks, c across 0..1)
Mat cloth(int style, float s, float c, bool tail, vec3 tint, float t) {
    if (style == S_BLACK_VELVET) return blackVelvetCloth(s, c, tail);
    if (style == S_THORNROSE) {
        // Crimson velvet between red-lit edges; a gilded stem winds along the middle, a thorn at every crest.
        float weave = fbm(vec2(s * 9.0, c * 3.0) + 4.0);
        Mat m = mat(mix(vec3(0.10, 0.002, 0.010), vec3(0.30, 0.008, 0.028), weave));
        float border = stroke(c - 0.07, 0.04) + stroke(c - 0.93, 0.04);
        float along = abs(s) * (tail ? 34.0 : 46.0);
        float stem = stroke(c - 0.5 - 0.17 * sin(along), 0.05);
        float thorn = smoothstep(0.93, 1.0, abs(sin(along))) * stroke(c - 0.5 - 0.27 * sign(sin(along)), 0.07);
        vec3 gold = vec3(0.62, 0.46, 0.13) * (0.8 + 0.4 * weave);
        m.albedo = mix(m.albedo, gold, max(stem, thorn));
        m.spec = vec3(0.08); m.gloss = 30.0;
        m.glow = m.albedo * 0.20 + selectedAccent(style) * border * 0.60 + gold * max(stem, thorn) * 0.30;
        return m;
    }
    if (style == S_EMBER_PETAL) {
        float along = tail ? clamp(abs(s) / 0.24, 0.0, 1.0) : abs(fract(s * 1.70 + 0.5) * 2.0 - 1.0);
        float u = mix(0.15, 0.87, along);
        Mat m = emberPetalFabric(vec2(u, 0.91 - u * 0.89 + (c - 0.5) * (tail ? 0.30 : 0.17)));
        float piping = stroke(min(c, 1.0 - c) - 0.045, 0.015);
        m.glow += vec3(0.45, 0.070, 0.013) * piping;
        return m;
    }
    if (style == S_THE_ABYSS) {
        // Trench-black abyssal silk warming to eerie bioluminescent cyan along the lower hem and swallowtail tips.
        vec3 accent = selectedAccent(style), aqua = vec3(0.36, 0.95, 0.98);
        if (tail) {
            float along = clamp(s / 0.24, 0.0, 1.0);
            float tipGlow = smoothstep(0.32, 1.0, along);
            float edgePiping = stroke(abs(c - 0.5) - 0.43, 0.035);
            float dots = selectedDots(vec2(s * 2.4, c * 0.6) + vec2(0.0, -t * 0.01), 0.35, t);
            vec3 baseCol = mix(vec3(0.004, 0.012, 0.024), vec3(0.014, 0.085, 0.115), tipGlow);
            Mat r = mat(baseCol);
            r.env = vec3(0.01, 0.04, 0.055);
            r.spec = vec3(0.08, 0.20, 0.24);
            r.gloss = 44.0;
            r.glow = accent * (tipGlow * 0.55 + edgePiping * (0.28 + 0.42 * tipGlow)) + aqua * (dots * 1.15 + tipGlow * tipGlow * 0.35);
            return r;
        }
        float lowerGlow = smoothstep(0.35, 0.96, c);
        float ripple = 0.45 + 0.55 * sin(abs(s) * 14.0 - t * 1.3);
        float driftLine = stroke(c - 0.62 - 0.12 * sin(s * 12.0 + t * 0.45), 0.025) * ripple;
        float dots = selectedDots(vec2(abs(s) * 1.5, c * 0.45) + vec2(0.0, -t * 0.008), 0.32, t);
        float topRim = stroke(c - 0.06, 0.020), botRim = stroke(c - 0.94, 0.024);
        Mat m = mat(mix(vec3(0.003, 0.009, 0.020), vec3(0.010, 0.058, 0.082), lowerGlow));
        m.env = vec3(0.01, 0.03, 0.045);
        m.spec = vec3(0.06, 0.14, 0.18);
        m.gloss = 40.0;
        m.glow = accent * (lowerGlow * 0.36 + topRim * 0.20 + botRim * 0.68 + driftLine * 0.32) + aqua * (dots * 1.05 + botRim * 0.22);
        return m;
    }
    if (selectedSet(style)) {
        vec2 p = vec2(abs(s) * (tail ? 2.8 : 1.3) + 0.12, c * (tail ? 0.18 : 0.4));
        Mat m = selectedMembrane(style, p, 0.72, t, 0.7);
        float border = stroke(c - 0.06, 0.023) + stroke(c - 0.94, 0.023);
        m.albedo *= style == S_ROSE_QUARTZ ? 0.95 : 0.72;
        m.glow = m.glow * 0.70 + selectedAccent(style) * border * 0.31;
        return m;
    }
    vec3 hue = emissiveTint(tint);
    float borders = stroke(abs(c - 0.5) - 0.38, 0.045);
    if (style == S_BLOODMOON) {
        // Obsidian-oxblood silk with fine beating crimson arterial threads and hairline garnet edge piping.
        float vein = stroke(crackDistance(vec2(s * 5.8, c * 1.5) + 11.0, 0.0), 0.014);
        float beat = heartbeat(t * 0.78, abs(s) * 1.35);
        float along = tail ? clamp(s / 0.24, 0.0, 1.0) : 0.0;
        vec3 silk = mix(vec3(0.022, 0.002, 0.005), vec3(0.11, 0.004, 0.012), fbm(vec2(s * 8.0, c * 2.0))) * (1.0 - 0.55 * along);
        float piping = tail ? stroke(abs(c - 0.5) - 0.43, 0.032) : (stroke(c - 0.065, 0.018) + stroke(c - 0.935, 0.018));
        Mat m = mat(silk);
        m.env = vec3(0.035, 0.005, 0.008);
        m.spec = vec3(0.65, 0.22, 0.20) * 0.34;
        m.gloss = 44.0;
        m.glow = silk * (0.28 + 0.24 * beat) + vec3(0.88, 0.018, 0.034) * vein * (0.46 + 1.25 * beat) * (1.0 - 0.40 * along)
               + vec3(0.76, 0.016, 0.030) * piping * 0.62;
        m.height = vein * 0.7;
        m.bumpAmount = 0.002;
        return m;
    }
    if (style == S_DARKNESS) {
        // A strip of nothing with a hairline along each edge, and stars sinking toward the knot.
        float falling = starField(vec2(abs(s) * 20.0 + t * 0.22, c * 4.0), 0.26, t);
        Mat m = mat(vec3(0.001));
        m.glow = vec3(0.72, 0.76, 0.96) * (stroke(c - 0.06, 0.018) + stroke(c - 0.94, 0.018)) * 0.78 + vec3(0.72, 0.78, 1.0) * falling * 0.75;
        return m;
    }
    if (divineFamily(style)) {
        // Black satin crossed by thin gold lightning veins, with a gold diamond either side of the knot at the
        // back, joined to it by a fine line. Tails carry gold edges and gilded tips.
        float filigree;
        if (tail) {
            filigree = stroke(abs(c - 0.5) - 0.4, 0.04) + smoothstep(0.82, 0.9, s / 0.24) * 0.9;
        } else {
            // s is 0 at the back centre, in blocks along the band; c runs across it.
            float back = step(abs(s), 0.3);
            float vein = stroke(crackDistance(vec2(s * 6.0, c * 1.5) + 11.0, 0.0), 0.018);
            float shape = abs(abs(s) - 0.176) / 0.027 + abs(c - 0.5) / 0.2;
            float diamond = (stroke(shape - 1.0, 0.14) + (1.0 - smoothstep(0.5, 0.65, shape)) * 0.7) * back;
            float line = stroke(c - 0.5, 0.02) * step(1.1, shape) * step(abs(s), 0.2);
            filigree = vein * 1.2 + diamond + line * 0.8 + (stroke(c - 0.06, 0.02) + stroke(c - 0.94, 0.02)) * 0.3;
        }
        filigree = clamp(filigree, 0.0, 1.0);
        Mat m = mat(vec3(0.028, 0.025, 0.022));
        m.env = vec3(0.08);
        m.spec = vec3(1.0, 0.95, 0.85) * 0.8;
        m.gloss = 34.0;
        m.glow = divineAccent(style) * filigree * (style == S_DARKNESS ? 1.35 : (style == S_BLOODMOON ? 1.5 : 1.05));
        m.height = filigree;
        m.bumpAmount = 0.002;
        return m;
    }
    if (style == S_AURORA) {
        // A strip of the same arctic night: the lights stand on the band's lower edge and stream up across it.
        if (tail) {
            vec3 ribbon = mix(vec3(0.16, 1.0, 0.52), vec3(0.62, 0.3, 1.0), smoothstep(0.02, 0.28, s));
            Mat r = mat(ribbon * 0.12);
            r.env = ribbon * 0.2;
            r.spec = vec3(0.8);
            r.gloss = 40.0;
            r.glow = ribbon * (0.3 + 0.25 * (1.0 - abs(c - 0.5) * 2.0) + stroke(abs(c - 0.5) - 0.42, 0.05) * 0.7);
            return r;
        }
        vec3 lights = auroraLight(vec2(s * 8.0, (0.95 - c) / 0.9), t);
        Mat m = mat(vec3(0.008, 0.018, 0.03));
        m.env = vec3(0.04, 0.07, 0.08);
        m.spec = vec3(0.7, 1.0, 0.9) * 0.6;
        m.gloss = 60.0;
        m.glow = lights * 1.1 + vec3(0.9, 0.95, 1.0) * starField(vec2(s * 70.0, c * 9.0), 0.2, t) * (1.0 - clamp(dot(lights, vec3(0.6)), 0.0, 1.0));
        return m;
    }
    if (style == S_SAKURA) {
        // White silk blushing pink toward rose borders, printed with a row of blossoms; tails deepen to rose.
        vec3 silk = mix(vec3(0.98, 0.93, 0.95), vec3(1.0, 0.78, 0.87), smoothstep(0.2, 0.9, abs(c - 0.5) * 2.0));
        float flowers = 0.0, heart = 0.0;
        if (tail) {
            silk = mix(vec3(1.0, 0.86, 0.92), vec3(0.96, 0.42, 0.64), smoothstep(0.0, 0.26, s));
        } else {
            float cell = floor(s / 0.105);
            vec2 f = vec2(fract(s / 0.105) - 0.5, (c - 0.5) * 1.24);
            float h = hash12(vec2(cell, 2.0));
            vec2 b = blossom((f - vec2(0.0, (h - 0.5) * 0.14)) / (0.3 + 0.08 * h), h * 20.0);
            flowers = b.x;
            heart = b.x * (1.0 - smoothstep(0.05, 0.45, b.y));
        }
        float edging = tail ? stroke(abs(c - 0.5) - 0.42, 0.05) : borders;
        vec3 col = mix(silk, vec3(1.0, 0.6, 0.78), flowers * 0.9);
        col = mix(col, vec3(0.93, 0.3, 0.55), max(heart * 0.9, edging * 0.85));
        Mat m = mat(col * 0.62);
        m.env = col * 0.08;
        m.spec = vec3(1.0, 0.95, 0.97) * 0.45;
        m.gloss = 36.0;
        m.glow = col * 0.22 + vec3(1.0, 0.5, 0.72) * edging * 0.25;
        return m;
    }
    if (style == S_NEON) {
        // A visor: black glass with a row of level meters dancing along it between two neon rails.
        vec3 hue2 = neonSecond(hue);
        vec3 rail = mix(hue, hue2, 0.5 + 0.5 * sin(s * 5.0 + t * 0.4));
        Mat m = mat(vec3(0.015, 0.016, 0.03));
        m.env = vec3(0.1);
        m.spec = vec3(1.0);
        m.gloss = 80.0;
        if (tail) {
            float chevron = gridLine(s / 0.045 - t * 0.9 + abs(c - 0.5) * 1.2, 0.16);
            m.glow = rail * (stroke(abs(c - 0.5) - 0.42, 0.06) + chevron * 0.55);
            return m;
        }
        float cells = s / 0.021, bar = floor(cells);
        float gap = smoothstep(0.1, 0.22, fract(cells)) * smoothstep(0.9, 0.78, fract(cells));
        float level = 0.2 + 0.75 * (0.5 + 0.5 * sin(bar * 0.9 + t * 3.0)) * (0.5 + 0.5 * sin(bar * 0.37 - t * 1.7));
        float h = (0.82 - c) / 0.64;
        float led = smoothstep(0.12, 0.3, fract(h * 6.0));
        float on = step(0.0, h) * step(h, level) * gap * led * (1.0 - smoothstep(0.3, 0.8, fwidth(cells)));
        m.glow = mix(hue, hue2, clamp(h, 0.0, 1.0)) * on * 1.1 + rail * borders;
        return m;
    }
    if (style == S_ECLIPSE) {
        // Midnight-indigo night silk carrying drifting slate clouds, sparse stars and thin moonlight-silver piping.
        // Flanking the back medallion, delicate waxing/waning silver crescents tie the band to the wings and cape.
        vec3 silver = vec3(0.84, 0.88, 0.97);
        vec3 warmMoon = vec3(1.0, 0.96, 0.85);
        if (tail) {
            float along = clamp(s / 0.29, 0.0, 1.0);
            float mist = fbm(vec2(s * 7.5 + t * 0.01, c * 2.5));
            vec3 silk = mix(vec3(0.028, 0.033, 0.058), vec3(0.012, 0.015, 0.028), along) + vec3(0.04, 0.048, 0.072) * smoothstep(0.45, 0.85, mist);
            float piping = stroke(abs(c - 0.5) - 0.43, 0.035);
            float stars = starField(vec2(s * 30.0, c * 5.0) + 2.0, 0.14, t);
            float tipStar = fourPointStar(vec2((c - 0.5) * 0.046, along * 0.27 - 0.215) / 0.015);
            Mat r = mat(mix(silk, silver * 0.55, piping * 0.8));
            r.env = vec3(0.04, 0.045, 0.068);
            r.spec = silver * 0.26;
            r.gloss = 42.0;
            r.glow = silk * 0.28 + silver * (piping * 0.44 + stars * 1.1) + warmMoon * tipStar * 0.82;
            return r;
        }
        vec2 skyUV = vec2(s * 3.8 + t * 0.01, c * 1.1);
        float cloud = smoothstep(0.42, 0.85, fbm(skyUV) * 0.72 + fbm(skyUV * 2.1 + 3.0) * 0.42);
        vec3 night = mix(vec3(0.020, 0.024, 0.044), vec3(0.085, 0.098, 0.145), cloud * 0.78);
        float stars = starField(vec2(s * 36.0, c * 6.0), 0.15, t);
        float border = stroke(c - 0.075, 0.022) + stroke(c - 0.925, 0.022);
        // Subtle lunar-phase filigree flanking the back medallion: a hairline thread and tiny facing crescent.
        float distBack = abs(s);
        float thread = stroke(c - 0.5, 0.015) * smoothstep(0.06, 0.09, distBack) * (1.0 - smoothstep(0.18, 0.23, distBack));
        vec2 mc = vec2((distBack - 0.145) / 0.022, (c - 0.5) * 0.13 / 0.022);
        float sideMoon = clamp((1.0 - smoothstep(0.86, 1.0, length(mc))) - (1.0 - smoothstep(0.74, 0.88, length(mc - vec2(0.38, 0.0)))), 0.0, 1.0) * step(distBack, 0.25);
        float trim = clamp(border + thread * 0.55, 0.0, 1.0);
        Mat m = mat(mix(night, silver * 0.45, trim * 0.65));
        m.env = vec3(0.045, 0.052, 0.078);
        m.spec = silver * 0.28;
        m.gloss = 44.0;
        m.glow = night * 0.25 + vec3(0.24, 0.27, 0.36) * cloud * 0.22 + silver * (border * 0.52 + thread * 0.32 + stars * 1.15)
               + warmMoon * sideMoon * 0.78;
        return m;
    }
    if (style == S_PRISMATIC) {
        // Faceted crystal: every facet a different shade of blue, violet or pink, bright edges between them,
        // and glowing crystal rims.
        vec3 shard = voronoi(vec2(s * 9.0, c * 1.4));
        vec3 facetColour = mix(mix(vec3(0.2, 0.45, 1.0), vec3(0.6, 0.25, 1.0), shard.y), vec3(1.0, 0.35, 0.85), step(0.7, shard.y));
        float lit = 0.55 + 0.45 * sin(t * 1.3 + shard.y * 20.0);
        Mat m = mat(facetColour * 0.35);
        m.env = facetColour * 0.4;
        m.spec = vec3(1.0) * 1.3;
        m.gloss = 70.0;
        m.glow = facetColour * (0.4 + 0.35 * lit) + vec3(0.85, 0.95, 1.0) * stroke(shard.x, 0.02) * 0.6
               + vec3(0.6, 0.85, 1.0) * borders * 0.9;
        return m;
    }
    if (style == S_FIRE) {
        float rise = 1.0 - c;
        float n = fbm(vec2(s * 9.0, c * 2.5 + t * 1.6));
        float tongue = 1.0-smoothstep(0.0, 0.15, rise - n * 0.9);
        if (tail) tongue = smoothstep(0.3, 0.75, fbm(vec2(s * 6.0 - t * 1.8, c * 3.0))) * 0.8;
        // Black cloth with glowing red edges and fire licking up from inside.
        float edges = tail ? stroke(abs(c - 0.5) - 0.42, 0.06) : borders;
        Mat m = mat(vec3(0.02) + hue * 0.1 * tongue);
        m.env = vec3(0.06);
        m.spec = vec3(0.6);
        m.gloss = 30.0;
        m.glow = hue * (tongue * 0.35 + stroke(n - 0.55, 0.02) * 0.3 + edges * 0.9);
        return m;
    }
    if (style == S_GALAXY) {
        // Deep cosmic band with a crisp glowing violet trim and centered spiral vortex; sleek swallowtail ribbons.
        float cf = colourfulness(hue);
        vec3 magenta = mix(hue, emissiveTint(clamp(hueShift(hue, 0.12), 0.0, 1.0)), 0.75 * cf);
        vec3 lilac = mix(hue, vec3(0.96, 0.84, 1.0), 0.52);
        if (tail) {
            float along = clamp(s / 0.22, 0.0, 1.0);
            vec3 ribbon = mix(hue * 0.55, magenta * 0.95, smoothstep(0.10, 0.95, along));
            float centreGlow = 0.55 + 0.45 * (1.0 - abs(c - 0.5) * 1.8);
            float edgePiping = stroke(abs(c - 0.5) - 0.43, 0.045);
            float sparkles = starField(vec2(s * 34.0, c * 8.0) + 3.0, 0.16, t);
            Mat r = mat(ribbon * 0.22);
            r.env = ribbon * 0.08;
            r.spec = lilac * 0.22;
            r.gloss = 40.0;
            r.glow = ribbon * centreGlow * 0.72 + lilac * edgePiping * 0.88 + vec3(1.0, 0.96, 1.0) * sparkles * 1.3;
            return r;
        }
        vec2 q = vec2(s, c * 0.13);
        vec3 space = galaxySpace(q, vec2(0.0, 0.065), 0.115, hue, t);
        float rimLine = stroke(c - 0.06, 0.024) + stroke(c - 0.94, 0.024);
        Mat m = mat(space * 0.16);
        m.env = mix(vec3(0.02), hue * 0.05, cf);
        m.spec = lilac * 0.14;
        m.gloss = 44.0;
        m.glow = space * 1.05 + mix(hue, lilac, 0.45) * rimLine * 0.78;
        return m;
    }
    if (style == S_STORM) {
        float d = crackDistance(vec2(s * 8.0, c * 1.6), t * 1.6);
        float pulse = 0.65 + 0.35 * sin(t * 6.0 + hash12(vec2(floor(s * 6.0), 1.0)) * TAU);
        Mat m = mat(mix(vec3(0.03), vec3(0.03, 0.02, 0.06), colourfulness(hue)));
        m.env = mix(vec3(0.09), vec3(0.08, 0.08, 0.12), colourfulness(hue));
        m.spec = vec3(0.8);
        m.gloss = 48.0;
        m.glow = (mix(hue, vec3(1.0), 0.7) * stroke(d, 0.006) * 1.2 + hue * exp(-d * 45.0) * 0.5) * pulse;
        return m;
    }
    float threadResolution = 1.0-smoothstep(0.8,2.8,max(fwidth(s)*420.0,fwidth(c)*60.0));
    float weave = 0.93 + 0.07 * sin(s * 420.0) * sin(c * 60.0) * threadResolution;
    Mat m = mat(tint * weave);
    m.spec = vec3(0.25);
    m.gloss = 14.0;
    return m;
}

// ------------------------------------------------------------------ faceted gems and emblems
Mat gem(int style, vec2 uv, float facet, vec3 tint, float t, float ndv) {
    if (style == S_THORNROSE || style == S_BLACK_VELVET) {
        // A rose at the knot: the two blossom cards, the upper a smaller turned ring of petals over the open flower.
        vec2 bloom = rose(facet > 0.6 ? turned(uv, 0.65) / 0.96 : uv / 0.96);
        if (bloom.x < 0.5) discard;
        vec3 petal = mix(vec3(0.085, 0.0, 0.006), vec3(0.88, 0.035, 0.065), bloom.y) + vec3(0.9, 0.35, 0.30) * smoothstep(0.88, 1.0, bloom.y) * 0.18;
        // Black Velvet's rose is worked in gold.
        if (style == S_BLACK_VELVET) petal = VELVET_GOLD * (0.22 + 1.05 * bloom.y) + vec3(1.0, 0.86, 0.55) * smoothstep(0.88, 1.0, bloom.y) * 0.20;
        Mat m = mat(petal * 0.75);
        m.env = petal * 0.08; m.spec = vec3(0.25); m.gloss = 40.0;
        m.glow = petal * 0.45;
        return m;
    }
    if (style == S_EMBER_PETAL) {
        // A lit ember cut as a stone: orange crown facets, the sloped bezel round them gilded.
        bool bezel = uv.y > 0.5; // only the bezel's quads run past the crown's half-height
        vec3 hot = mix(vec3(0.21, 0.008, 0.020), vec3(0.98, 0.26, 0.036), facet);
        vec3 colour = bezel ? vec3(0.52, 0.10, 0.039) * (0.55 + 0.45 * facet) : hot;
        Mat m = mat(colour * 0.5);
        m.env = colour * 0.14; m.spec = vec3(0.45); m.gloss = 80.0;
        m.glow = colour * (bezel ? 0.22 : 0.48 + 0.10 * sin(t * 0.9 + facet * 4.0));
        return m;
    }
    if (style == S_THE_ABYSS) {
        // Domed abyssal lantern pearl: dark trench-obsidian bezel cradling a softly pulsing bioluminescent heart.
        float r = uv.x;
        float bezel = smoothstep(0.78, 0.92, r);
        float breath = 0.78 + 0.22 * sin(t * 1.4);
        float core = exp(-r * r * 5.2);
        float ring = exp(-pow((r - 0.62) * 8.0, 2.0));
        vec3 deepTeal = vec3(0.012, 0.14, 0.20);
        vec3 cyan = vec3(0.06, 0.78, 0.92);
        vec3 pearl = vec3(0.62, 0.98, 1.0);
        vec3 body = mix(deepTeal, vec3(0.006, 0.014, 0.024), bezel);
        Mat m = mat(body);
        m.env = mix(cyan * 0.25, vec3(0.04, 0.12, 0.16), bezel);
        m.spec = vec3(0.65, 0.95, 1.0) * 0.85;
        m.gloss = 95.0;
        m.glow = (cyan * (0.35 + ring * 0.45) + pearl * core * 1.15) * (1.0 - bezel) * breath
               + cyan * smoothstep(0.86, 0.96, r) * 0.28;
        return m;
    }
    if (selectedSet(style)) {
        vec3 accent = selectedAccent(style);
        vec3 colour = mix(accent * 0.38, mix(accent, vec3(1.0), 0.35), facet);
        Mat m = mat(colour * 0.55);
        m.env = colour * 0.12; m.spec = vec3(0.35); m.gloss = 75.0;
        m.glow = colour * (0.28 + 0.08 * sin(t * 0.8 + facet * 4.0));
        return m;
    }
    float sparkle = pow(0.5 + 0.5 * sin(t * 2.3 + facet * 17.0), 6.0);
    Mat m;
    if (style == S_SAKURA) {
        // The blossom at the knot: two stacked cards cut into petals. The lower is the open flower, the upper a
        // smaller ring of petals turned half a petal round, with golden stamens at its heart.
        bool upper = facet > 0.6;
        vec2 b = blossom(uv / 0.95, upper ? 0.628 : 0.0);
        if (b.x < 0.5) discard;
        vec3 petal = mix(vec3(0.97, 0.42, 0.63), vec3(1.0, 0.9, 0.94), smoothstep(0.05, 0.85, b.y));
        if (upper) petal = mix(vec3(1.0, 0.78, 0.4), mix(vec3(1.0, 0.72, 0.84), vec3(1.0, 0.96, 0.98), smoothstep(0.25, 0.9, b.y)), smoothstep(0.16, 0.26, b.y));
        m = mat(petal * 0.6);
        m.env = petal * 0.1;
        m.spec = vec3(0.35);
        m.gloss = 30.0;
        m.glow = petal * (0.3 + 0.15 * sparkle);
    } else if (style == S_AURORA) {
        // A crystal with the lights caught in it: each facet somewhere between green and violet, slowly changing.
        vec3 lightsColour = mix(vec3(0.16, 1.0, 0.52), vec3(0.62, 0.3, 1.0), 0.5 + 0.5 * sin(facet * 6.0 + t * 0.6 + ndv * 2.0));
        m = mat(lightsColour * 0.25);
        m.env = lightsColour * 0.5;
        m.spec = vec3(1.0) * 1.5;
        m.gloss = 90.0;
        m.glow = lightsColour * (0.5 + 0.6 * sparkle);
    } else if (style == S_PRISMATIC) {
        vec3 iri = holo(facet * 2.1 + ndv * 1.4 + t * 0.08);
        m = mat(iri * 0.4);
        m.env = iri * 0.6;
        m.spec = vec3(1.0) * 1.6;
        m.gloss = 90.0;
        m.glow = iri * (0.45 + 0.6 * sparkle);
    } else if (style == S_ECLIPSE) {
        // Deep nocturnal eclipse disc inside a hairline moonlight-silver and warm-corona bezel.
        vec3 silver = vec3(0.84, 0.88, 0.97);
        vec3 corona = vec3(1.0, 0.94, 0.80);
        float rim = smoothstep(0.83, 0.92, uv.x);
        float innerHalo = exp(-pow((uv.x - 0.82) * 9.0, 2.0)) * 0.45;
        m = mat(mix(vec3(0.015, 0.019, 0.036), silver * 0.42, rim));
        m.env = mix(vec3(0.03, 0.035, 0.055), silver * 0.55, rim);
        m.spec = silver * 0.7;
        m.gloss = 68.0;
        m.glow = silver * rim * (0.45 + 0.35 * sparkle) + corona * innerHalo * 0.55;
    } else if ((style == S_STORM || style == S_NEON) && uv.x > 0.99) {
        vec3 silver = vec3(0.8, 0.83, 0.92);
        m = mat(silver * 0.35);
        m.env = silver * 0.6;
        m.spec = vec3(1.0) * 1.3;
        m.gloss = 80.0;
        m.glow = silver * 0.12;
    } else if (style == S_STORM || style == S_NEON) {
        vec3 hue = emissiveTint(tint);
        m = mat(hue * 0.3);
        m.env = mix(hue, vec3(0.86, 0.89, 0.97), 0.5) * 0.6;
        m.spec = vec3(1.0) * 1.4;
        m.gloss = 85.0;
        m.glow = mix(hue, vec3(1.0), 0.35) * (0.6 + 0.7 * sparkle);
    } else if (style == S_FIRE) {
        vec3 hue = emissiveTint(tint);
        m = mat(hue * 0.3);
        m.env = hue * 0.4;
        m.spec = vec3(1.0) * 1.3;
        m.gloss = 80.0;
        m.glow = mix(hue, vec3(1.0), facet * 0.4) * (0.55 + 0.6 * sparkle);
    } else if (style == S_GALAXY) {
        vec3 silver = vec3(0.86, 0.89, 0.97);
        m = mat(silver * 0.4);
        m.env = silver * 0.7;
        m.spec = vec3(1.0) * 1.5;
        m.gloss = 90.0;
        m.glow = silver * (0.25 + 0.6 * sparkle);
    } else if (divineFamily(style)) {
        vec3 gold = mix(vec3(0.85, 0.55, 0.12), vec3(1.0, 0.88, 0.5), facet);
        m = mat(gold * 0.45);
        m.env = gold * 0.8;
        m.spec = vec3(1.0, 0.95, 0.8) * 1.5;
        m.gloss = 90.0;
        m.glow = gold * (0.4 + 0.7 * sparkle);
        if (style != S_GOLD) {
            vec3 accent = divineAccent(style);
            vec3 gemColor = mix(accent * 0.48, mix(accent, vec3(1.0), style == S_BLOODMOON ? 0.25 : 0.45), facet);
            m.albedo = gemColor * 0.38; m.env = gemColor * 0.65;
            m.spec = vec3(1.0) * (style == S_DARKNESS ? 0.8 : 1.5);
            m.glow = gemColor * (style == S_DARKNESS ? 1.1 : 0.5 + 0.6 * sparkle);
            if (style == S_BLOODMOON) {
                if (uv.x > 0.99) {
                    // Forged charred-obsidian bezel cradling the blood-ruby clasp.
                    m = mat(vec3(0.020, 0.012, 0.014));
                    m.env = vec3(0.06, 0.02, 0.022);
                    m.spec = vec3(0.65, 0.35, 0.35) * 0.55;
                    m.gloss = 54.0;
                    m.glow = vec3(0.42, 0.015, 0.025) * 0.28;
                } else {
                    // Deep faceted pigeon-blood ruby pulsing softly on the slow heartbeat.
                    float beat = heartbeat(t * 0.78, 0.0);
                    vec3 blood = mix(vec3(0.14, 0.002, 0.010), vec3(0.88, 0.024, 0.048), facet * facet);
                    m.albedo = blood * 0.42; m.env = blood * 0.35 + vec3(0.02);
                    m.spec = vec3(1.0, 0.68, 0.66) * 1.1; m.gloss = 110.0;
                    m.glow = blood * (0.36 + 0.72 * beat);
                }
            } else if (style == S_DARKNESS) {
                // A black sphere, nothing visible on it but the thin bright ring where its edge bends the light.
                m.albedo = vec3(0.0002); m.env = vec3(0.0); m.spec = vec3(0.0);
                m.glow = vec3(0.86, 0.90, 1.0) * pow(1.0 - ndv, 5.0) * 1.9;
            }
        }
    } else {
        m = bone(style, vec2(uv.x, 0.0), tint, t, ndv);
        m.glow += emissiveTint(tint) * 0.15 * (style == S_SOLID ? 0.0 : 1.0);
    }
    return m;
}

// ------------------------------------------------------------------ hats (the style slot carries the material)
// Must match BuiltInHats' material kinds. uv is in blocks along each surface (u) and across it (v);
// shade (vertex alpha) darkens recesses, or tells gem facets apart.
#define H_GOLD 0
#define H_GEM 1
#define H_VELVET 2
#define H_PEARL 3
#define H_STRAW 4
#define H_RIBBON 5
#define H_HALO 6
#define H_SILVER 7
#define H_BRIGHT_GOLD 8

Mat hat(int kind, vec2 uv, float shade, vec3 tint, float t, float ndv) {
    if (kind == H_GOLD) {
        // Polished yellow gold, deeper in the recesses, with a gleam drifting slowly round the band.
        vec3 gold = vec3(1.0, 0.74, 0.3);
        float gleam = pow(0.5 + 0.5 * sin(uv.x * 9.0 - t * 1.4), 18.0);
        Mat m = mat(gold * 0.32 * mix(0.55, 1.0, shade));
        m.env = gold * 0.85 * mix(0.6, 1.0, shade);
        m.spec = vec3(1.0, 0.9, 0.7) * 1.6;
        m.gloss = 85.0;
        m.glow = gold * (0.04 + 0.22 * gleam);
        return m;
    }
    if (kind == H_GEM) {
        // A deep, clear stone in the chosen colour: each facet its own brightness, glinting in turn.
        vec3 hue = mix(tint, emissiveTint(tint), 0.35);
        float sparkle = pow(0.5 + 0.5 * sin(t * 2.1 + shade * 23.0), 8.0);
        Mat m = mat(hue * 0.22);
        m.env = hue * 0.55 + vec3(0.08);
        m.spec = vec3(1.0) * 1.8;
        m.gloss = 120.0;
        m.glow = hue * (0.15 + 0.25 * shade + 0.45 * sparkle);
        return m;
    }
    if (kind == H_VELVET) {
        // Deep velvet: dark face-on, lighter at grazing angles where the pile catches the light.
        float fibre = 0.9 + 0.1 * noise(uv * 260.0);
        Mat m = mat(tint * 0.42 * fibre);
        m.env = tint * 0.35 * pow(1.0 - ndv, 2.0);
        m.spec = vec3(0.05);
        m.gloss = 8.0;
        return m;
    }
    if (kind == H_PEARL) {
        vec3 nacre = vec3(0.92, 0.9, 0.86) + holo(ndv * 1.3 + t * 0.03) * 0.08;
        Mat m = mat(nacre * 0.55);
        m.env = nacre * 0.45;
        m.spec = vec3(1.0) * 1.1;
        m.gloss = 60.0;
        m.glow = nacre * 0.06;
        return m;
    }
    if (kind == H_STRAW) {
        // Plaited straw: braids running round the hat, their strands slanting one way then the other, each
        // strand its own shade of wheat. Detail fades to an even tone where it would shimmer at a distance.
        float braid = uv.y * 30.0;
        float row = floor(braid), f = fract(braid);
        float slant = mod(row, 2.0) < 1.0 ? 1.0 : -1.0;
        float along = uv.x * 30.0 + slant * f;
        float ridge = sin(fract(along) * 3.14159) * (0.6 + 0.4 * sin(f * 3.14159));
        float gap = smoothstep(0.0, 0.08, f) * (1.0-smoothstep(0.92,1.0,f));
        float detail = clamp(1.6 - max(fwidth(braid), fwidth(along)) * 2.0, 0.0, 1.0);
        ridge = mix(0.75, ridge, detail);
        gap = mix(0.85, gap, detail);
        float tone = mix(0.5,hash12(vec2(row, floor(along))),detail);
        vec3 straw = mix(vec3(0.86, 0.7, 0.4), vec3(0.96, 0.84, 0.56), tone) * (0.62 + 0.38 * ridge) * mix(0.55, 1.0, gap);
        Mat m = mat(straw * mix(0.8, 1.0, shade));
        m.spec = vec3(0.22, 0.2, 0.15);
        m.gloss = 18.0;
        m.height = ridge * gap * detail;
        m.bumpAmount = 0.015;
        return m;
    }
    if (kind == H_RIBBON) {
        // Satin: a soft sheen across its width and a fine stitched line along both edges.
        float across = clamp(uv.y / 0.062, 0.0, 1.0);
        float sheen = pow(sin(across * 3.14159), 3.0);
        float stitch = (stroke(across - 0.12, 0.02) + stroke(across - 0.88, 0.02)) * step(0.5, fract(uv.x * 90.0));
        Mat m = mat(mix(tint * (0.55 + 0.25 * sheen), tint * 0.25, stitch * 0.6));
        m.env = tint * 0.2 + vec3(0.04);
        m.spec = vec3(1.0) * 0.7;
        m.gloss = 36.0;
        return m;
    }
    if (kind == H_SILVER || kind == H_BRIGHT_GOLD) {
        // Mirror-polished metal: an almost black body whose whole look is the bright studio it reflects. Fine ringed
        // grooves run up the horn's lower part (shade: 0 at the base, 1 at the tip) and fade out toward the point.
        vec3 metal = kind == H_SILVER ? vec3(0.96, 0.975, 1.0) : vec3(1.0, 0.76, 0.34);
        float rings = uv.y * 34.0;
        float groove = (1.0 - smoothstep(0.03, 0.11, abs(fract(rings) - 0.5))) * (1.0 - smoothstep(0.45, 0.62, shade));
        groove *= clamp(1.5 - fwidth(rings) * 2.0, 0.0, 1.0);
        Mat m = mat(metal * 0.07);
        m.mirror = metal * (1.0 - 0.35 * groove);
        m.spec = metal * mix(0.85,1.5,shade);
        m.gloss = mix(68.0,165.0,shade);
        m.height = -groove;
        m.bumpAmount = 0.02;
        return m;
    }
    // Halo: light itself, white-hot toward you and the chosen colour at its edges, with a slow shimmer.
    vec3 hue = emissiveTint(tint);
    float shimmer = 0.85 + 0.15 * sin(uv.x * 40.0 - t * 3.0);
    Mat m = mat(hue * 0.1);
    m.glow = mix(hue, vec3(1.0), 0.45 + 0.35 * ndv) * (0.9 + 0.7 * ndv) * shimmer;
    return m;
}

// ------------------------------------------------------------------ themed capes (vanilla 64x32 cape UVs)
// One flat artwork cell per selected set. Sample between texel centres so filtering never sees another cape.
Mat selectedCape(int style, vec2 uv, float t) {
    vec3 scene = capeArtwork(style, uv);
    if (style == S_TIDEPOOL) {
        // Live water in place of the printed pool: the caustic net drifts and flexes and rings spread from where
        // drops land. Only the artwork's frame is kept. The cape is 10 x 16, so w has square cells.
        vec2 w = uv * vec2(1.0, 1.6);
        vec2 flow = w + (vec2(fbm(w * 2.0 + t * 0.05), fbm(w * 2.0 + vec2(3.1, -t * 0.05))) - 0.5) * 0.10;
        vec2 net = tidepoolNet(flow * 0.62, t * 3.0);
        // Soft light either side of each caustic line with a bright core, as on a sunlit pool floor.
        float bright = exp(-net.x * 11.0), core = stroke(net.x, 0.030), fine = exp(-net.y * 16.0) * 0.30;
        vec3 light = selectedAccent(style);
        float rings = 0.0;
        for (int i = 0; i < 3; i++) {
            float clock = t * 0.11 + float(i) * 0.37, phase = fract(clock), drop = floor(clock);
            vec2 centre = vec2(0.2 + 0.6 * hash12(vec2(drop, float(i))), 0.25 + 1.1 * hash12(vec2(float(i) + 7.0, drop)));
            float d = length(w - centre), reach = phase * 0.55;
            rings += (stroke(d - reach, 0.012) + 0.6 * stroke(d - reach + 0.07, 0.009) * step(0.07, reach)) * (1.0 - phase) * (1.0 - phase);
        }
        vec3 water = mix(vec3(0.025, 0.16, 0.19), vec3(0.06, 0.30, 0.33), fbm(w * 2.4 - t * 0.03));
        water += light * (bright * 0.50 + fine + rings * 0.60) + vec3(0.75, 1.0, 0.95) * core * 0.50;
        float inside = smoothstep(0.035, 0.050, min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y) * 1.6));
        scene = mix(scene, water, inside);
    }
    Mat m = mat(scene * 0.62);
    m.glow = scene * 0.35;
    m.spec = vec3(0.018); m.gloss = 36.0;
    // Small motion complements the printed artwork without moving or replacing its main motif.
    if (style == S_BLEEDING_HEART) {
        m.glow *= 0.96 + heartbeat(t * 0.65, uv.y * 0.6) * 0.07;
    } else if (style == S_THE_ABYSS || style == S_NIGHTSHADE) {
        m.glow += selectedAccent(style) * selectedDots(uv + vec2(0.0, -t * 0.008), 0.045, t) * 0.10;
    }
    return m;
}

// Rising sheets of fire on the cloth. Advect a small rotating pocket of air up each plume so the
// flame rolls back over itself. The rotation vanishes at cell boundaries as successive eddies pass.
Mat fireCape(vec2 uv, vec3 tint, float t) {
    float h = 1.0 - uv.y;
    vec2 wind = vec2((uv.x - 0.5) * 1.9, h * 2.35 - t * 0.48);
    float row = floor(wind.y);
    vec2 eddy = hash22(vec2(row, 7.0));
    vec2 offset = vec2(wind.x - (eddy.x - 0.5) * 1.25, fract(wind.y) - 0.5);
    float shear = 0.52 * offset.y + 0.055 * sin(10.0 * wind.y + 2.7 * wind.x);
    float distanceToEddy = length(vec2((offset.x + shear) * 1.22, offset.y));
    float twist = (1.0 - smoothstep(0.0, 0.49, distanceToEddy)) * (1.40 + 1.27 * eddy.y)
                * (eddy.x < 0.5 ? -1.0 : 1.0);
    float sn = sin(twist), cs = cos(twist);
    vec2 rolled = vec2(uv.x, h) + (mat2(cs, sn, -sn, cs) * offset - offset) / vec2(1.9, 2.35);

    vec2 flow = rolled * vec2(4.7, 3.0) - vec2(0.0, t * 0.73);
    float draft = noise(flow * 0.66 + 17.3);
    float ripple = noise(flow * 1.9 + vec2(2.9 * draft, t * 0.16));
    float fringe = noise(flow * 4.4 + vec2(2.7 * ripple, 1.9 * draft));
    float x = rolled.x + (draft - 0.5) * 0.29 + (ripple - 0.5) * 0.13 + (fringe - 0.5) * 0.055;
    float spine = 0.48 + 0.14 * sin(6.2 * h - 0.95 * t) + 0.06 * sin(12.5 * h - 1.7 * t);
    float plume = max(0.90 - 3.0 * abs(x - spine), 0.58 - 3.6 * abs(x - 0.17 + 0.09 * sin(7.0 * h - t)));
    plume = max(plume, 0.65 - 3.9 * abs(x - 0.82 - 0.10 * sin(8.3 * h - t * 1.2)));
    // The thin, fast front sheet climbs through the slower curl behind it.
    vec2 wisps = vec2(uv.x * 17.0, h * 5.2 - t * 1.42) + vec2(3.0 * draft + 1.4 * ripple, fringe);
    float threads = mix(noise(wisps), 0.5, smoothstep(0.22, 0.70, length(fwidth(wisps))));
    float heat = plume - rolled.y + 0.40 * (ripple - 0.5) + 0.25 * (fringe - 0.5) + 0.29 * (threads - 0.5);
    float aa = clamp(fwidth(heat), 0.009, 0.09);
    float flame = smoothstep(-0.055 - aa, 0.12 + aa, heat);
    float core = clamp(1.31 * heat + 0.31 * (threads - 0.5) + 0.22 * (ripple + fringe - 1.0), 0.0, 1.0);
    vec3 fuel = emissiveTint(tint);
    vec3 deep = fuel * fuel * fuel;
    vec3 gold = 1.0 - pow(1.0 - fuel, vec3(3.2));
    vec3 hot = mix(gold, vec3(1.0), 0.44);
    vec3 gas = mix(deep * 0.52, fuel, smoothstep(0.0, 0.38, core));
    gas = mix(gas, gold, smoothstep(0.19, 0.78, core));
    gas = mix(gas, hot, smoothstep(0.69, 1.0, core) * (0.38 + 0.62 * threads));
    gas *= 0.68 + 0.32 * smoothstep(0.08, 0.76, 0.61 * threads + 0.39 * fringe);

    // Flat-lying charcoal along the hem interrupts the brightest part of the fire.
    float clinker = noise(vec2(uv.x * 28.0, h * 31.0) + 3.5 * noise(uv * vec2(8.0, 11.0)));
    float bed = 1.0 - smoothstep(0.025, 0.13, h + 0.044 * sin(uv.x * 16.0));
    float crust = bed * smoothstep(0.38, 0.62, clinker);
    float embers = bed * exp(-30.0 * abs(clinker - 0.53)) * (0.24 + 0.50 * ripple);
    vec2 ash = vec2(uv.x * 11.0 + 0.52 * sin(9.0 * h - t), h * 8.0 - t * 1.6);
    vec2 cell = floor(ash), seed = hash22(cell), chip = fract(ash) - mix(vec2(0.26), vec2(0.74), seed);
    chip.x += chip.y * (seed.x - 0.5) * 0.70;
    float radius = length(chip * vec2(1.22, 0.82));
    float footprint = length(fwidth(ash));
    float chipAA = clamp(footprint, 0.012, 0.14);
    float spark = (1.0 - smoothstep(0.06 - chipAA, 0.075 + chipAA, radius)) * smoothstep(0.59, 0.91, seed.y);
    spark *= smoothstep(0.12, 0.40, h) * (1.0 - smoothstep(0.73, 0.96, h)) * (1.0 - smoothstep(0.13, 0.36, footprint));

    // A shallow stitched yoke and a turned hem give the cloth a construction of its own.
    float side = min(uv.x, 1.0 - uv.x);
    float selvage = smoothstep(0.008, 0.036, side) * smoothstep(0.0, 0.019, h);
    float yoke = uv.y - (0.047 + 0.13 * side);
    float thread = uv.x * 212.0;
    float stitch = stroke(yoke, 0.0026) * (0.67 + 0.33 * cos(thread) * (1.0 - smoothstep(1.1, 3.1, fwidth(thread))));
    float clasp = abs(uv.x - 0.5) + 1.32 * abs(yoke + 0.003);
    float rivet = stroke(clasp - 0.025, 0.003) + 0.7 * (1.0 - smoothstep(0.006, 0.013, clasp));
    float skyward = smoothstep(-0.015, 0.055, yoke);
    Mat m = mat(mix(vec3(0.051, 0.046, 0.054), vec3(0.025, 0.019, 0.026), skyward));
    float yarn = (side + 1.7 * uv.y) * 420.0;
    m.albedo *= 1.0 + 0.11 * cos(yarn) * (1.0 - smoothstep(1.0, 3.0, fwidth(yarn)));
    m.albedo += fuel * (0.14 * stitch + 0.06 * crust);
    float smoke = (0.27 + 0.73 * ripple) * exp(-5.0 * abs(heat));
    vec3 soot = mix(vec3(0.056, 0.052, 0.064), fuel * 0.22, smoke);
    m.glow = (gas * flame * (1.0 - 0.94 * crust) + fuel * embers + soot * smoke + gold * spark) * selvage * skyward
           + fuel * (0.21 * stitch) + gold * (0.48 * rivet);
    m.env = vec3(0.017); m.spec = vec3(0.12); m.gloss = 25.0;
    return m;
}

// The cape is the wing leaf laid flat: the style's membrane fills it, centred so its feature (spiral, moon) sits
// between the shoulders, inside a trim in the wings' bone finish. The thin side and bottom edges are all trim.
Mat cape(int style, vec2 uv, vec3 tint, float t, float ndv) {
    vec2 px = uv * vec2(64.0, 32.0);
    bool outside = px.x >= 1.0 && px.x <= 11.0, inside = px.x >= 12.0 && px.x <= 22.0;
    if (px.y < 1.0 || !(outside || inside)) {
        // Cape edge faces are matte black, not a solid luminous bar.
        if (style == S_FIRE) return mat(vec3(0.042, 0.036, 0.043));
        if (style == S_GALAXY) return mat(vec3(0.016, 0.008, 0.030));
        if (style == S_BLOODMOON || style == S_DARKNESS) return mat(vec3(0.002, 0.002, 0.003));
        return bone(style, vec2(px.x / 12.0, 0.95), tint, t, ndv);
    }
    float u = outside ? (11.0 - px.x) / 10.0 : (px.x - 12.0) / 10.0;
    float v = (px.y - 1.0) / 16.0;
    if (style == S_FIRE) return fireCape(vec2(u, v), tint, t);
    // The vanilla cape's outward face runs its horizontal UV opposite the flat artwork.
    if (selectedSet(style)) return selectedCape(style, vec2(1.0 - u, v), t);
    // Distance to the nearest edge in cape pixels; the trim is a pixel wide.
    float side = min(u, 1.0 - u) * 10.0, end = min(v, 1.0 - v) * 16.0;
    float d = min(side, end);
    float trim = 0.85;
    if (style == S_GALAXY) {
        // Deep cosmic nebula tapestry inside a crisp double glowing violet frame, with no specular glare washout.
        vec3 hue = emissiveTint(tint);
        float cf = colourfulness(hue);
        vec3 magenta = mix(hue, emissiveTint(clamp(hueShift(hue, 0.12), 0.0, 1.0)), 0.78 * cf);
        vec3 indigo = mix(hue, emissiveTint(clamp(hueShift(hue, -0.09), 0.0, 1.0)), 0.65 * cf);
        vec3 lilac = mix(hue, vec3(0.95, 0.84, 1.0), 0.50);
        if (d < 0.72) {
            float outerLine = stroke(d - 0.14, 0.065);
            float innerLine = stroke(d - 0.58, 0.055);
            Mat edge = mat(mix(vec3(0.012), vec3(0.020, 0.007, 0.040), cf));
            edge.spec = vec3(0.02);
            edge.glow = mix(hue, lilac, 0.35) * outerLine * 0.95 + magenta * innerLine * 0.85;
            return edge;
        }
        // Square cape coordinates: u across 0..1, v down 0..1.6.
        vec2 q = vec2(u, v * 1.6);
        vec3 space = galaxySpace(q, vec2(0.50, 0.48), 0.42, hue, t);
        // Sweeping diagonal nebula ribbon descending from the spiral toward the lower right/left pockets.
        float riverAxis = (q.x - 0.50) - 0.19 * sin((q.y - 0.46) * 3.6);
        float riverNoise = fbm(q * 3.2 + vec2(t * 0.01, -t * 0.008));
        float ribbon = exp(-pow((riverAxis + (riverNoise - 0.5) * 0.28) * 3.8, 2.0)) * smoothstep(0.32, 0.85, q.y) * smoothstep(0.32, 0.82, riverNoise);
        float lowerPuff = smoothstep(0.45, 0.92, fbm(q * 4.4 + vec2(3.1, -t * 0.012))) * smoothstep(0.75, 1.45, q.y);
        float fineStars = starField(q * 24.0, 0.18, t) * 1.15 + starField(q * 11.5 + 4.3, 0.09, t) * 1.65;
        vec3 col = space + mix(hue, magenta, 0.65) * ribbon * 0.72 + indigo * lowerPuff * 0.36 + vec3(0.98, 0.95, 1.0) * fineStars;
        Mat m = mat(col * 0.14);
        m.env = vec3(0.0);
        m.spec = vec3(0.025);
        m.gloss = 40.0;
        m.glow = col * 0.96;
        return m;
    }
    if (d < trim) {
        if (style == S_BLOODMOON || style == S_DARKNESS) {
            // Matte volcanic-black frame with a single razor-thin filigree bevel.
            float line = style == S_BLOODMOON ? stroke(d - 0.24, 0.038) : (stroke(d - 0.10, 0.045) + 0.6 * stroke(d - 0.76, 0.035));
            Mat edge = mat(vec3(0.004, 0.002, 0.003));
            vec3 accent = style == S_BLOODMOON ? vec3(0.78, 0.024, 0.038) : vec3(0.46, 0.50, 0.58);
            edge.glow = accent * line * (style == S_BLOODMOON ? 0.92 : 0.65);
            return edge;
        }
        return bone(style, vec2(side < end ? v * 1.6 : u, d / trim * 2.0 - 1.0), tint, t, ndv);
    }
    vec2 p = vec2(0.6 + (u - 0.5) * 0.7, 0.17 + (v - 0.28) * 1.12);
    if (style == S_DIAMOND || style == S_SILVER || style == S_BLOODMOON || style == S_DARKNESS) {
        // A flat cape catches much more direct light than the tilted wing membranes. Use its own
        // restrained highlights so crystalline facets and dark veining remain legible in the GUI and world.
        vec2 q = vec2(u * 4.2, v * 5.5);
        vec2 warped = q + (vec2(fbm(q * 0.7 + 1.7), fbm(q * 0.7 + 8.1)) - 0.5) * 0.9;
        vec3 cell = voronoi(warped);
        float web = stroke(cell.x, 0.018);
        float detail = stroke(crackDistance(vec2(u * 2.2, v * 3.2) + 3.0, 0.0), 0.004);
        float pulse = 0.90 + 0.10 * sin(t * 1.2 + u * 5.0 + v * 3.0);
        Mat m;
        if (style == S_DIAMOND) {
            vec3 ice = mix(vec3(0.10, 0.30, 0.58), vec3(0.36, 0.65, 0.88), cell.y);
            m = mat(ice * 0.52); m.env = ice * 0.16; m.spec = vec3(0.15, 0.19, 0.23); m.gloss = 70.0;
            m.glow = ice * 0.24 + vec3(0.56, 0.82, 1.0) * (web * 0.40 + detail * 0.14) * pulse;
        } else if (style == S_SILVER) {
            vec3 silver = mix(vec3(0.22, 0.24, 0.34), vec3(0.57, 0.60, 0.73), cell.y);
            m = mat(silver * 0.55); m.env = silver * 0.16; m.spec = vec3(0.20); m.gloss = 65.0;
            m.glow = silver * 0.18 + vec3(0.78, 0.82, 0.98) * (web * 0.48 + detail * 0.17) * pulse;
        } else if (style == S_BLOODMOON) {
            // Gothic Blood Moon tapestry: an eclipsed crimson moon smoldering behind dark storm clouds,
            // framed by rich dark-crimson storm mist and organic arterial roots rising from the lower hem.
            vec2 sq = vec2(u, v * 1.6);
            vec2 moonPos = sq - vec2(0.50, 0.62);
            float mr = length(moonPos);
            float radius = 0.205;
            float beat = heartbeat(t * 0.78, mr * 0.85);
            float mist = fbm(sq * 2.8 + vec2(t * 0.012, -t * 0.007));
            float wisp = fbm(sq * 5.2 + vec2(mist * 1.4, -t * 0.005));
            float cloud = smoothstep(0.32, 0.82, mist * 0.65 + wisp * 0.45);
            float lowerMist = smoothstep(0.52, 1.0, v) * smoothstep(0.28, 0.78, wisp);
            // Organic branching arterial roots creeping upward from the lower hem toward the moon.
            float trunk1 = stroke(crackDistance(vec2(u * 3.0, v * 4.2) + vec2(5.4, 2.2), 0.0), 0.010);
            float trunk2 = stroke(crackDistance(vec2(u * 5.2, v * 6.8) + vec2(1.7, 8.3), 0.0), 0.0065) * 0.65;
            float vessels = clamp(trunk1 + trunk2 + web * 0.24, 0.0, 1.0);
            vessels *= smoothstep(0.26, 0.78, v) * (1.0 - (1.0 - smoothstep(radius * 0.95, radius * 1.35, mr)) * 0.75);
            // Lunar disc: shadowed from upper-left by an eclipse umbra, revealing cratered crimson maria
            // and a blazing ruby-ember crescent corona along the lower-right limb.
            float disc = 1.0 - smoothstep(radius - 0.005, radius + 0.005, mr);
            float maria = fbm(moonPos * 14.0 + 3.7);
            float umbra = 1.0 - smoothstep(radius * 0.82, radius * 1.06, length(moonPos + vec2(0.058, 0.050)));
            float limb = smoothstep(radius * 0.64, radius, mr) * disc;
            float corona = exp(-abs(mr - radius) * 28.0) * (0.45 + 0.55 * (1.0 - umbra * 0.75));
            float halo = exp(-max(mr - radius, 0.0) * 6.2) * 0.44;
            vec3 clothCol = mix(vec3(0.018, 0.002, 0.005), vec3(0.14, 0.008, 0.018), cloud * 0.88);
            clothCol += vec3(0.12, 0.006, 0.014) * lowerMist;
            vec3 moonFace = mix(vec3(0.24, 0.008, 0.016), vec3(0.58, 0.026, 0.038), smoothstep(0.28, 0.78, maria));
            moonFace = mix(moonFace, vec3(0.045, 0.003, 0.007), umbra * 0.76);
            vec3 surface = mix(clothCol, moonFace, disc);
            vec3 crimsonGlow = vec3(0.86, 0.022, 0.038);
            vec3 ember = vec3(1.0, 0.24, 0.12);
            m = mat(surface * 0.75);
            m.env = vec3(0.02, 0.003, 0.005);
            m.spec = vec3(0.14, 0.04, 0.04);
            m.gloss = 42.0;
            m.glow = clothCol * 0.52 + moonFace * disc * (0.72 + 0.24 * beat)
                   + crimsonGlow * (halo * (0.65 + 0.35 * beat) + corona * (0.88 + 0.52 * beat) + vessels * (0.48 + 1.15 * beat) + lowerMist * 0.22)
                   + ember * (limb * (1.0 - umbra * 0.85) * 0.82 + corona * (1.0 - umbra * 0.8) * 0.50 * (0.6 + 0.4 * beat));
        } else {
            // Void, stars sinking into the middle of it, and black smoke curling along the hem.
            vec2 hole = vec2(u - 0.5, v * 1.35 - 0.42);
            float away = length(hole) + 1e-3;
            float falling = starField(vec2(log(away) * 7.0 + t * 0.22, atan(hole.y, hole.x) * 5.0 + log(away) * 2.0), 0.3, t) * smoothstep(0.03, 0.18, away);
            float smoke = fbm(vec2(u * 5.0, v * 3.0 - t * 0.12));
            float hem = smoothstep(0.62, 1.0, v + (smoke - 0.5) * 0.42);
            m = mat(vec3(0.0006));
            m.glow = vec3(0.72, 0.78, 1.0) * falling * 0.82 + vec3(0.10, 0.11, 0.16) * hem * smoke * 0.45;
        }
        return m;
    }
    if (style == S_AURORA || style == S_SAKURA || style == S_NEON) {
        // These capes are pictures: a whole scene painted in light across the cloth.
        vec3 hue = emissiveTint(tint);
        vec3 scene = style == S_AURORA ? auroraScene(u, v, t) : style == S_SAKURA ? sakuraScene(u, v, t) : neonScene(u, v, hue, neonSecond(hue), t);
        float own = style == S_SAKURA ? 0.5 : 1.0;
        Mat m = mat(scene * (style == S_SAKURA ? 0.5 : 0.12));
        m.env = vec3(0.04);
        m.spec = vec3(style == S_SAKURA ? 0.12 : 0.5);
        m.gloss = 50.0;
        m.glow = scene * own;
        return m;
    }
    return membrane(style, p, clamp((d - trim) / 3.5, 0.0, 1.0), tint, t, ndv);
}

// One feather on a ribbon: u from quill to tip, v across. The outline, barbs and shaft are drawn here.
Mat feather(vec2 uv, float shade, float t, float ndv) {
    float u = uv.x, v = uv.y, side = abs(v);
    float tip = sqrt(max(1.0 - pow(max(u - 0.72, 0.0) / 0.28, 2.0), 0.0));
    float notch = (0.5 + 0.5 * sin(u * 70.0 + sign(v) * 2.0)) * smoothstep(0.5, 0.95, u) * 0.1;
    if (side > tip - notch) discard;
    float shaft = exp(-v * v * 620.0) * (1.0 - u * 0.5);
    float barbs = 0.5 + 0.5 * sin(u * 120.0 - side * 34.0);
    // Barbs finer than a pixel fade out instead of shimmering.
    barbs = mix(0.5, barbs, 1.0 - smoothstep(0.1, 0.5, fwidth(u * 120.0)));
    vec3 white = vec3(0.96, 0.94, 1.0), lilac = vec3(0.72, 0.62, 0.98);
    vec3 base = mix(white, lilac, smoothstep(0.45, 1.0, u) * 0.42);
    // Each feather is shadowed where the row above overlaps its quill, rounds off toward its edges and
    // brightens along the shaft, so rows read as layered plumage instead of one white sheet.
    float tuck = mix(0.42, 1.0, smoothstep(0.0, 0.42, u));
    base *= tuck * (1.0 - 0.34 * side * side) * (0.88 + 0.12 * barbs) + shaft * 0.08;
    base = mix(base, base * vec3(0.8, 0.8, 1.0), (1.0 - tuck) * 0.6);
    Mat m = mat(base * shade * 0.8);
    m.env = vec3(0.05, 0.05, 0.07);
    m.spec = vec3(0.3, 0.28, 0.36);
    m.gloss = 30.0;
    // Backlit translucence at the feather's edge and tip, as the reference glows against the night.
    float rim = pow(1.0 - ndv, 2.2);
    m.glow = base * 0.2 + lilac * (rim * 0.3 + smoothstep(0.6, 1.0, u) * 0.14) + vec3(1.0, 0.97, 1.0) * shaft * 0.1;
    return m;
}

void main() {
    int style = material.x, part = material.y;
    float t = GameTime * 1200.0;
    vec3 tint = vertexColor.rgb;
    vec3 n = normalize(vertexNormal);
    // Toward the eye; in GUI previews (orthographic) the position says nothing about it.
    vec3 v = dot(orthoView, orthoView) > 0.5 ? orthoView : normalize(-vertexPosition);
    if (dot(n, v) < 0.0) n = -n;
    float ndv = max(dot(n, v), 0.0);

    Mat m;
    if (part == P_MEMBRANE) m = membrane(style, texCoord0, vertexColor.a, tint, t, ndv);
    else if (part == P_BONE) m = bone(style, texCoord0, tint, t, ndv);
    else if (part == P_GEM) m = gem(style, texCoord0, vertexColor.a, tint, t, ndv);
    else if (part == P_CAPE) m = cape(style, texCoord0, tint, t, ndv);
    else if (part == P_HAT) m = hat(style, texCoord0, vertexColor.a, tint, t, ndv);
    else if (part == P_FEATHER) m = feather(texCoord0, vertexColor.a, t, ndv);
    else m = cloth(style, texCoord0.x, texCoord0.y, part == P_TAIL, tint, t);

    // A broad cloth fold crosses the studio light all at once. Keep its highlights below the woven artwork.
    if (part == P_CAPE) {
        m.spec *= 0.28;
        m.env *= 0.80;
    }

    // Darkness reflects nothing at all: its thin lines are emissive, not scene light caught on a surface.
    if (part != P_HAT && style == S_DARKNESS) {
        m.albedo *= 0.35;
        m.env = vec3(0.0);
        m.spec = vec3(0.0);
        m.mirror = vec3(0.0);
    }

    if (m.bumpAmount > 0.0) n = bump(n, m.height, m.bumpAmount * 40.0);
    // Vanilla's two scene lights, plus a soft hemispherical "sky" reflected by metals.
    float l0 = max(dot(lightDir0, n), 0.0), l1 = max(dot(lightDir1, n), 0.0);
    float diffuse = min(1.0, (l0 + l1) * 0.6 + 0.4);
    float highlight = pow(max(dot(n, normalize(lightDir0 + v)), 0.0), m.gloss)
                    + 0.6 * pow(max(dot(n, normalize(lightDir1 + v)), 0.0), m.gloss);
    vec3 r = reflect(-v, n);
    vec3 sky = mix(vec3(0.16, 0.15, 0.2), vec3(1.0, 0.97, 0.94), smoothstep(-0.35, 0.75, r.y));
    float fresnel = pow(1.0 - ndv, 4.0);
    // Cosmetics are a little magical: they never fall to pitch black at night.
    vec3 world = max(lightMapColor.rgb, vec3(0.3));
    vec3 color = (m.albedo * diffuse + m.env * sky * (0.75 + fresnel) + m.spec * highlight + m.mirror * studio(r) * (0.85 + 0.5 * fresnel)) * world + m.glow;
    // Sampler0 holds selected-set cape artwork. The previous white texture multiplied by exactly one;
    // other materials are procedural and must not inherit the atlas's centre pixel as an unwanted tint.
    // Compress bright reflections together. Clamping channels independently bleaches metal and gems flat white.
    float peak = max(color.r,max(color.g,color.b));
    if (peak > 0.78) color *= (0.78 + 0.22*(1.0-exp(-(peak-0.78)/0.22)))/peak;
    vec4 result = vec4(color, 1.0) * ColorModulator;
    fragColor = apply_fog(result, sphericalVertexDistance, cylindricalVertexDistance,
                          FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
