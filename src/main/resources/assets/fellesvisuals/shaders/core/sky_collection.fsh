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

// A single filtered lookup per feather or cape pixel. Numbering follows SkyCollection.
const vec2 focus[18]=vec2[18](
    vec2(0.7300, 0.7556),
    vec2(0.5200, 0.4556),
    vec2(0.7300, 0.7556),
    vec2(0.5675, 0.5400),
    vec2(0.5225, 0.8081),
    vec2(0.6750, 0.3900),
    vec2(0.5000, 0.6000),
    vec2(0.7300, 0.7538),
    vec2(0.7300, 0.7556),
    vec2(0.7750, 0.5250),
    vec2(0.7300, 0.5475),
    vec2(0.4975, 0.4069),
    vec2(0.7175, 0.4537),
    vec2(0.7300, 0.7556),
    vec2(0.7300, 0.7556),
    vec2(0.7300, 0.7556),
    vec2(0.5000, 0.7219),
    vec2(0.7125, 0.6150)
);

vec3 scene(int look, vec2 uv) {
    int tile=look<18 ? look : (look<20 ? 3 : look-15);
    vec2 inset=vec2(.0020,.0025);
    vec2 packedUV=(vec2(tile%6,tile/6)+clamp(uv,inset,1.0-inset))/vec2(6,3);
    vec3 rgb=texture(Sampler0,packedUV).rgb;
    if(look==18) return mix(rgb,rgb.bgr,smoothstep(.0,.19,rgb.r-rgb.b));
    if(look==19) return vec3(max(rgb.r,rgb.b*.94),rgb.g*.57+rgb.g*rgb.g*rgb.g*.43,rgb.b*.61);
    if(look>19) return vec3(rgb.r*.94,rgb.g*.48+.4*rgb.g*rgb.g*rgb.g,rgb.b*.70+rgb.r*.31);
    return rgb;
}

float line(float dist,float width,float aa) { return 1.0-smoothstep(width-aa,width+aa,abs(dist)); }

mat2 rot2(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, -s, s, c);
}

float segDist(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a, ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0);
    return length(pa - ba * h);
}

float glowLine(float dist, float w, float aa, float halo) {
    float core = 1.0 - smoothstep(w - aa, w + aa, abs(dist));
    return core + halo * exp(-abs(dist) / max(w * 4.8, 0.004));
}

float glowDot(vec2 p, float r, float spread) {
    float d = length(p);
    return (1.0 - smoothstep(r * 0.45, r * 1.15, d)) + 0.52 * exp(-(d * d) / max(spread * spread, 1e-5));
}

float capeHash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float capeNoise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(capeHash(i), capeHash(i + vec2(1.0, 0.0)), f.x),
               mix(capeHash(i + vec2(0.0, 1.0)), capeHash(i + vec2(1.0, 1.0)), f.x), f.y);
}

float capeFbm(vec2 p) {
    float v = 0.0, a = 0.52;
    mat2 m = mat2(0.80, -0.60, 0.60, 0.80);
    for (int i = 0; i < 4; i++) {
        v += a * capeNoise(p);
        p = m * p * 2.07 + vec2(3.1, 7.4);
        a *= 0.48;
    }
    return v;
}

// Smooth tapered line segment (radius tapers from w0 at a to w1 at b, crisp core + luminous halo).
float segTaper(vec2 p, vec2 a, vec2 b, float w0, float w1, float aa, float halo) {
    vec2 pa = p - a, ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0);
    float d = length(pa - ba * h);
    float w = mix(w0, w1, h);
    float core = 1.0 - smoothstep(w - aa, w + aa, d);
    return core + halo * exp(-d / max(w * 4.5, 0.005));
}

// Organic jagged lightning bolt between a and b with secondary side-spark taper.
float boltSeg(vec2 p, vec2 a, vec2 b, float seed, float w, float aa, float time) {
    vec2 ab = b - a;
    float len = max(length(ab), 1e-4);
    vec2 dir = ab / len, nrm = vec2(-dir.y, dir.x);
    float t = clamp(dot(p - a, dir) / len, 0.0, 1.0);
    float env = sin(t * 3.14159);
    float jag = (capeNoise(vec2(t * 7.5 + seed * 3.7, time * 0.65)) - 0.5) * 0.14
              + (capeNoise(vec2(t * 17.0 - seed * 2.3, time * 1.15)) - 0.5) * 0.055;
    vec2 on = a + ab * t + nrm * jag * env;
    float d = length(p - on);
    float core = 1.0 - smoothstep(w * (0.65 + 0.55 * env) - aa, w * (0.65 + 0.55 * env) + aa, d);
    return core * (0.25 + 0.75 * env) + 0.42 * exp(-d / 0.022) * env;
}

// Distance to nearest cell crack edge (organic volcanic/crystal Voronoi fractures, zero chain-link grid!).
float voronoiEdge(vec2 p) {
    vec2 n = floor(p), f = fract(p);
    float d1 = 8.0, d2 = 8.0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 g = vec2(float(i), float(j));
            vec2 o = vec2(capeHash(n + g), capeHash(n + g + vec2(17.1, 31.7)));
            vec2 r = g + (0.16 + 0.68 * o) - f;
            float d = dot(r, r);
            if (d < d1) { d2 = d1; d1 = d; }
            else if (d < d2) { d2 = d; }
        }
    }
    return sqrt(d2) - sqrt(d1);
}

float capeStars(vec2 c, float seed, float time) {
    float s = 0.0;
    for (int i = 0; i < 20; i++) {
        float fi = float(i) + seed * 7.3;
        vec2 sp = vec2(capeHash(vec2(fi, 1.7)) * 0.82 - 0.41, capeHash(vec2(fi, 9.1)) * 1.36 - 0.68);
        float tw = 0.55 + 0.45 * sin(time * (1.2 + capeHash(vec2(fi, 4.3)) * 1.8) + fi * 3.1);
        float sz = mix(0.005, 0.013, pow(max(capeHash(vec2(fi, 5.5)), 1e-4), 2.8));
        vec2 q = abs(c - sp);
        float crossStar = exp(-(q.x * 2.1 + q.y * 0.48) / max(sz * 0.8, 0.003))
                        + exp(-(q.y * 2.1 + q.x * 0.48) / max(sz * 0.8, 0.003));
        float dotCore = exp(-dot(q, q) / max(sz * sz * 0.55, 1e-6));
        s += (dotCore * 0.85 + crossStar * 0.14) * tw;
    }
    return min(s, 1.6);
}

void capePalette(int look, out vec3 pri, out vec3 sec, out vec3 acc, out vec3 bgDeep) {
    if (look == 0)       { pri = vec3(0.24, 1.00, 0.58); sec = vec3(0.08, 0.62, 0.48); acc = vec3(0.96, 0.90, 0.60); bgDeep = vec3(0.012, 0.048, 0.036); }
    else if (look == 13) { pri = vec3(1.00, 0.48, 0.16); sec = vec3(0.72, 0.14, 0.16); acc = vec3(1.00, 0.86, 0.52); bgDeep = vec3(0.050, 0.016, 0.012); }
    else if (look == 14) { pri = vec3(0.28, 0.98, 0.94); sec = vec3(0.10, 0.56, 0.70); acc = vec3(0.84, 1.00, 0.96); bgDeep = vec3(0.009, 0.042, 0.056); }
    else if (look == 15) { pri = vec3(1.00, 0.84, 0.36); sec = vec3(0.68, 0.44, 0.16); acc = vec3(1.00, 0.97, 0.80); bgDeep = vec3(0.044, 0.030, 0.012); }
    else if (look == 1)  { pri = vec3(0.22, 0.84, 1.00); sec = vec3(0.16, 0.38, 0.96); acc = vec3(0.86, 0.98, 1.00); bgDeep = vec3(0.009, 0.026, 0.058); }
    else if (look == 2)  { pri = vec3(0.36, 0.90, 1.00); sec = vec3(0.68, 0.40, 1.00); acc = vec3(0.95, 0.94, 1.00); bgDeep = vec3(0.014, 0.016, 0.048); }
    else if (look == 3)  { pri = vec3(1.00, 0.74, 0.32); sec = vec3(0.48, 0.38, 0.96); acc = vec3(1.00, 0.95, 0.76); bgDeep = vec3(0.016, 0.012, 0.028); }
    else if (look == 18) { pri = vec3(0.28, 0.92, 1.00); sec = vec3(0.56, 0.34, 1.00); acc = vec3(0.90, 0.98, 1.00); bgDeep = vec3(0.012, 0.016, 0.042); }
    else if (look == 19) { pri = vec3(1.00, 0.28, 0.24); sec = vec3(0.50, 0.14, 0.46); acc = vec3(1.00, 0.84, 0.52); bgDeep = vec3(0.038, 0.009, 0.018); }
    else if (look == 4)  { pri = vec3(0.52, 0.94, 1.00); sec = vec3(0.28, 0.52, 0.98); acc = vec3(0.96, 1.00, 1.00); bgDeep = vec3(0.014, 0.034, 0.070); }
    else if (look == 5)  { pri = vec3(1.00, 0.50, 0.12); sec = vec3(0.88, 0.14, 0.14); acc = vec3(1.00, 0.92, 0.48); bgDeep = vec3(0.048, 0.012, 0.010); }
    else if (look == 20) { pri = vec3(1.00, 0.20, 0.48); sec = vec3(0.58, 0.08, 0.44); acc = vec3(1.00, 0.80, 0.52); bgDeep = vec3(0.044, 0.009, 0.026); }
    else if (look == 6)  { pri = vec3(1.00, 0.30, 0.16); sec = vec3(0.58, 0.08, 0.18); acc = vec3(1.00, 0.84, 0.42); bgDeep = vec3(0.038, 0.009, 0.010); }
    else if (look == 7)  { pri = vec3(0.32, 1.00, 0.96); sec = vec3(0.94, 0.38, 1.00); acc = vec3(1.00, 0.96, 0.72); bgDeep = vec3(0.016, 0.016, 0.046); }
    else if (look == 8)  { pri = vec3(1.00, 0.68, 0.20); sec = vec3(0.76, 0.26, 0.08); acc = vec3(1.00, 0.94, 0.68); bgDeep = vec3(0.046, 0.020, 0.009); }
    else if (look == 10) { pri = vec3(0.78, 0.48, 1.00); sec = vec3(0.36, 0.20, 0.92); acc = vec3(0.96, 0.84, 1.00); bgDeep = vec3(0.022, 0.010, 0.048); }
    else if (look == 11) { pri = vec3(0.88, 0.36, 1.00); sec = vec3(0.42, 0.22, 0.88); acc = vec3(1.00, 0.86, 1.00); bgDeep = vec3(0.026, 0.010, 0.046); }
    else if (look == 12) { pri = vec3(1.00, 0.78, 0.32); sec = vec3(0.86, 0.42, 0.16); acc = vec3(1.00, 0.97, 0.80); bgDeep = vec3(0.044, 0.022, 0.010); }
    else                 { pri = vec3(0.76, 0.46, 1.00); sec = vec3(0.44, 0.30, 0.88); acc = vec3(0.98, 0.92, 1.00); bgDeep = vec3(0.022, 0.011, 0.044); }
}

// 3D occluded ringed planet emblem (back ring behind sphere, shaded orb with sunlit limb, front ring across face).
vec3 ringPlanetCrest(vec2 c, vec2 center, float rad, float tilt, float aa, vec3 pri, vec3 sec, vec3 acc, float time) {
    vec2 q = c - center;
    float r = length(q);
    vec2 rp = rot2(tilt) * q;
    float re = length(vec2(rp.x, rp.y * 3.05));
    float ringBand = (1.0 - smoothstep(rad * 1.48, rad * 1.62, re)) * smoothstep(rad * 1.18, rad * 1.28, re);
    float ringLine = glowLine(re - rad * 1.42, 0.010, aa, 0.35) + 0.65 * glowLine(re - rad * 1.88, 0.006, aa, 0.22);
    float gap = 1.0 - 0.55 * exp(-((re - rad * 1.64) * (re - rad * 1.64)) / 0.0016);
    float ringMask = clamp((ringBand * 0.62 + ringLine * 0.72) * gap, 0.0, 1.5)
                   * smoothstep(rad * 1.05, rad * 1.18, re) * (1.0 - smoothstep(rad * 2.02, rad * 2.25, re));
    float isFront = smoothstep(-0.01, 0.02, rp.y);
    float orb = 1.0 - smoothstep(rad - aa, rad + aa, r);
    vec2 bq = rot2(tilt * 0.8) * (q / max(rad, 1e-4));
    float band = 0.5 + 0.5 * sin(bq.y * 10.5 + 2.2 * capeNoise(bq * 2.6 + vec2(time * 0.05, 0.0)));
    float shade = clamp(0.28 + 0.72 * smoothstep(-0.9, 0.85, -bq.y * 0.75 - bq.x * 0.45), 0.14, 1.0);
    vec3 orbCol = mix(sec * 0.42, pri * 1.12, shade * (0.55 + 0.45 * band));
    float rim = exp(-abs(r - rad) / 0.016) * (0.45 + 0.55 * clamp(-q.y / max(rad, 1e-4), 0.0, 1.0));
    vec3 ringCol = mix(sec, acc, smoothstep(rad * 1.25, rad * 1.95, re) * 0.65 + 0.25);
    vec3 outCol = ringCol * ringMask * (1.0 - isFront) * 0.90;
    outCol = mix(outCol, orbCol, orb);
    outCol += mix(pri, acc, 0.62) * rim * 0.82;
    outCol += ringCol * ringMask * isFront * (0.78 + 0.22 * orb);
    outCol += pri * exp(-r * r * 12.0) * 0.22;
    return outCol;
}

// 3D black-hole singularity emblem (dark void core, blazing tilted accretion disc, silky relativistic polar flare).
vec3 singularityCrest(vec2 c, float tilt, float aa, vec3 pri, vec3 sec, vec3 acc, float time, bool dopplerLeft) {
    vec2 q = rot2(tilt) * c;
    float r = length(c);
    float coreR = 0.148;
    float re = length(vec2(q.x, q.y * 3.35));
    float de = (re - 0.27) / 0.075;
    float disc = exp(-de * de) * smoothstep(0.11, 0.16, re);
    float discFine = glowLine(re - 0.245, 0.009, aa, 0.42) + 0.72 * glowLine(re - 0.34, 0.005, aa, 0.26);
    float swirlMod = 0.75 + 0.25 * sin(atan(q.y * 3.35, q.x) * 3.0 - time * 1.4);
    float doppler = dopplerLeft ? mix(0.62, 1.32, (1.0 - smoothstep(-0.35, 0.35, q.x))) : 1.0;
    vec3 ringCol = mix(sec, pri, (1.0 - smoothstep(0.19, 0.38, re))) * doppler * swirlMod;
    vec3 ringBright = mix(pri, acc, 0.70) * doppler;
    float isFront = smoothstep(-0.012, 0.015, q.y);
    float dp = (r - coreR * 1.03) / 0.012;
    float dh = (r - coreR * 1.18) / 0.042;
    float photon = exp(-dp * dp);
    float haloArc = exp(-dh * dh) * smoothstep(-0.1, 0.15, -q.y);
    float voidMask = 1.0 - smoothstep(coreR - aa, coreR + aa * 1.2, r);
    // Silky thin relativistic polar jet & soft cosmic dust aura.
    float jet = exp(-abs(q.x) / 0.007) * exp(-abs(q.y) / 0.48) * (1.0 - voidMask * 0.94);
    float jetHalo = exp(-abs(q.x) / 0.036) * exp(-abs(q.y) / 0.36) * 0.26;
    float aura = exp(-r * r * 5.2) * (0.65 + 0.35 * capeFbm(c * 5.2 + vec2(0.0, time * 0.04)));
    float orbit = glowLine(length(vec2(q.x * 1.05, q.y * 0.72)) - 0.36, 0.0035, aa, 0.14);
    vec3 col1 = sec * aura * 0.38 + ringCol * (disc * 0.98 + discFine * 0.80) * (1.0 - isFront);
    col1 += mix(sec, pri, 0.62) * haloArc * 0.92;
    col1 = mix(col1, vec3(0.005, 0.004, 0.010), voidMask);
    col1 += ringBright * photon * 1.18;
    col1 += mix(ringCol, ringBright, 0.54) * (disc * 0.94 + discFine * 0.75) * isFront;
    col1 += mix(pri, acc, 0.76) * (jet * 0.82 + jetHalo);
    col1 += sec * orbit * 0.48;
    return col1;
}

// Bespoke painterly obsidian-velvet & luminous embroidered crest capes for all 19 SkyCollection sets.
vec3 tapestry(int look, vec2 uv, vec3 jewel, float time) {
    vec2 pixel = uv * vec2(64.0, 32.0);
    vec2 p = vec2(pixel.x < 11.5 ? (pixel.x - 1.0) * 0.1 : (22.0 - pixel.x) * 0.1, (pixel.y - 1.0) * 0.0625);
    vec2 c = vec2(p.x - 0.5, (p.y - 0.5) * 1.60);
    vec2 seam = min(p, 1.0 - p) * vec2(1.0, 1.60);
    float d = min(seam.x, seam.y);
    float aa = clamp(max(fwidth(c.x), fwidth(c.y)) * 0.65, 0.0020, 0.018);
    if (d < 0.0) return vec3(0.012, 0.012, 0.020);

    vec3 pri, sec, acc, bgDeep;
    capePalette(look, pri, sec, acc, bgDeep);

    // Lush woven obsidian-velvet base with multi-octave warped cosmic silk nebula (zero flat black voids).
    float weave = 0.94 + 0.06 * sin(p.x * 165.0) * sin(p.y * 260.0);
    vec2 warp = vec2(capeFbm(c * 2.8 + vec2(float(look) * 1.7, 0.0)), capeFbm(c * 2.8 + vec2(5.2, float(look) * 0.9)));
    float neb = capeFbm(c * 3.6 + warp * 1.1 + vec2(time * 0.02, 0.0));
    float ridge = smoothstep(0.32, 0.84, neb);
    float centerGlow = exp(-dot(c * vec2(1.05, 0.72), c * vec2(1.05, 0.72)) * 2.8);
    vec3 col = bgDeep * weave * (0.78 + 0.65 * centerGlow);
    col += mix(sec * 0.55, pri * 0.85, ridge) * (0.14 + 0.30 * ridge) * (0.45 + 0.55 * centerGlow);
    col += mix(pri, acc, 0.45) * capeStars(c, float(look) + 1.0, time) * 0.38;

    float innerMask = smoothstep(0.042, 0.090, d);
    vec3 crest = vec3(0.0);
    float acx = abs(c.x);
    vec2 sc = vec2(acx, c.y);

    if (look == 0) {
        // VERDANT COURT: 3D emerald ringed planet + lush botanical vine canopy & lotus bloom base.
        float aur = smoothstep(0.35, 0.82, capeFbm(vec2(c.x * 3.8 + warp.x, c.y * 2.6 - 0.5)));
        crest += mix(sec, pri, 0.65) * aur * exp(-dot(c, c) * 3.6) * 0.42;
        crest += ringPlanetCrest(c, vec2(0.0, -0.02), 0.158, -0.32, aa, pri, sec, acc, time);
        // Symmetric sweeping botanical arches framing top and bottom (no empty floating circle!).
        float topVine = glowLine(acx - 0.04 - 0.27 * sin(smoothstep(-0.58, -0.14, c.y) * 1.57), 0.008, aa, 0.26)
                      * smoothstep(-0.62, -0.48, c.y) * (1.0 - smoothstep(-0.18, -0.08, c.y));
        float botVine = glowLine(acx - 0.04 - 0.22 * sin((1.0 - smoothstep(0.14, 0.56, c.y)) * 1.57), 0.008, aa, 0.26)
                      * smoothstep(0.10, 0.22, c.y) * (1.0 - smoothstep(0.54, 0.64, c.y));
        float leafT = segTaper(sc, vec2(0.0, -0.56), vec2(0.16, -0.42), 0.008, 0.002, aa, 0.22);
        float leafB = segTaper(sc, vec2(0.0, 0.58), vec2(0.14, 0.36), 0.010, 0.002, aa, 0.24)
                    + segTaper(sc, vec2(0.0, 0.58), vec2(0.24, 0.46), 0.007, 0.002, aa, 0.20);
        crest += mix(pri, acc, 0.36) * (topVine + botVine + leafT + leafB * 0.90);
        crest += acc * (glowDot(c - vec2(0.0, -0.52), 0.020, 0.048) + glowDot(c - vec2(0.0, 0.46), 0.018, 0.044));
    } else if (look == 13) {
        // CINDERFALL: Burning ringed ember planet + molten glowing ember plumes & tapered obsidian chevrons.
        float plume = smoothstep(0.38, 0.85, capeFbm(vec2(c.x * 4.5, c.y * 3.8 + time * 0.05) + warp * 0.9));
        crest += mix(sec, pri, plume) * plume * smoothstep(-0.1, 0.55, c.y) * (1.0 - smoothstep(0.45, 0.72, acx * 2.0)) * 0.58;
        crest += ringPlanetCrest(c, vec2(0.0, -0.09), 0.152, -0.28, aa, pri, sec, acc, time);
        float c1 = segTaper(sc, vec2(0.0, 0.18), vec2(0.29, 0.42), 0.014, 0.002, aa, 0.34);
        float c2 = segTaper(sc, vec2(0.0, 0.36), vec2(0.23, 0.56), 0.012, 0.002, aa, 0.28);
        float gem = glowLine(acx * 1.4 + abs(c.y - 0.52) - 0.09, 0.007, aa, 0.22);
        float crown = segTaper(sc, vec2(0.0, -0.54), vec2(0.20, -0.34), 0.011, 0.002, aa, 0.26);
        crest += mix(sec, pri, 0.76) * (c1 + c2 * 0.88 + crown * 0.92) + mix(pri, acc, 0.65) * gem;
    } else if (look == 14) {
        // SEAFOAM: Luminous turquoise ringed orb + flowing ocean aurora mist & tapered wave crests.
        float mist = smoothstep(0.30, 0.82, capeFbm(vec2(c.x * 3.5 + time * 0.02, c.y * 4.2 + warp.y)));
        crest += mix(sec, pri, 0.55) * mist * smoothstep(0.0, 0.35, c.y) * 0.44;
        crest += ringPlanetCrest(c, vec2(0.0, -0.14), 0.138, 0.26, aa, pri, sec, acc, time);
        float w1 = glowLine(c.y - 0.20 - 0.068 * sin(c.x * 11.5 - time * 0.9), 0.010, aa, 0.34) * (1.0 - smoothstep(0.32, 0.42, acx));
        float w2 = glowLine(c.y - 0.34 - 0.056 * cos(c.x * 10.5 + time * 0.8), 0.008, aa, 0.28) * (1.0 - smoothstep(0.30, 0.40, acx));
        float w3 = glowLine(c.y - 0.49 - 0.042 * sin(c.x * 13.5 - time * 0.85), 0.006, aa, 0.22) * (1.0 - smoothstep(0.26, 0.37, acx));
        float spire = segTaper(c, vec2(0.0, 0.06), vec2(0.0, 0.60), 0.009, 0.002, aa, 0.24);
        float fork = segTaper(sc, vec2(0.0, 0.24), vec2(0.11, 0.13), 0.008, 0.002, aa, 0.22);
        crest += mix(sec, pri, 0.78) * (w1 + w2 * 0.85 + w3 * 0.70) + mix(pri, acc, 0.62) * (spire + fork);
    } else if (look == 15) {
        // IMPERIAL: Royal golden ringed planet + sculpted filled golden crown & regal pillar sashes.
        float halo = exp(-dot(c - vec2(0.0, -0.02), c - vec2(0.0, -0.02)) * 5.0);
        crest += pri * halo * 0.28;
        crest += ringPlanetCrest(c, vec2(0.0, 0.04), 0.155, -0.24, aa, pri, sec, acc, time);
        // Solid tapered crown points with inner bevel & glowing pearl tips (no stick-M!).
        float band = 1.0 - smoothstep(0.022 - aa, 0.022 + aa, abs(c.y + 0.31));
        band *= 1.0 - smoothstep(0.21 - aa, 0.21 + aa, acx);
        float midPeak = max(0.0, 1.0 - acx / 0.095) * 0.22;
        float sidePeak = max(0.0, 1.0 - abs(acx - 0.19) / 0.075) * 0.16;
        float crownH = -0.32 - max(midPeak, sidePeak);
        float crownFill = (1.0 - smoothstep(-0.33, -0.31, c.y)) * smoothstep(crownH - aa, crownH + aa, c.y) * (1.0 - smoothstep(0.24, 0.26, acx));
        float crownCore = crownFill * (0.45 + 0.55 * smoothstep(-0.56, -0.32, c.y));
        float pearl = glowDot(c - vec2(0.0, -0.57), 0.022, 0.048) + glowDot(sc - vec2(0.19, -0.51), 0.014, 0.032);
        // Ornate lower sash & regal diamond spear.
        float sash = segTaper(sc, vec2(0.26, 0.26), vec2(0.26, 0.58), 0.010, 0.002, aa, 0.18)
                   + segTaper(sc, vec2(0.0, 0.34), vec2(0.19, 0.56), 0.011, 0.002, aa, 0.24);
        crest += mix(sec, pri, 0.72) * (band * 0.85 + sash) + mix(pri, acc, 0.52) * crownCore + acc * pearl;
    } else if (look == 1) {
        // TEMPEST: Swirling electric cyan maelstrom nebula + organic forked lightning tendrils (zero straight sticks!).
        float r = length(c), ang = atan(c.y, c.x);
        float swirlA = ang * 3.0 - log(max(r, 0.03)) * 4.8 + time * 1.1;
        float storm = capeFbm(vec2(cos(swirlA) * 1.8 + c.x * 3.0, sin(swirlA) * 1.8 + c.y * 3.0));
        float arms = pow(max(sin(swirlA) * 0.5 + 0.5, 1e-4), 3.0) * smoothstep(0.03, 0.14, r) * (1.0 - smoothstep(0.26, 0.56, r));
        float eye = glowDot(c, 0.048, 0.14);
        float b1 = boltSeg(c, vec2(0.06, -0.08), vec2(-0.32, -0.56), 1.3, 0.006, aa, time);
        float b2 = boltSeg(c, vec2(-0.04, 0.09), vec2(0.30, 0.56), 4.7, 0.006, aa, time);
        float b3 = boltSeg(c, vec2(0.08, 0.05), vec2(0.33, -0.44), 7.1, 0.0045, aa, time);
        float b4 = boltSeg(c, vec2(-0.08, -0.04), vec2(-0.31, 0.44), 9.4, 0.0045, aa, time);
        crest += mix(sec, pri, 0.70) * (arms * 1.25 + storm * exp(-r * r * 5.2) * 0.52);
        crest += mix(pri, acc, 0.65) * (b1 + b2 + (b3 + b4) * 0.75) + acc * eye;
    } else if (look == 2) {
        // MOONWAKE: Graceful crescent moon + soaring constellation arc over glowing cyan-violet star mist.
        float mist = smoothstep(0.32, 0.85, capeFbm(c * 3.8 + warp));
        vec3 grad = mix(pri, sec, clamp(p.y * 1.1 - 0.05, 0.0, 1.0));
        crest += grad * mist * exp(-dot(c, c) * 3.0) * 0.46;
        vec2 n0 = vec2(-0.24, -0.10), n1 = vec2(-0.06, 0.04), n2 = vec2(0.18, -0.04),
             n3 = vec2(0.28, 0.22), n4 = vec2(0.04, 0.28), n5 = vec2(-0.18, 0.36), n6 = vec2(0.0, 0.54);
        float threads = segTaper(c, n0, n1, 0.004, 0.004, aa, 0.18) + segTaper(c, n1, n2, 0.004, 0.004, aa, 0.18)
                      + segTaper(c, n2, n3, 0.004, 0.003, aa, 0.16) + segTaper(c, n1, n4, 0.004, 0.004, aa, 0.18)
                      + segTaper(c, n4, n5, 0.004, 0.003, aa, 0.16) + segTaper(c, n4, n6, 0.004, 0.003, aa, 0.16)
                      + segTaper(c, n3, n4, 0.003, 0.003, aa, 0.14);
        float nodes = glowDot(c - n0, 0.017, 0.038) + glowDot(c - n1, 0.025, 0.056) + glowDot(c - n2, 0.019, 0.042)
                    + glowDot(c - n3, 0.014, 0.032) + glowDot(c - n4, 0.022, 0.048) + glowDot(c - n5, 0.015, 0.034) + glowDot(c - n6, 0.020, 0.046);
        vec2 mc = c - vec2(0.0, -0.34);
        float moon = (1.0 - smoothstep(0.145 - aa, 0.145 + aa, length(mc)))
                   * smoothstep(0.118 - aa, 0.118 + aa, length(mc - vec2(0.068, -0.030)));
        float moonGlow = exp(-abs(length(mc) - 0.145) / 0.035) * 0.44;
        crest += grad * (threads * 0.72 + moonGlow) + acc * (nodes * 0.90 + moon * 1.12);
    } else if (look == 3) {
        crest += singularityCrest(c, -0.26, aa, pri, sec, acc, time, false);
    } else if (look == 18) {
        crest += singularityCrest(c, 0.24, aa, pri, sec, acc, time, false);
        crest += acc * glowDot(sc - vec2(0.28, -0.36), 0.012, 0.030) * 0.85;
    } else if (look == 19) {
        crest += singularityCrest(c, -0.34, aa, pri, sec, acc, time, true);
    } else if (look == 4) {
        // WINTERGLASS: Sculpted glowing ice-crystal star + flowing vertical sapphire/cyan aurora curtains.
        float dx1 = (acx - 0.20 - 0.055 * sin(c.y * 4.4 + time * 0.6)) / 0.075;
        float dx2 = (c.x + 0.04 * cos(c.y * 5.6 - time * 0.5)) / 0.12;
        float a1 = exp(-dx1 * dx1);
        float a2 = exp(-dx2 * dx2);
        float curt = (a1 * 0.72 + a2 * 0.48) * (1.0 - smoothstep(-0.20, 0.66, c.y)) * smoothstep(-0.70, -0.45, c.y);
        crest += mix(sec, pri, (1.0 - smoothstep(-0.45, 0.45, c.y))) * curt * 0.78;
        // Faceted solid crystalline diamond core + tapered 6-point ice spikes (no bare stick snowflake!).
        float coreDia = 1.0 - smoothstep(0.115 - aa, 0.115 + aa, acx * 1.35 + abs(c.y) * 0.85);
        float coreBevel = glowLine(acx * 1.35 + abs(c.y) * 0.85 - 0.115, 0.008, aa, 0.30);
        float spikes = segTaper(vec2(acx, abs(c.y)), vec2(0.0, 0.04), vec2(0.0, 0.44), 0.022, 0.002, aa, 0.26);
        for (int i = 0; i < 3; i++) {
            vec2 rf = rot2(float(i) * 1.0472) * c;
            vec2 ar = vec2(abs(rf.x), abs(rf.y));
            spikes += segTaper(ar, vec2(0.0, 0.05), vec2(0.0, 0.29), 0.016, 0.002, aa, 0.22);
            spikes += segTaper(ar, vec2(0.0, 0.14), vec2(0.085, 0.23), 0.009, 0.002, aa, 0.16);
        }
        crest += mix(pri, acc, 0.55) * clamp(spikes, 0.0, 1.5);
        crest = mix(crest, mix(pri, acc, 0.48) * 0.82, coreDia * 0.72) + acc * (coreBevel + glowDot(c, 0.032, 0.095));
    } else if (look == 5 || look == 20) {
        // SUNDER & HELLFIRE: Blazing molten-filled horned eye + roaring flame plumes (+ filled brimstone crown).
        bool brim = (look == 20);
        float flame = smoothstep(0.32, 0.86, capeFbm(vec2(acx * 5.2, c.y * 4.2 + time * 0.12) + warp * 1.1));
        float fx = acx / (0.28 + 0.10 * (1.0 - smoothstep(-0.4, 0.4, c.y)));
        float fMask = exp(-fx * fx) * (1.0 - smoothstep(0.45, 0.68, abs(c.y)));
        crest += mix(sec, pri, flame) * flame * fMask * 0.92;
        vec2 ec = c * vec2(1.18, 0.72);
        float eyeFill = 1.0 - smoothstep(0.165 - aa, 0.165 + aa, abs(ec.x) + abs(ec.y));
        float eyeOut = glowLine(abs(ec.x) + abs(ec.y) - 0.175, 0.012, aa, 0.40);
        float slit = 1.0 - smoothstep(0.026 - aa, 0.026 + aa, abs(c.x) * 1.1 + max(abs(c.y) - 0.055, 0.0) * 0.7);
        vec2 hc = vec2(acx, c.y);
        float h1 = glowLine(hc.x - 0.18 - 0.14 * sin((hc.y + 0.14) * 4.2), 0.012, aa, 0.34)
                 * smoothstep(-0.52, -0.28, hc.y) * (1.0 - smoothstep(0.28, 0.50, hc.y));
        float h2 = segTaper(hc, vec2(0.0, 0.30), vec2(0.24, 0.56), 0.014, 0.002, aa, 0.28);
        float crown = 0.0;
        if (brim) {
            float mP = max(0.0, 1.0 - acx / 0.095) * 0.26;
            float sP = max(0.0, 1.0 - abs(acx - 0.19) / 0.085) * 0.20;
            float cTop = -0.32 - max(mP, sP);
            crown = (1.0 - smoothstep(-0.33, -0.30, c.y)) * smoothstep(cTop - aa, cTop + aa, c.y) * (1.0 - smoothstep(0.25, 0.27, acx));
        } else {
            crown = segTaper(hc, vec2(0.0, -0.54), vec2(0.18, -0.28), 0.014, 0.002, aa, 0.30);
        }
        crest += mix(sec, pri, 0.74) * (h1 + h2 + crown * 0.92);
        crest = mix(crest, mix(pri, acc, 0.62) * 0.95, eyeFill * 0.65);
        crest += mix(pri, acc, 0.58) * eyeOut;
        crest = mix(crest, acc * 1.15, slit * eyeFill) + acc * glowDot(c, 0.025, 0.08);
    } else if (look == 6) {
        // THUNDERHEAD: Rich billowing crimson storm clouds + dramatic asymmetric forked lightning (no fishbone!).
        float clouds = smoothstep(0.28, 0.84, capeFbm(c * 4.2 + warp * 1.4 + vec2(0.0, time * 0.03)));
        float ember = smoothstep(0.55, 0.88, clouds);
        crest += mix(vec3(0.18, 0.02, 0.03), sec * 1.1, clouds) * 0.88 + pri * ember * 0.75;
        float b1 = boltSeg(c, vec2(-0.18, -0.60), vec2(0.14, 0.60), 2.1, 0.009, aa, time);
        float b2 = boltSeg(c, vec2(0.24, -0.48), vec2(-0.16, 0.32), 6.3, 0.006, aa, time);
        float b3 = boltSeg(c, vec2(-0.04, -0.05), vec2(0.32, 0.14), 8.8, 0.005, aa, time);
        float b4 = boltSeg(c, vec2(0.08, 0.22), vec2(-0.28, 0.56), 11.2, 0.005, aa, time);
        crest += mix(pri, acc, 0.72) * (b1 * 1.15 + b2 * 0.85 + (b3 + b4) * 0.70);
    } else if (look == 7) {
        // KALEIDOSCOPE: Iridescent cyan-magenta-gold aurora glow + filled beveled diamond prism facets.
        float aur = capeFbm(c * 4.6 + warp * 1.3);
        vec3 irid = mix(pri, sec, 0.5 + 0.5 * sin(atan(c.y, c.x) * 2.0 + length(c) * 5.0 + time * 0.6));
        vec3 irid2 = mix(irid, acc, smoothstep(0.55, 0.90, aur) * 0.5);
        crest += irid * smoothstep(0.28, 0.84, aur) * exp(-dot(c, c) * 2.6) * 0.62;
        float dOuter = 1.0 - smoothstep(0.30 - aa, 0.30 + aa, acx * 1.25 + abs(c.y) * 0.78);
        float dMid = 1.0 - smoothstep(0.17 - aa, 0.17 + aa, acx * 1.25 + abs(c.y) * 0.78);
        float facetShade = 0.45 + 0.55 * sin(c.x * 14.0 + c.y * 9.0);
        crest = mix(crest, irid2 * (0.45 + 0.45 * facetShade), dOuter * 0.52);
        crest = mix(crest, mix(irid, acc, 0.45) * (0.65 + 0.35 * facetShade), dMid * 0.58);
        float edge1 = glowLine(acx * 1.25 + abs(c.y) * 0.78 - 0.30, 0.008, aa, 0.28);
        float edge2 = glowLine(acx * 1.25 + abs(c.y) * 0.78 - 0.17, 0.007, aa, 0.24);
        float crossF = segTaper(vec2(acx, abs(c.y)), vec2(0.0, 0.0), vec2(0.0, 0.38), 0.010, 0.002, aa, 0.22)
                     + segTaper(vec2(acx, abs(c.y)), vec2(0.0, 0.0), vec2(0.24, 0.0), 0.009, 0.002, aa, 0.20);
        crest += mix(irid, acc, 0.68) * (edge1 + edge2 + crossF * 0.85) + acc * glowDot(c, 0.032, 0.095);
    } else if (look == 8) {
        // DAYBREAK: Volcanic obsidian magma plates (organic Voronoi cracks, NO chain-link net!) + blazing rising sun.
        vec2 scSun = c - vec2(0.0, -0.22);
        float sunR = length(scSun);
        float sunGlow = exp(-sunR * sunR * 12.0);
        float sunCore = 1.0 - smoothstep(0.145 - aa, 0.145 + aa, sunR);
        float eclipseRim = exp(-abs(sunR - 0.155) / 0.018);
        // Organic fractured volcanic plates lit molten-gold from beneath.
        float v = voronoiEdge(vec2(c.x * 4.8, c.y * 4.2) + warp * 0.65);
        float lava = exp(-v / 0.095) * smoothstep(-0.18, 0.10, c.y) * (1.0 - smoothstep(0.58, 0.70, c.y));
        float plateLight = smoothstep(0.08, 0.38, v) * 0.12 * smoothstep(-0.12, 0.25, c.y);
        float rc = max(cos(atan(scSun.y, scSun.x) * 8.0), 0.0);
        float rc2 = rc * rc;
        float rays = rc2 * rc2 * rc2 * exp(-sunR * 2.8) * 0.38;
        crest += mix(sec, pri, 0.72) * (sunGlow * 0.55 + rays + lava * 1.15) + pri * plateLight;
        crest += acc * (eclipseRim * 1.08 + smoothstep(0.0, 0.05, lava - 0.55) * 0.55);
        crest = mix(crest, vec3(0.032, 0.012, 0.006), sunCore * 0.88);
        crest += mix(pri, acc, 0.75) * eclipseRim * 0.80;
    } else if (look == 10) {
        // NIGHTFALL: Soft multi-octave swirling violet galaxy nebula + twin crescent astrolabe arcs.
        float r = length(c), ang = atan(c.y, c.x);
        float sw = ang * 2.0 - log(max(r, 0.03)) * 4.2 + time * 0.75;
        float nG = capeFbm(vec2(cos(sw) * 1.6 + c.x * 2.8, sin(sw) * 1.6 + c.y * 2.8));
        float arms = pow(max(sin(sw) * 0.5 + 0.5, 1e-4), 2.8) * (0.55 + 0.45 * nG) * exp(-r * r * 6.5);
        float core = exp(-r * r * 36.0);
        float arc1 = glowLine(length(vec2(c.x, c.y * 0.76)) - 0.32, 0.006, aa, 0.22);
        vec2 mc = c - vec2(0.0, -0.44);
        float moon = (1.0 - smoothstep(0.090 - aa, 0.090 + aa, length(mc)))
                   * smoothstep(0.072 - aa, 0.072 + aa, length(mc - vec2(0.042, -0.020)));
        crest += mix(sec, pri, 0.72) * (arms * 1.45 + arc1 * 0.78) + acc * (core * 1.1 + moon * 1.05 + glowDot(c - vec2(0.0, 0.46), 0.018, 0.044));
    } else if (look == 11) {
        // RIFTWALKER: Wide glowing amethyst dimensional rift tear + asymmetric lightning veins & floating shards.
        vec2 rq = rot2(-0.30) * c;
        float jag = (capeNoise(vec2(rq.x * 16.0, time * 0.4)) - 0.5) * 0.032;
        float open = 0.092 * exp(-rq.x * rq.x * 16.0);
        float tearDist = abs(rq.y + jag) - open;
        float tearCore = (1.0 - smoothstep(-0.01, 0.02, tearDist)) * exp(-rq.x * rq.x * 4.5);
        float tearGlow = exp(-max(tearDist, 0.0) / 0.045) * exp(-rq.x * rq.x * 3.8);
        float aura = smoothstep(0.32, 0.85, capeFbm(c * 4.6 + warp)) * exp(-rq.y * rq.y * 10.0) * 0.56;
        float b1 = boltSeg(c, vec2(-0.08, -0.06), vec2(-0.26, -0.54), 3.1, 0.006, aa, time);
        float b2 = boltSeg(c, vec2(0.10, 0.05), vec2(0.28, 0.54), 5.9, 0.006, aa, time);
        float b3 = boltSeg(c, vec2(0.04, -0.08), vec2(0.30, -0.36), 8.2, 0.0045, aa, time);
        float shard1 = 1.0 - smoothstep(0.048 - aa, 0.048 + aa, abs(c.x + 0.28) * 1.4 + abs(c.y - 0.22));
        float shard2 = 1.0 - smoothstep(0.040 - aa, 0.040 + aa, abs(c.x - 0.26) * 1.4 + abs(c.y + 0.24));
        crest += mix(sec, pri, 0.72) * (tearGlow * 1.1 + aura + b1 + b2 + b3 * 0.75);
        crest += mix(pri, acc, 0.78) * (tearCore * 1.25 + (shard1 + shard2) * 0.72);
    } else if (look == 12) {
        // SOLSTICE: Radiant tapered 8-point golden sunburst medallion + sculpted orbital arcs & filigree brackets.
        float glow = exp(-dot(c, c) * 4.8) * (0.65 + 0.35 * capeFbm(c * 4.0 + warp));
        crest += mix(sec, pri, 0.75) * glow * 0.58;
        float rays = 0.0;
        for (int i = 0; i < 4; i++) {
            vec2 rf = rot2(float(i) * 0.7854) * c;
            float len = (i % 2 == 0) ? 0.38 : 0.25;
            float baseW = (i % 2 == 0) ? 0.022 : 0.013;
            rays += segTaper(vec2(abs(rf.x), abs(rf.y)), vec2(0.0, 0.06), vec2(0.0, len), baseW, 0.002, aa, 0.24);
        }
        float sunRing = glowLine(length(c) - 0.138, 0.010, aa, 0.36);
        float o1 = glowLine(length((rot2(0.55) * c) * vec2(0.85, 2.15)) - 0.29, 0.007, aa, 0.24);
        float o2 = glowLine(length((rot2(-0.55) * c) * vec2(0.85, 2.15)) - 0.29, 0.007, aa, 0.24);
        float bTop = segTaper(sc, vec2(0.0, -0.56), vec2(0.24, -0.38), 0.010, 0.002, aa, 0.22);
        float bBot = segTaper(sc, vec2(0.0, 0.56), vec2(0.24, 0.38), 0.010, 0.002, aa, 0.22);
        crest += mix(sec, pri, 0.78) * (o1 + o2 + bTop + bBot) + mix(pri, acc, 0.62) * (clamp(rays, 0.0, 1.6) + sunRing) + acc * glowDot(c, 0.056, 0.11);
    } else {
        // LUNAR VEIL (17): Hollow eclipse-moon eye in beveled violet diamond lozenge + radiant silk rays.
        float glow = exp(-dot(c * vec2(1.0, 0.75), c * vec2(1.0, 0.75)) * 4.5);
        crest += mix(sec, pri, 0.70) * glow * 0.42;
        float lozenge = glowLine(acx * 1.18 + abs(c.y) * 0.72 - 0.22, 0.011, aa, 0.34);
        float outerDia = glowLine(acx * 1.18 + abs(c.y) * 0.72 - 0.33, 0.006, aa, 0.22);
        float eye = glowLine(length(c) - 0.088, 0.012, aa, 0.42);
        float chevT = segTaper(sc, vec2(0.0, -0.54), vec2(0.28, -0.28), 0.012, 0.002, aa, 0.26);
        float chevB = segTaper(sc, vec2(0.0, 0.54), vec2(0.28, 0.28), 0.012, 0.002, aa, 0.26);
        float spine = segTaper(vec2(c.x, abs(c.y)), vec2(0.0, 0.24), vec2(0.0, 0.58), 0.010, 0.002, aa, 0.22);
        float cornerTri = segTaper(vec2(acx, abs(c.y)), vec2(0.22, 0.55), vec2(0.36, 0.42), 0.008, 0.002, aa, 0.18);
        crest += mix(sec, pri, 0.78) * (outerDia + chevT + chevB + spine + cornerTri) + mix(pri, acc, 0.62) * (lozenge + eye);
        crest = mix(crest, vec3(0.012, 0.008, 0.024), 1.0 - smoothstep(0.072 - aa, 0.072 + aa, length(c)));
    }

    col += crest * innerMask;

    // Ornate embroidered double border + corner brackets + diamond top clasp + hem chevron.
    vec3 borderCol = mix(pri, sec, clamp(p.y * 0.85, 0.0, 1.0));
    borderCol = mix(borderCol, acc, 0.32);
    float outerTrim = glowLine(d - 0.022, 0.0085, aa, 0.18);
    float innerTrim = glowLine(d - 0.048, 0.0040, aa, 0.12);
    float cornerMask = (1.0 - smoothstep(0.03, 0.11, max(acx - 0.34, abs(c.y) - 0.62)));
    float bracket = glowLine(min(acx - 0.38, abs(c.y) - 0.65), 0.0055, aa, 0.14) * cornerMask;
    vec2 cd = vec2(c.x, (c.y + 0.66) * 0.92);
    float clasp = glowLine(abs(cd.x) + abs(cd.y) - 0.046, 0.0065, aa, 0.22) + (1.0 - smoothstep(0.012, 0.026, abs(cd.x) + abs(cd.y))) * 0.90;
    float hemTip = segTaper(sc, vec2(0.0, 0.71), vec2(0.11, 0.64), 0.008, 0.002, aa, 0.16);
    float sheen = 0.76 + 0.24 * cos(5.2 * c.x + 2.8 * c.y - time * 0.90);
    float trimAlpha = clamp(sheen * outerTrim + 0.70 * innerTrim + 0.78 * bracket + 0.95 * clasp + 0.80 * hemTip, 0.0, 1.0);
    col = mix(col, bgDeep * 0.55, 1.0 - smoothstep(0.018, 0.048, d));
    col = mix(col, borderCol, trimAlpha);
    return col;
}

vec3 silkBand(int look,int motif,vec2 uv,vec3 tint,float t) {
    float x=abs(fract(uv.x+.5)-.5), y=abs(uv.y-.5);
    float aa=clamp(fwidth(uv.y)*.60,.007,.11);
    vec3 fabric=scene(look,vec2(.31+x,.49+.23*uv.y));
    vec3 ink=vec3(.018,.012,.032)+tint*.048;
    float light=.5+.5*cos(x*20.-t*2.5+uv.y*3.);
    vec3 thread=mix(tint,vec3(1.,.95,.86),.58)*(.82+.32*light);
    float fold=vertexColor.a;
    vec3 base=ink+fabric*.80+tint*(.06+.16*light);
    float piping=line(y-.42,.033,aa)+.62*line(y-.32,.013,aa);
    vec2 d=vec2(x*4.25,y);
    float lozenge=d.x+.74*d.y;
    float repeatX=abs(fract(x*6.)-.5);
    float stitch=line(repeatX*.52+y-.26,.024,aa);
    float medallion=motif==0 ? length(d)-.225 : motif==1 ? lozenge-.220 :
        motif==2 ? max(d.x*.88,d.y)-.184 : length(d*vec2(.75,1.))-.198;
    float ray=line(y+d.x*.52-.31,.020,aa);
    float star=1.-smoothstep(.105-aa,.105+aa,min(d.x,d.y)*2.1+max(d.x,d.y)*.42);
    float innerRing=line(medallion+.048,.012,aa);
    base=mix(base,ink,1.-smoothstep(.20,.30,medallion+.19));
    base=mix(base,thread,clamp(piping+ray*.85+line(medallion,.026,aa)+.62*innerRing+.48*stitch*smoothstep(.06,.12,x),0.,1.));
    return mix(base,tint*1.12+.34,star)*(.36+.64*fold);
}

vec3 shield(int part,vec2 uv,vec3 metal) {
    // All five pieces use one of three small swatches. Wood has baked paint and no metal specular.
    if (part==13) return metal;
    vec2 st=(vec2(float(part-10),0.)+clamp(uv,.002,.998))/vec2(3.,1.);
    vec3 grain=texture(Sampler0,st).rgb;
    if (part==11) return grain*metal;
    vec3 n=normalize(vertexNormal);
    vec3 view=dot(orthoView,orthoView)>.5 ? orthoView : normalize(-vertexPosition);
    float facing=abs(dot(n,view));
    vec3 r=reflect(-view,n);
    float reflection=abs(dot(r,lightDir0));
    float polish=reflection*reflection;
    polish*=polish;
    float base=dot(metal,vec3(.28,.6,.12));
    float scratch=max(grain.r-.765,0.);
    vec3 finish=metal*(.33+.84*grain.r);
    vec2 radial=uv-.5;
    if (part==10) {
        // Paired highlights along the grain of the turned metal, moving with the camera.
        vec2 axis=vec2(.79+.24*r.x,-.42+.32*r.z);
        float glint=dot(radial,axis);
        glint=clamp(glint*glint/max(.0001,dot(radial,radial)*dot(axis,axis)),0.,1.);
        glint*=glint;
        finish*=.80+.42*glint;
        finish+=.115*glint*glint;
    }
    finish+=vec3(.93,.96,1.)*(scratch*.38+(.07+.14*base)*polish+.075*(1.-facing));
    return finish;
}

// Celestial geometric sigil linework on the classic BAT wing silhouette, matching the reference sets:
// dark velvet cosmic nebula interior + glowing etched runes, arcs, constellation nodes, and crisp trim.
float wingSigil(int look, vec2 p, float aa) {
    int fam = look % 4;
    float r = length(p);
    float ang = atan(p.y, p.x);
    if (fam == 0) {
        // Lotus / floral celestial filigree + central diamond spark.
        float arc1 = line(r - 0.165, 0.0042, aa);
        float arc2 = line(r - 0.255, 0.0028, aa);
        float petal = line(abs(p.y + sin(p.x * 16.0) * 0.055) - 0.085, 0.0032, aa) * smoothstep(0.04, 0.34, r);
        vec2 dc = p - vec2(-0.02, 0.04);
        float gem = line(abs(dc.x) + abs(dc.y) - 0.058, 0.004, aa);
        return clamp(arc1 + arc2 * 0.72 + petal * 0.85 + gem, 0.0, 1.0);
    } else if (fam == 1) {
        // Spires / lightning & crystalline branching veins.
        float v1 = line(p.y - 0.04 + 0.28 * p.x + 0.032 * sin(p.x * 26.0), 0.0042, aa);
        float v2 = line(p.y + 0.11 - 0.38 * p.x + 0.026 * sin(p.x * 34.0 + 1.2), 0.0032, aa) * smoothstep(-0.06, 0.32, p.x);
        float v3 = line(p.y - 0.16 - 0.18 * p.x + 0.020 * cos(p.x * 29.0), 0.0028, aa);
        float node = 1.0 - smoothstep(0.012, 0.028, length(p - vec2(0.08, -0.02)));
        return clamp(v1 + v2 * 0.85 + v3 * 0.72 + node * 0.9, 0.0, 1.0);
    } else if (fam == 2) {
        // Arch / sweeping orbital rings & constellation star nodes.
        float o1 = line(length(vec2(p.x * 0.88, p.y + 0.03)) - 0.18, 0.0042, aa);
        float o2 = line(length(vec2(p.x * 0.78, p.y + 0.06)) - 0.27, 0.0028, aa);
        float diag = line(p.y + p.x * 0.34 - 0.03, 0.0026, aa);
        float s1 = 1.0 - smoothstep(0.010, 0.024, length(p - vec2(-0.14, 0.02)));
        float s2 = 1.0 - smoothstep(0.010, 0.026, length(p - vec2(0.16, -0.06)));
        float s3 = 1.0 - smoothstep(0.008, 0.020, length(p - vec2(0.04, 0.10)));
        return clamp(o1 + o2 * 0.70 + diag * 0.65 + s1 + s2 + s3, 0.0, 1.0);
    } else {
        // Halo / twin ringed crescent + radiant star pulse.
        float ring = line(r - 0.185, 0.0042, aa);
        float tilt = line(length(vec2(p.x * 0.72 + p.y * 0.36, -p.x * 0.36 + p.y * 1.45)) - 0.18, 0.0032, aa);
        float ticks = line(fract(ang * 1.273) - 0.5, 0.025, aa * 2.5) * line(r - 0.23, 0.018, aa);
        float core = 1.0 - smoothstep(0.010, 0.032, r);
        return clamp(ring + tilt * 0.88 + ticks * 0.55 + core * 0.75, 0.0, 1.0);
    }
}

void main() {
    int look=material.x-31, part=material.y;
    float t=GameTime*1200.;
    vec2 uv=texCoord0;
    vec3 tint=vertexColor.rgb;
    vec3 color;
    // Dark ribs suit saturated skies. Frost, sun gold and prismatic cloth retain metalwork.
    bool black=look==0 || look==1 || look==2 || look==5 || look==6 || look==10 || look==11
            || look==13 || look==16 || look==17 || look==18 || look==19 || look==20;
    float pulse=.5+.5*sin(uv.y*8.-t*2.7+float(look));
    if(part>=20) {
        color=silkBand(look,part-20,uv,tint,t);
    } else if(part>=10) {
        color=shield(part,uv,tint);
    } else if(part==5) {
        color=tapestry(look,uv,tint,t);
    } else if(part==0) {
        // Original BAT rest coordinates, with the hub at (.13,.015). Zero model changes.
        int tile=look<18 ? look : (look<20 ? 3 : look-15);
        vec2 p=uv-vec2(.548,.123);
        vec2 q=focus[tile]+p*vec2(1.0,1.33333)*(tile==17 ? .96 : 1.65);
        float r=length(p);
        vec2 gas=vec2(.42,.34)+p*vec2(.84,1.05);
        float inside=1.-smoothstep(.20,.29,r);
        inside*=1.-smoothstep(.87,1.04,q.y);
        vec2 st=mix(gas,q,inside);
        vec3 pigment=scene(look,st);
        float edge=1.-vertexColor.a;
        float aa=clamp(fwidth(r),.0015,.014);
        float sigil=wingSigil(look,p,aa);
        float shine=.5+.5*cos(15.*uv.x-3.5*t+uv.y*5.);
        // Dark obsidian velvet base infused cleanly with each sky's painted glow & crisp luminous filigree.
        vec3 velvet=vec3(.018,.016,.028)+tint*.045;
        color=mix(velvet,pigment*(1.05+.12*shine),.68);
        color=mix(color,velvet*.62,.62*edge);
        vec3 glowCol=mix(tint,vec3(.96,.95,1.),.28);
        color+=glowCol*(.22*edge+.74*sigil*(.68+.32*shine));
        float w=clamp(fwidth(edge)*.62,.018,.24);
        float thread=line(edge-.60,.038,w)+.58*line(edge-.82,.024,w);
        if (black) {
            color=mix(color,vec3(.009,.009,.017),smoothstep(.42,.96,edge)*.86);
            color=mix(color,mix(tint,vec3(1.),.18)*.72,thread*.82);
        } else {
            color=mix(color,mix(tint,vec3(1.,.95,.82),.58),thread*(.68+.32*shine));
        }
    } else if(part==1) {
        // Sleek dark obsidian or metallic diamond-section BAT ribs catching a crisp centre ridge glow.
        float x=abs(uv.y);
        float w=clamp(fwidth(x),.045,.38);
        float wire=line(x-.66,.048,w);
        float ridge=line(x,.110,w);
        float spec=.5+.5*cos(9.*uv.x-3.8*t);
        if(black) {
            color=vec3(.012,.013,.022)+tint*(.028+.068*max(uv.y,0.));
            color+=mix(tint,vec3(1.),.28)*(ridge*(.26+.34*spec)+wire*.22);
        } else {
            color=vec3(.032,.023,.052)+tint*(.16+.28*max(uv.y,0.)+.20*spec);
            color+=mix(tint,vec3(1.,.94,.83),.56)*(wire*.68+ridge*(.70+.48*spec));
        }
    } else if(part==3) {
        float e=abs(uv.y-.5);
        float w=clamp(fwidth(uv.y)*.6,.02,.20);
        float crossStitch=abs(fract(uv.x*12.)-.5)+.57*e;
        vec3 braid=mix(tint,vec3(1.,.94,.76),.56);
        color=vec3(.024,.014,.038)+tint*(.13+.28*pulse);
        color=mix(color,braid,clamp(line(e-.388,.055,w)+.56*line(crossStitch-.27,.047,w),0.,1.));
    } else {
        float gem=abs(uv.x)*11.+abs(uv.y-.5)*.86;
        color=tint*(.22+.24*pulse)+tint*(1.-smoothstep(.18,.28,gem));
        color+=vec3(.65)*line(gem-.36,.048,.077);
    }
    color*=.78+.22*lightMapColor.rgb;

    vec4 result = vec4(color, 1.0) * ColorModulator;
    fragColor = apply_fog(result, sphericalVertexDistance, cylindricalVertexDistance,
                          FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
