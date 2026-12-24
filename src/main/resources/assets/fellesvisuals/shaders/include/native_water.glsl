uniform sampler2D WaterDepth; // the solid world behind the surface; reversed: 0 is the sky
uniform sampler2D WaterScene; // its picture, bound only for scene reflections

bool nsInside(vec2 uv, vec4 rect) {
    return uv.x >= rect.x && uv.y >= rect.y && uv.x <= rect.z && uv.y <= rect.w;
}

// Distance in front of the camera, along its axis, of a stored depth.
float nsEye(vec2 pixel, float depth) {
    vec2 clip = pixel / Frame.xy * 2.0 - 1.0;
    float z = Frame.w > 0.5 ? depth : depth * 2.0 - 1.0;
    vec4 last = vec4(InverseViewProjection[0].w, InverseViewProjection[1].w, InverseViewProjection[2].w, InverseViewProjection[3].w);
    return 1.0 / max(dot(last, vec4(clip, z, 1.0)), 0.00001);
}

// Slope of one wave. `turns` counts whole waves per 256 blocks and `beats` whole beats per 64 seconds, so neither wrap
// shows. A wave narrower than a few pixels fades out before it can shimmer.
vec2 nsWave(vec2 place, vec2 turns, float beats, float bend, float size, float footprint) {
    float count = length(turns);
    float fade = 1.0 - nsRamp(footprint * count / 256.0, 0.12, 0.45);
    return turns / max(count, 1.0) * (cos(dot(place, turns) * 0.02454369 + Frame.z * beats * 0.09817477 + bend) * size * fade);
}

// Long swell bends the phase of the short waves, which breaks up any repeating pattern.
vec2 nsWaves(vec2 place, float footprint) {
    vec2 swell = nsWave(place, vec2(23.0, 13.0), 12.0, 0.0, 0.30, footprint) + nsWave(place, vec2(-17.0, 31.0), -15.0, 0.0, 0.30, footprint);
    float bend = (swell.x - swell.y) * 5.0;
    vec2 slope = swell * 1.2;
    slope += nsWave(place, vec2(59.0, -47.0), 22.0, bend, 0.32, footprint);
    slope += nsWave(place, vec2(83.0, 71.0), -27.0, bend * 1.3, 0.30, footprint);
    slope += nsWave(place, vec2(-149.0, 61.0), 35.0, bend * 1.7, 0.26, footprint);
    slope += nsWave(place, vec2(97.0, 191.0), 41.0, bend * 2.1, 0.22, footprint);
    slope += nsWave(place, vec2(-263.0, -211.0), 53.0, bend * 2.6, 0.18, footprint);
    slope += nsWave(place, vec2(431.0, -367.0), -71.0, bend * 3.1, 0.15, footprint);
    slope += nsWave(place, vec2(-613.0, 523.0), 89.0, bend * 3.7, 0.12, footprint);
    return slope;
}

// Follows a mirrored ray over the depth image. The result's w says how far to trust it: it fades to zero at the screen
// edge, far away and behind nearer objects, and the sky takes over there.
vec4 nsMirror(vec3 origin, vec3 ray) {
    ivec2 limit = ivec2(Frame.xy) - 1;
    float before = 0.0, reach = 0.0, stride = 0.3;
    for (int i = 0; i < 28; ++i) {
        before = reach;
        reach += stride;
        stride *= 1.18;
        vec4 clip = ViewProjection * vec4(origin + ray * reach, 1.0);
        if (clip.w <= 0.05) break;
        vec2 uv = clip.xy / clip.w * 0.5 + 0.5;
        if (uv.x <= 0.0 || uv.y <= 0.0 || uv.x >= 1.0 || uv.y >= 1.0) break;
        ivec2 pixel = min(ivec2(uv * Frame.xy), limit);
        float depth = texelFetch(WaterDepth, pixel, 0).r;
        if (depth <= 0.0) continue;
        float gap = clip.w - nsEye(vec2(pixel) + 0.5, depth);
        // Far behind the surface it crossed: the ray passed behind something nearer and goes on.
        if (gap <= 0.0 || gap > reach - before + 0.8 + 0.14 * reach) continue;
        float low = before, high = reach;
        for (int j = 0; j < 5; ++j) {
            float middle = 0.5 * (low + high);
            vec4 at = ViewProjection * vec4(origin + ray * middle, 1.0);
            vec2 there = clamp(at.xy / max(at.w, 0.05) * 0.5 + 0.5, 0.0, 1.0);
            ivec2 cell = min(ivec2(there * Frame.xy), limit);
            float stored = texelFetch(WaterDepth, cell, 0).r;
            float error = stored <= 0.0 ? -1.0 : at.w - nsEye(vec2(cell) + 0.5, stored);
            if (error > 0.0) { high = middle; uv = there; gap = error; } else low = middle;
        }
        vec2 border = min(uv, 1.0 - uv);
        float trust = nsRamp(border.x, 0.0, 0.10) * nsRamp(border.y, 0.0, 0.14) * (1.0 - nsRamp(high, 50.0, 140.0))
            * (1.0 - nsRamp(gap, 0.6 + 0.07 * high, 1.4 + 0.16 * high));
        vec3 seen = textureLod(WaterScene, uv, 0.0).rgb;
        return vec4(seen * seen, trust);
    }
    return vec4(0.0);
}

// The water surface: clear over a shallow bed, deep teal over a deep one, with foam at its contact line, moving waves,
// the sky and, if wanted, the scene mirrored in it. Every other translucent block passes through unchanged.
// `tint` is the biome's colour, `light` the light map at the surface, `normal` the unnormalised face normal,
// `footprint` the blocks one pixel covers and `sky` the sky light reaching the surface.
vec4 nsWater(vec4 color, vec3 tint, vec3 light, vec2 atlas, vec3 position, vec3 normal, float footprint, float sky) {
    if (Water.x + Water.y <= 0.0) return color;
    bool flowing = nsInside(atlas, WaterFlow);
    if (!flowing && !nsInside(atlas, WaterStill)) return color;

    vec3 lit = light * light;
    vec3 biome = tint * tint;
    vec3 shallow = lit * (biome * 0.12 + vec3(0.014, 0.125, 0.135));
    vec3 deep = lit * (biome * 0.040 + vec3(0.003, 0.040, 0.058));
    // How bright this texel is beside the texture's average. Only moving water shows it, so still water has no block grid.
    float grain = clamp(nsLuma(color.rgb) / max(nsLuma(tint * light), 0.001) * 1.45, 0.4, 1.7);

    float size = length(normal);
    if (size < 1e-9 || abs(normal.y) < 0.5 * size)
        return vec4(sqrt(max(mix(deep, shallow, 0.75) * grain * grain, vec3(0.0))), clamp(0.62 + 0.18 * grain, 0.0, 0.92));

    float range = max(length(position), 0.001);
    vec3 eye = -position / range;
    vec2 place = position.xz + CameraWrap.xz;
    vec2 slope = nsWaves(place, footprint) * Water.w;
    vec3 face = normal * (normal.y < 0.0 ? -1.0 : 1.0) / size;
    vec3 surface = face + vec3(-slope.x, 0.0, -slope.y);
    surface *= inversesqrt(max(dot(surface, surface), 1e-6));
    float facing = clamp(abs(dot(surface, eye)), 0.0, 1.0);

    if (Dive.x > 0.5) {
        // From below: a clear window to the sky overhead, and water mirrored in water outside of it.
        float window = nsRamp(facing, 0.52, 0.74);
        vec3 under = mix(mix(deep, shallow, 0.65), lit * vec3(0.30, 0.52, 0.56), window);
        under *= 1.0 + 1.1 * nsRamp(slope.x + slope.y, 0.02, 0.32); // light gathered by the waves
        return vec4(sqrt(clamp(under, 0.0, 1.0)), mix(0.72, 0.10, window));
    }

    // Blocks of water the view passes through, and how far below the surface it lands.
    float path = 7.0;
    float drop = 7.0;
    if (Lagoon.w > 0.5) {
        float behind = texelFetch(WaterDepth, ivec2(gl_FragCoord.xy), 0).r;
        float here = nsEye(gl_FragCoord.xy, gl_FragCoord.z);
        path = behind <= 0.0 ? 64.0 : clamp((nsEye(gl_FragCoord.xy, behind) - here) * range / here, 0.0, 64.0);
        drop = path * abs(eye.y);
    }
    float clear = nsAbsorb(path * Lagoon.x);
    vec3 body = mix(deep, shallow, clear);
    if (flowing) body *= mix(1.0, grain, 0.35);
    float solid = mix(0.14, 0.97, 1.0 - clear);

    float foam = 0.0;
    if (Lagoon.y > 0.0 && Lagoon.w > 0.5) {
        // Foam sits on the pixel grid like everything else that is drawn on a block.
        vec2 cell = floor(place * 16.0 + 0.01) / 16.0;
        float lap = cos(dot(cell, vec2(163.0, 97.0)) * 0.02454369 + Frame.z * 21.0 * 0.09817477)
            + cos(dot(cell, vec2(-109.0, 211.0)) * 0.02454369 - Frame.z * 16.0 * 0.09817477);
        foam = (1.0 - nsRamp(drop, 0.08, 0.46 + 0.10 * lap)) * Lagoon.y * (1.0 - nsRamp(range, 28.0, 64.0));
        body = mix(body, lit * vec3(0.72, 0.84, 0.86), foam);
        solid = max(solid, foam);
    }

    if (Water.y > 0.0) {
        // Waves too small to see still tilt the surface, so distant water never becomes a perfect, pale mirror.
        float grazing = 1.0 - max(facing, 0.13);
        float grazing2 = grazing * grazing;
        float mirror = (0.02 + 0.98 * grazing2 * grazing2 * grazing) * Water.y * (1.0 - foam);
        vec3 ray = reflect(-eye, surface);
        ray.y = max(abs(ray.y), 0.02);
        ray *= inversesqrt(max(dot(ray, ray), 1e-6));
        float height = max(ray.y, 0.16);
        float towards = clamp(dot(ray, SunDir.xyz), 0.0, 1.0);
        float glow = towards * towards;
        glow *= glow;
        vec3 above = mix(Horizon.rgb, Zenith.rgb, sqrt(clamp(height, 0.0, 1.0))) * 0.9;
        above *= mix(vec3(1.0), KeyColor.rgb, 0.6 * glow);
        vec4 scene = vec4(0.0);
        if (Lagoon.z > 0.0 && mirror * sky > 0.015) {
            // Mirrored shapes ride on the calmer part of the waves; every ripple would tear them into shreds.
            vec3 calm = face + vec3(-slope.x, 0.0, -slope.y) * 0.22 * (1.0 - nsRamp(footprint, 0.02, 0.25));
            calm = reflect(-eye, calm * inversesqrt(max(dot(calm, calm), 1e-6)));
            calm.y = max(abs(calm.y), 0.004);
            scene = nsMirror(position, calm) * vec4(1.0, 1.0, 1.0, Lagoon.z);
        }
        above = mix(above * sky, scene.rgb, scene.w);
        mirror = clamp(mirror * max(sky, scene.w), 0.0, 1.0);

        // A tight sparkle inside a soft path of light. Both blur as the waves that carry them shrink below a pixel.
        float broad = towards;
        for (int i = 0; i < 6; ++i) broad *= broad; // to the 64th
        float tight = broad * broad * broad * broad; // to the 256th
        float sharp = 1.0 - nsRamp(footprint, 0.03, 0.4);
        float glint = (broad * 0.12 + tight * 1.5 * sharp) * Water.z * SunDir.w * sky * (1.0 - scene.w);

        // Blended by hand, so that a mirrored colour is not thinned out by clear water below it.
        float cover = mirror + solid * (1.0 - mirror);
        body = mix(body * solid, above, mirror) / max(cover, 0.01) + KeyColor.rgb * glint;
        solid = max(cover, min(glint, 1.0));
    }
    return vec4(sqrt(clamp(body, 0.0, 1.0)), clamp(solid, 0.0, 1.0));
}
