// Mirrored by NativeShaderMath.java, which the headless tests check against these very lines.
// No pow, no division without a floor, and every result is bounded for bounded input.
float nsLuma(vec3 color) { return dot(color, vec3(0.2126, 0.7152, 0.0722)); }

float nsRamp(float value, float low, float high) {
    float t = clamp((value - low) / max(high - low, 0.0001), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

// Inverse square near the source, and exactly zero with zero slope at the reach.
float nsFalloff(float distance, float reach) {
    float t = clamp(distance / max(reach, 0.001), 0.0, 1.0);
    float window = 1.0 - t * t;
    return window * window / (1.0 + 4.0 * t * t);
}

// Identity up to the knee, then a shoulder that starts with slope one and reaches exactly 1 at white.
float nsTone(float peak, float knee, float white) {
    float room = max(1.0 - knee, 0.001);
    float x = max(peak - knee, 0.0) / room;
    float w = max((white - knee) / room, 1.0);
    x = min(x, w);
    return min(peak, knee) + room * x * (1.0 + x / (w * w)) / (1.0 + x);
}

vec3 nsToneColor(vec3 color, float knee, float white) {
    float peak = max(color.r, max(color.g, color.b));
    if (peak <= knee) return color;
    float mapped = nsTone(peak, knee, white);
    float t = clamp((mapped - knee) / max(1.0 - knee, 0.001), 0.0, 1.0);
    // One scale for all channels keeps the hue. The very brightest ease a little towards white.
    return mix(color * (mapped / max(peak, 0.0001)), vec3(mapped), t * t * 0.1);
}

// What is left of light after passing through a medium: close to e^-depth, but always finite and never negative.
float nsAbsorb(float depth) {
    float x = max(depth, 0.0);
    return 1.0 / (1.0 + x * (1.0 + x * (0.5 + x * 0.25)));
}

// The shoulder and gentle toe of film (Narkowicz' ACES fit), scaled so that white stays white.
float nsFilm(float light, float white) {
    float x = max(light, 0.0) * 0.6;
    float w = max(white, 0.5) * 0.6;
    float top = w * (2.51 * w + 0.03) / (w * (2.43 * w + 0.59) + 0.14);
    return min(x * (2.51 * x + 0.03) / (x * (2.43 * x + 0.59) + 0.14) / top, 1.0);
}

vec3 nsFilmColor(vec3 color, float knee, float white, float amount) {
    // The hue-keeping curve holds back what film would lose: deep shadows stay readable and nothing clips.
    vec3 film = vec3(nsFilm(color.r, white), nsFilm(color.g, white), nsFilm(color.b, white));
    return mix(nsToneColor(color, knee, white), film, amount);
}
