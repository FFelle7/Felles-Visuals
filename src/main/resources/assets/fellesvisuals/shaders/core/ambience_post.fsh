#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D Scene;
uniform sampler2D BloomTex;
uniform sampler2D SceneDepth;
layout(std140) uniform AmbienceData {
    vec4 Screen;  // output size, time, mode (0 copy, 1 composite, 2 bright-pass, 3 blur x, 4 blur y)
    vec4 Heat;    // shimmer strength, rise speed, scale, underwater wobble
    vec4 Grade;   // tint rgb, saturation
    vec4 Look;    // contrast, vignette, strength, glow
    vec4 BloomData; // strength, bright threshold, weight of white, blur spread
    vec4 Motion; // camera-turn blur in screen space
    vec4 HdrTuning; // enabled, exposure, highlight reduction, bloom reduction
    vec4 MotionTuning; // sharp radius, feather, silhouette protection, shutter softness
    vec4 Lift;    // shadow lift rgb (a channel may be negative: split toning)
    vec4 Mist;    // low distant mist colour rgb, amount
    vec4 View;    // horizon on screen (0 bottom), heading (radians), 2 tan(fov/2), heat band (0 ground, 1 horizon)
    mat4 Reproject; // prevViewProj * translate(currCam - prevCam) * invCurrViewProj
    vec4 DepthMotion; // shutterScale (>0 enables depth-aware vectors), isZZeroToOne, horizScale, vertScale
};
layout(location = 0) out vec4 fragColor;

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

// What blooms: bright pixels, coloured ones (torches, lava, lamps, sculk) far more than white ones (snow, sky, quartz).
vec3 bright(vec3 c) {
    float peak = max(c.r, max(c.g, c.b));
    float sat = (peak - min(c.r, min(c.g, c.b))) / max(peak, 0.001);
    return c * smoothstep(BloomData.y, 1.0, peak) * mix(BloomData.z, 1.0, sat);
}

vec3 bloomPass(vec2 uv, float mode) {
    vec2 texel = 1.0 / vec2(textureSize(Scene, 0));
    if (mode < 2.5) {
        // Bright-pass and 4x downsample: four bilinear taps cover a 4x4 block of the scene.
        return 0.25 * (bright(texture(Scene, uv + texel * vec2(-1.0, -1.0)).rgb) + bright(texture(Scene, uv + texel * vec2(1.0, -1.0)).rgb)
            + bright(texture(Scene, uv + texel * vec2(-1.0, 1.0)).rgb) + bright(texture(Scene, uv + texel * vec2(1.0, 1.0)).rgb));
    }
    // Nine-tap Gaussian in five bilinear taps, along one axis.
    vec2 dir = (mode < 3.5 ? vec2(texel.x, 0.0) : vec2(0.0, texel.y)) * BloomData.w;
    vec3 sum = texture(Scene, uv).rgb * 0.2270;
    sum += (texture(Scene, uv + dir * 1.3846).rgb + texture(Scene, uv - dir * 1.3846).rgb) * 0.3162;
    sum += (texture(Scene, uv + dir * 3.2308).rgb + texture(Scene, uv - dir * 3.2308).rgb) * 0.0703;
    return sum;
}

// 0 inside motion blur's sharp zone round the crosshair, 1 outside it, with a soft edge between.
float blurAmount(vec2 uv) {
    if (MotionTuning.x <= 0.0) return 1.0;
    float d = length((uv - 0.5) * vec2(Screen.x / Screen.y, 1.0));
    return smoothstep(MotionTuning.x, MotionTuning.x + MotionTuning.y, d);
}

// Reversed depth is approximately proportional to inverse distance. A relative gap
// protects a tree against the sky as well as a close wall against a distant hill.
float depthWeight(vec2 uv, float center) {
    float z = texture(SceneDepth, uv).r;
    float gap = abs(z - center) / max(max(z, center), 0.00001);
    return 1.0 - MotionTuning.z * smoothstep(0.10, 0.48, gap);
}

void main() {
    vec2 uv = gl_FragCoord.xy / Screen.xy;
    if (Screen.w < 0.5) { fragColor = texture(Scene, uv); return; }
    if (Screen.w > 4.5) {
        vec3 now = texture(Scene, uv).rgb, old = texture(BloomTex, uv).rgb;
        // Shorten the hybrid tail when a new high-contrast surface replaces the old one.
        // Exponentiating retention keeps the decay in seconds. Pure Blend keeps its echoes.
        vec3 diff = abs(now - old);
        float change = smoothstep(0.10, 0.50, max(diff.r, max(diff.g, diff.b)));
        float keep = pow(Motion.z, 1.0 + 3.0 * MotionTuning.z * change);
        fragColor = vec4(mix(now, old, keep * blurAmount(uv)), 1.0);
        return;
    }
    if (Screen.w > 1.5) { fragColor = vec4(bloomPass(uv, Screen.w), 1.0); return; }
    // Heat haze: rising, wobbling refraction, strongest low on screen (the ground) and fading toward the top.
    vec2 offset = vec2(0.0);
    if (Heat.x > 0.0005) {
        float t = Screen.z * Heat.y;
        vec2 p = uv * vec2(Screen.x / Screen.y, 1.0) * Heat.z;
        float n1 = noise(p * vec2(1.0, 0.6) + vec2(0.0, -t)), n2 = noise(p * vec2(2.3, 1.4) + vec2(3.1, -t * 1.7));
        // Near the ground for the Nether; for desert noon only a thin band of distant terrain right at the horizon.
        float e = (uv.y - View.x) * View.z;
        float band = smoothstep(-0.10, -0.015, e) * (1.0 - smoothstep(0.0, 0.03, e));
        offset = (vec2(n1, n2) - 0.5) * Heat.x * mix(1.15 - uv.y * 0.85, band, View.w);
    }
    // Under water: one long, slow wave per axis (about a ten-second swell), no fast ripples: those are what make it queasy.
    if (Heat.w > 0.00005) {
        float t = Screen.z * 0.6;
        vec2 p = uv * vec2(Screen.x / Screen.y, 1.0);
        offset += vec2(sin(p.y * 3.5 + t), cos(p.x * 3.0 + t * 0.8)) * Heat.w;
    }
    vec2 inset = 0.5 / Screen.xy;
    vec2 origin = clamp(uv + offset, inset, 1.0 - inset);
    vec3 color = texture(Scene, origin).rgb;
    vec2 vel = Motion.xy + (uv - 0.5) * Motion.w;
    float centerDepth = 1.0;
    bool depthAware = DepthMotion.x > 0.0001;
    if (depthAware) {
        centerDepth = texture(SceneDepth, origin).r;
        float ndcZ = DepthMotion.y > 0.5 ? centerDepth : centerDepth * 2.0 - 1.0;
        vec4 prevClip = Reproject * vec4(origin * 2.0 - 1.0, ndcZ, 1.0);
        if (prevClip.w > 0.0001) {
            vec2 prevUv = (prevClip.xy / prevClip.w) * 0.5 + 0.5;
            vec2 reprojVel = (origin - prevUv) * DepthMotion.x * DepthMotion.zw + (uv - 0.5) * Motion.w;
            float len = length(reprojVel);
            if (len > 0.14) reprojVel *= 0.14 / len;
            vel = reprojVel;
        } else {
            depthAware = false;
        }
    }
    vel *= blurAmount(uv);
    float pxVel = length(vel * Screen.xy);
    if (pxVel > 0.35) {
        int pairs = int(clamp(ceil(pxVel * 0.5), 2.0, 16.0));
        // Stable stratified taps, zero mean around the exposure centre. Never sample
        // outside the frame: repeating a clamped border makes long coloured streaks.
        float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
        jitter *= smoothstep(3.0, 28.0, pxVel);
        vec3 sum = color * color;
        float total = 1.0;
        for (int i = 1; i <= pairs; ++i) {
            float f = (float(i) + jitter) / (float(pairs) + 0.5);
            float w = 1.0 - MotionTuning.w * smoothstep(0.0, 1.0, f);
            vec2 delta = vel * (0.5 * f);
            vec2 a = origin + delta, b = origin - delta;
            vec2 valid = 0.5 - inset;
            float wa = all(lessThanEqual(abs(a - 0.5), valid)) ? w : 0.0;
            float wb = all(lessThanEqual(abs(b - 0.5), valid)) ? w : 0.0;
            if (depthAware && MotionTuning.z > 0.0) {
                wa *= depthWeight(a, centerDepth);
                wb *= depthWeight(b, centerDepth);
            }
            vec3 ca = texture(Scene, a).rgb, cb = texture(Scene, b).rgb;
            sum += ca * ca * wa + cb * cb * wb;
            total += wa + wb;
        }
        // Approximate linear-light integration preserves glints during a fast pan.
        color = mix(color, sqrt(sum / total), smoothstep(0.35, 1.35, pxVel));
    }
    vec3 graded = color * Grade.rgb;
    float luma = dot(graded, vec3(0.2126, 0.7152, 0.0722));
    graded = mix(vec3(luma), graded, Grade.a);
    graded = (graded - 0.5) * Look.x + 0.5;
    // Shadow lift: raises (or tints) only the darks, so night scenes keep shape without a grey veil.
    float dark = 1.0 - clamp(luma * 1.6, 0.0, 1.0);
    graded += Lift.rgb * dark * dark;
    // Low mist: a soft band just under the horizon (distant ground), drifting slowly, anchored to the heading.
    if (Mist.a > 0.001) {
        float e = (uv.y - View.x) * View.z;
        float band = smoothstep(-0.13, -0.025, e) * (1.0 - smoothstep(-0.005, 0.04, e));
        float a = View.y + (uv.x - 0.5) * View.z * Screen.x / Screen.y;
        float drift = 0.6 + 0.8 * noise(vec2(a * 3.0 + Screen.z * 0.015, e * 9.0 - Screen.z * 0.01));
        graded = mix(graded, Mist.rgb, clamp(Mist.a * band * drift, 0.0, 0.5));
    }
    // Glow: a soft halo around the brightest pixels (sculk specks, motes), two rings of linear taps.
    if (Look.w > 0.001) {
        vec2 px = vec2(Screen.y / 540.0) / Screen.xy;
        vec3 halo = vec3(0.0);
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.785398 + 0.3927;
            vec2 dir = vec2(cos(a), sin(a));
            halo += max(texture(Scene, uv + dir * 2.5 * px).rgb - 0.3, 0.0);
            halo += max(texture(Scene, uv + dir.yx * vec2(1.0, -1.0) * 6.0 * px).rgb - 0.3, 0.0) * 0.6;
        }
        graded += halo * (Look.w / 8.0) * (1.0 - HdrTuning.x * HdrTuning.w);
    }
    vec2 centred = uv - 0.5;
    graded *= 1.0 - Look.y * smoothstep(0.25, 0.85, dot(centred, centred) * 2.0);
    vec3 result = clamp(mix(color, graded, Look.z), 0.0, 1.0);
    // Bloom, screen-blended so bright areas glow without clipping to flat white.
    if (BloomData.x > 0.001) {
        // The blur spreads light thin; the gain brings the halo back to a visible glow.
        vec3 glow = texture(BloomTex, clamp(uv + offset, vec2(0.001), vec2(0.999))).rgb * BloomData.x * 3.2 * (1.0 - HdrTuning.x * HdrTuning.w);
        result = 1.0 - (1.0 - result) * (1.0 - clamp(glow, 0.0, 1.0));
    }
    // Reduce the brightest pixels more than the midtones. This tunes the existing display-referred
    // image, it cannot recover highlights that were already clipped by Minecraft or Windows HDR.
    if (HdrTuning.x > 0.5) {
        // Exposure first, so the shoulder can compress highlights raised above 1.0.
        result *= HdrTuning.y;
        float peak = max(result.r, max(result.g, result.b));
        float aboveKnee = max(peak - 0.45, 0.0);
        float compressed = 0.45 + aboveKnee / (1.0 + HdrTuning.z * 3.0 * aboveKnee);
        float gain = peak > 0.45 ? compressed / peak : 1.0;
        result = clamp(result * gain, 0.0, 1.0);
    }
    fragColor = vec4(result, 1.0);
}
