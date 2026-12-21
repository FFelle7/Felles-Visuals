#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 localUV;
layout(location = 4) flat in ivec2 shapeSeed;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

// Must match CosmeticFx shape ids.
#define SH_GLOW 0
#define SH_STAR 1
#define SH_CRESCENT 2
#define SH_FLAME 3
#define SH_BOLT 4
#define SH_LINE 5
#define SH_EMBER 6
#define SH_EDGE 7
#define SH_SPIRAL 8
#define SH_PETAL 9
#define SH_CURTAIN 10
#define SH_PIXEL 11
#define SH_DROP 12
#define SH_SMOKE 13
#define SH_CINDER 14
#define SH_BUBBLE 15
#define SH_SHARD 16
#define SH_WISP 18
#define SH_LANTERN 19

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
    float sum = 0.0, amp = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += amp * noise(p);
        p = mat2(1.6, 1.2, -1.2, 1.6) * p + 5.31;
        amp *= 0.5;
    }
    return sum / 0.9375;
}

// Light is emitted, not painted: a white-hot core inside a halo carrying the colour. Output is
// premultiplied, so "veil" can also dim what lies behind (flame smoke, the air around a bolt).
void main() {
    vec2 p = localUV;
    int shape = shapeSeed.x;
    float seed = float(shapeSeed.y);
    float t = GameTime * 1200.0;
    float core = 0.0, halo = 0.0, veil = 0.0;
    // How far the hot core blends toward white; flames stay saturated in their own colour.
    float whiten = 0.65;
    // Flames square their tint: fully saturated colour that does not wash to pink where tongues overlap.
    float deepen = 0.0;
    // Aurora curtains turn from their own colour at the hem to violet at the top.
    float violet = 0.0;
    if (shape == SH_STAR) {
        // A concave four-point star with long thin flares and a soft bloom.
        vec2 a = abs(p);
        float star = pow(a.x, 0.55) + pow(a.y, 0.55);
        float body = 1.0 - smoothstep(0.48, 0.9 + min(fwidth(star),0.16), star);
        float flare = exp(-a.y * 60.0) * exp(-a.x * 2.4) + exp(-a.x * 60.0) * exp(-a.y * 2.4);
        core = body * 0.75 + exp(-dot(p, p) * 45.0);
        halo = flare * (1.0-smoothstep(0.70,1.0,max(a.x,a.y))) * 0.48 + exp(-length(p) * 5.5) * 0.24 + body * 0.32;
    } else if (shape == SH_CRESCENT) {
        if (mod(seed, 2.0) > 0.5) p.x = -p.x;
        // Signed distance to a disc minus an offset disc, so the glow hugs the crescent, not the full moon.
        float d = max(length(p) - 0.53, 0.43 - length(p - vec2(0.3, 0.1)));
        float moon = 1.0 - smoothstep(-0.03, 0.03, d);
        core = moon;
        halo = exp(-max(d, 0.0) * 9.0) * 0.3 * (1.0 - moon) + moon * 0.5;
    } else if (shape == SH_FLAME) {
        // One field along the whole rim. The angular field also closes around the headband.
        float u = (p.x + 1.0) * 3.141593, y = p.y * 0.5 + 0.5;
        float count = seed == 0.0 ? 11.0 : 5.0;
        float bend = 0.9 * sin(2.0*u - 2.1*t + seed) + 0.50 * sin(3.0*u + 1.4*t);
        vec2 circle = vec2(cos(u),sin(u));
        float cluster = noise(circle*3.3 + vec2(seed,t*0.38));
        float lane = count*u + seed + 3.4*cluster + (1.6*bend + sin(5.1*y - 3.6*t + u))*y;
        float crest = 0.5 + 0.5*cos(lane);
        float curl = noise(2.8*vec2(cos(u+y),sin(u+y)) + vec2(seed, y*3.3-t*1.7));
        float fork = pow(0.5+0.5*cos(2.0*lane+4.5*curl),3.0);
        float reach = 0.10 + (0.18 + 0.58*cluster)*pow(crest,1.45) + fork*(0.08+0.14*curl)
                    + 0.075 * sin(3.0*u + seed - 1.8*t) + 0.12 * curl;
        float field = reach - y;
        float aa = clamp(fwidth(field), 0.012, 0.12);
        float ends = seed == 0.0 ? 1.0 : 1.0-smoothstep(0.85,1.0,abs(p.x));
        float foot = smoothstep(0.0, 0.065, y);
        float flame = smoothstep(-aa,aa+0.045,field) * ends * foot;
        float hot = smoothstep(0.035,0.32,field) * (0.65+0.35*curl);
        vec3 fuel = vertexColor.rgb;
        vec3 hotColor = min(vec3(1.0),fuel+2.8*fuel*(1.0-fuel));
        float fold = 0.5+0.5*cos(1.5*lane+6.0*y-3.0*curl);
        vec3 heat = mix(fuel*fuel*0.85, fuel, smoothstep(-0.02,0.18,field));
        heat = mix(heat, mix(hotColor,vec3(1.0),0.10),hot*(0.68+0.32*fold));
        vec3 radiance = heat*flame + fuel*(0.12*exp(-abs(field)*11.0)*ends*foot);
        float fog = total_fog_value(sphericalVertexDistance,cylindricalVertexDistance,FogEnvironmentalStart,
                                    FogEnvironmentalEnd,FogRenderDistanceStart,FogRenderDistanceEnd);
        float strength = vertexColor.a*(1.0-fog);
        vec3 outRgb = radiance*strength*ColorModulator.rgb;
        float outAlpha = clamp(flame*0.88*strength, 0.0, 1.0);
        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(gl_FragCoord.z, outAlpha);
        #elif defined(OIT_ACCUMULATE)
        fragColor = vec4(outRgb, outAlpha) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - outAlpha);
        #else
        fragColor = vec4(outRgb, outAlpha);
        #endif
        return;
    } else if (shape == SH_BOLT) {
        // Strips run along local y; x is the distance across. A thin white core in a wide coloured halo.
        float a = abs(p.x);
        core = exp(-a * a * 140.0) * 0.75;
        halo = exp(-a * 2.6) * 0.95;
        veil = exp(-a * 2.6) * 0.4;
    } else if (shape == SH_LINE) {
        float a = abs(p.x);
        core = exp(-a * a * 120.0) * 0.8;
        halo = exp(-a * 5.0) * 0.3;
    } else if (shape == SH_EDGE) {
        // Soft coverage in the surface's own colour over a hard polygon edge: anti-aliasing, not light.
        float a = abs(p.x);
        veil = exp(-a * a * 4.5) * (1.0 - smoothstep(0.85, 1.0, a));
        float outAlpha = clamp(veil * vertexColor.a, 0.0, 1.0);
        vec3 outRgb = vertexColor.rgb * veil * vertexColor.a;
        #ifdef OIT_ALPHA_ONLY
        executeAlphaOnlyPhase(gl_FragCoord.z, outAlpha);
        #elif defined(OIT_ACCUMULATE)
        fragColor = vec4(outRgb, outAlpha) * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - outAlpha);
        #else
        fragColor = vec4(outRgb, outAlpha);
        #endif
        return;
    } else if (shape == SH_SPIRAL) {
        // A tiny, slowly turning spiral galaxy seen at an angle.
        if (mod(seed, 2.0) > 0.5) p.x = -p.x;
        vec2 d = vec2(p.x, p.y * 1.8);
        float r = length(d), a = atan(d.y, d.x);
        float arms = pow(0.5 + 0.5 * cos(2.0 * a - log(r + 0.03) * 5.0 - t * 0.5), 3.0) * exp(-r * 3.0) * smoothstep(0.0, 0.1, r);
        core = exp(-r * r * 40.0) + arms * 0.5;
        halo = arms * 0.6 + exp(-r * 3.5) * 0.15;
    } else if (shape == SH_PETAL) {
        // A cherry petal tumbling as it falls: it turns in the air and flips edge-on. Pointed at the stem,
        // round at the top with a small cleft; mostly opaque, so it reads against bright wings too.
        float s = seed * 2.39;
        float a = s + t * (0.9 + 0.5 * fract(seed * 0.37));
        float flip = cos(t * (1.6 + fract(seed * 0.61)) + s);
        vec2 q = mat2(cos(a), -sin(a), sin(a), cos(a)) * p;
        q.x /= max(abs(flip), 0.24);
        float y = clamp(q.y * 0.55 + 0.5, 0.0, 1.0);
        float halfWidth = 0.6 * pow(sin(3.14159 * pow(y, 0.62)), 0.85);
        float cleft = 0.2 * (1.0 - smoothstep(0.0, 0.22, abs(q.x))) * smoothstep(0.6, 1.0, y);
        float body = (1.0 - smoothstep(-0.07, 0.03, abs(q.x) - halfWidth)) * smoothstep(0.0, 0.05, y)
                   * (1.0 - smoothstep(0.93 - cleft, 0.99 - cleft, y)) * step(abs(q.y), 0.9);
        float fold = exp(-abs(q.x - 0.12*sin(3.1*y))*12.0);
        float face = 0.5 + 0.5*flip;
        core = body * (0.08 + 0.20 * y + 0.18*fold) * (0.6+0.4*face);
        halo = body * (0.44+0.26*face);
        veil = body * 0.87;
        whiten = 0.5;
    } else if (shape == SH_CURTAIN) {
        // A curtain of northern lights on a ribbon: base at v = -1. Fine vertical rays drift sideways, each
        // reaching its own height, brightest along the hem and thinning to nothing at the top and the ends.
        float y = p.y * 0.5 + 0.5;
        float s = seed * 1.71;
        float x = p.x * 6.0 + s;
        float drift = t * 0.1;
        float ray = noise(vec2(x * 3.0 + drift, s)) * 0.6 + noise(vec2(x * 8.5 - drift * 1.7, s + 4.0)) * 0.4;
        float reach = 0.4 + 0.6 * noise(vec2(x * 1.2 + drift * 0.6, s + 9.0));
        float k = y / reach;
        float body = smoothstep(0.0, 0.04, y) * pow(max(1.0 - k, 0.0), 1.5);
        float streak = smoothstep(0.25, 0.8, ray);
        float ends = 1.0 - smoothstep(0.6, 1.0, abs(p.x));
        float breathe = 0.8 + 0.2 * sin(t * 0.7 + x * 0.6);
        core = body * streak * ends * exp(-y * 9.0) * 0.5;
        halo = body * (0.3 + 0.7 * streak) * ends * breathe * 0.9;
        whiten = 0.5;
        violet = smoothstep(0.2, 0.8, k);
        // A faint veil keeps the curtain visible in menu previews, where light alone has nothing to add to.
        veil = halo * 0.3;
    } else if (shape == SH_PIXEL) {
        // A square bit of hard light with a faint glow.
        float a = max(abs(p.x), abs(p.y)), r = length(p);
        core = 1.0 - smoothstep(0.4, 0.5, a);
        halo = exp(-r * 3.5) * 0.5 * (1.0 - smoothstep(0.8, 1.0, r));
        whiten = 0.4;
    } else if (shape == SH_DROP) {
        // A falling drop on a strip: thin tail at v = -1, round head at v = 1. Opaque enough to read by day.
        float y = p.y * 0.5 + 0.5;
        float round_ = y > 0.72 ? sqrt(max(1.0 - pow((y - 0.72) / 0.28, 2.0), 0.0)) : 1.0;
        float halfWidth = mix(0.1, 0.86, smoothstep(0.1, 0.72, y)) * round_;
        float body = 1.0 - smoothstep(halfWidth - 0.14, halfWidth + 0.04, abs(p.x));
        vec2 glint = p - vec2(-0.26, 0.42);
        core = body * exp(-dot(glint, glint) * 22.0) * 0.55;
        halo = body * 0.62;
        veil = body * 0.9;
        whiten = 0.55;
        deepen = 1.0;
    } else if (shape == SH_SMOKE) {
        // A soft curl of black smoke: no light of its own, it only shuts out what is behind it.
        float n = fbm(p * 2.1 + vec2(seed * 1.37, seed * 0.71 + t * 0.16));
        float m = fbm(p * 4.4 + vec2(n * 2.0 - seed, t * 0.1));
        float body = 1.0 - smoothstep(0.2, 1.0, length(p) + (n - 0.5) * 0.95 + (m - 0.5) * 0.3);
        veil = body * 0.82;
    } else if (shape == SH_CINDER) {
        float angle = 0.3*sin(t*2.3 + seed);
        vec2 q = mat2(cos(angle),-sin(angle),sin(angle),cos(angle))*p;
        float tip = abs(q.x+q.y*0.18)*(1.3+0.55*q.y)+abs(q.y)*0.63;
        float aa = clamp(fwidth(tip),0.035,0.25);
        float chip = 1.0-smoothstep(0.42-aa,0.42+aa,tip);
        core = chip*(0.55+0.25*q.y);
        halo = chip*0.45+exp(-dot(q,q)*5.0)*0.22;
        veil = chip*0.62;
        whiten = 0.28;
    } else if (shape == SH_BUBBLE) {
        float r = length(p);
        float aa = clamp(fwidth(r),0.04,0.24);
        float rim = 1.0-smoothstep(0.05,0.05+aa,abs(r-0.65));
        float glint = exp(-dot(p-vec2(-0.32,0.47),p-vec2(-0.32,0.47))*25.0);
        halo = rim*(0.28+0.22*p.y)+0.2*glint;
        core = 0.65*glint;
        veil = rim*0.56;
    } else if (shape == 17) {
        // Split crystal vane. A travelling reflection runs along the bevel.
        float ridge = abs(p.x + 0.18*p.y);
        float edge = ridge + 0.52*abs(p.y + 0.3);
        float aa = clamp(fwidth(edge), 0.004, 0.16);
        float face = 1.0 - smoothstep(0.79-aa,0.79+aa,edge);
        float flash = max(0.0,1.0-abs(p.y+1.4-2.8*fract(t*0.42-seed*0.035))*4.0);
        veil = face;
        halo = face*(0.14+0.29*step(0.0,p.x+0.18*p.y)+0.23*flash);
        core = face*(0.65*smoothstep(0.66-aa,0.76,edge)+0.32*flash+0.23*max(0.0,1.0-ridge*14.0));
    } else if (shape == SH_WISP) {
        // A single rising wisp on a tapered tail.
        float y=p.y*.5+.5;
        float x=p.x+.27*y*sin(5.*y+t*3.+seed);
        float d=length(vec2(x*(.85+y),p.y*.56+.1))+.32*y;
        core=1.-smoothstep(.17,.48,d);
        halo=1.-smoothstep(.17,.69,d);
        veil=.46*halo;
        whiten=.17;
        deepen=.77;
    } else if (shape == SH_LANTERN) {
        // A gilt cage around a suspended point of light.
        float d=abs(p.x)*1.3+abs(p.y);
        float arc=1.-smoothstep(.03,.13,abs(d-.74));
        float gem=1.-smoothstep(.08,.47,d);
        core=.62*arc+.91*gem;
        halo=.39*(1.-smoothstep(.0,.91,d));
        veil=.46*arc;
    } else if (shape == SH_SHARD) {
        float facet = abs(p.x)*1.4+abs(p.y);
        float aa = clamp(fwidth(facet),0.04,0.24);
        float stone = 1.0-smoothstep(0.74-aa,0.74+aa,facet);
        float face = smoothstep(-aa,aa,p.x+0.22*p.y);
        core = stone*(0.12 + 0.45*face);
        halo = stone*(0.46+0.28*p.y);
        veil = stone*0.82;
    } else if (shape == SH_EMBER) {
        float r2 = dot(p, p);
        core = exp(-r2 * 14.0);
        halo = exp(-sqrt(r2) * 5.0) * 0.35;
    } else {
        float r = length(p);
        core = exp(-r * r * 9.0) * 0.4;
        halo = exp(-r * 3.2) * 0.6 * (1.0 - smoothstep(0.8, 1.0, r));
    }
    vec3 tint = mix(vertexColor.rgb, vertexColor.rgb * vertexColor.rgb, deepen);
    tint = mix(tint, vec3(0.62, 0.32, 1.0), violet);
    vec3 light = mix(tint, vec3(1.0), whiten) * core * 1.5 + tint * halo;
    float fog = total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd,
                                FogRenderDistanceStart, FogRenderDistanceEnd);
    float strength = vertexColor.a * (1.0 - fog);
    vec3 outRgb = light * strength * ColorModulator.rgb;
    float outAlpha = clamp(veil * strength, 0.0, 1.0);
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, outAlpha);
    #elif defined(OIT_ACCUMULATE)
    float tOit = sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - outAlpha);
    fragColor = vec4(outRgb, outAlpha) * tOit;
    #else
    fragColor = vec4(outRgb, outAlpha);
    #endif
}
