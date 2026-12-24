package dev.felle.visuals.nativeshader;

/** The same arithmetic as native_shader_math.glsl, line for line, for the processor side and the headless tests. */
public final class NativeShaderMath {
    private NativeShaderMath() {}

    public static float luma(float r, float g, float b) { return 0.2126f * r + 0.7152f * g + 0.0722f * b; }

    public static float ramp(float value, float low, float high) {
        float t = Math.clamp((value - low) / Math.max(high - low, 0.0001f), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    public static float falloff(float distance, float reach) {
        float t = Math.clamp(distance / Math.max(reach, 0.001f), 0f, 1f);
        float window = 1f - t * t;
        return window * window / (1f + 4f * t * t);
    }

    public static float tone(float peak, float knee, float white) {
        float room = Math.max(1f - knee, 0.001f);
        float x = Math.max(peak - knee, 0f) / room;
        float w = Math.max((white - knee) / room, 1f);
        x = Math.min(x, w);
        return Math.min(peak, knee) + room * x * (1f + x / (w * w)) / (1f + x);
    }

    /** Changes {@code rgb} in place. */
    public static void toneColor(float[] rgb, float knee, float white) {
        float peak = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
        if (peak <= knee) return;
        float mapped = tone(peak, knee, white);
        float t = Math.clamp((mapped - knee) / Math.max(1f - knee, 0.001f), 0f, 1f);
        float scale = mapped / Math.max(peak, 0.0001f), towards = t * t * 0.1f;
        for (int i = 0; i < 3; i++) rgb[i] = rgb[i] * scale * (1f - towards) + mapped * towards;
    }

    /** What is left of light after passing through a medium. */
    public static float absorb(float depth) {
        float x = Math.max(depth, 0f);
        return 1f / (1f + x * (1f + x * (0.5f + x * 0.25f)));
    }

    public static float film(float light, float white) {
        float x = Math.max(light, 0f) * 0.6f;
        float w = Math.max(white, 0.5f) * 0.6f;
        float top = w * (2.51f * w + 0.03f) / (w * (2.43f * w + 0.59f) + 0.14f);
        return Math.min(x * (2.51f * x + 0.03f) / (x * (2.43f * x + 0.59f) + 0.14f) / top, 1f);
    }

    /** Scales a tint so that it changes hue but not brightness. */
    public static void equalLuma(float[] rgb) {
        float scale = 1f / Math.max(luma(rgb[0], rgb[1], rgb[2]), 0.0001f);
        for (int i = 0; i < 3; i++) rgb[i] *= scale;
    }

    public static float mix(float a, float b, float t) { return a + (b - a) * t; }
}
