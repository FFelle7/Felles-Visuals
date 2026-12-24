package dev.felle.visuals.nativeshader;

import static dev.felle.visuals.nativeshader.NativeShaderMath.*;

/**
 * How daylight changes colour from dawn to midnight. Direct light turns warm while the light left in shadow stays the
 * cool colour of the sky. All tints have the brightness of white, so no hour becomes easier or harder to see in.
 */
public final class LightingCurve {
    /** The sunlight share SunShadows removes in full daylight; the shade tint is solved for it. */
    public static final float SHADOW_CONTRAST = 0.65f;

    private static final float[] NOON = {1.05f, 1.00f, 0.92f}, DAWN = {1.26f, 0.94f, 0.80f}, DUSK = {1.38f, 0.92f, 0.60f}, NIGHT = {0.74f, 0.90f, 1.30f};
    private static final float[] DAY_SHADE = {0.84f, 0.98f, 1.26f}, GOLDEN_SHADE = {0.90f, 0.92f, 1.40f}, NIGHT_SHADE = {0.68f, 0.90f, 1.40f};

    /** Results of the last {@link #update}. The arrays are reused, never replaced. */
    public final float[] key = {1, 1, 1}, fill = {1, 1, 1}, shadow = {1, 1, 1};
    /** 0 at night and 1 in daylight; how golden the hour is. */
    public float day, golden;

    /**
     * @param height sine of the sun's elevation: 1 at noon, 0 on the horizon, -1 at midnight
     * @param morning 1 while the sun rises in the east, -1 while it sets
     * @param rain 0 for a clear sky, 1 for full rain
     */
    public void update(float height, float morning, float rain, float warmth, float coolShade) {
        update(height, morning, rain, warmth, coolShade, SHADOW_CONTRAST);
    }

    /** @param contrast share of the sunlight missing in shade, whatever {@link #SHADOW_CONTRAST} the shadow map applies */
    public void update(float height, float morning, float rain, float warmth, float coolShade, float contrast) {
        day = ramp(height, -0.12f, 0.20f);
        golden = ramp(height, -0.14f, 0.05f) * (1f - ramp(height, 0.10f, 0.55f));
        // Clouds scatter the colour away.
        float clear = 1f - 0.75f * Math.clamp(rain, 0f, 1f);
        float dawn = ramp(morning, -0.6f, 0.6f);
        for (int i = 0; i < 3; i++) {
            float direct = mix(mix(NIGHT[i], NOON[i], day), mix(DUSK[i], DAWN[i], dawn), golden);
            float shade = mix(mix(NIGHT_SHADE[i], DAY_SHADE[i], day), GOLDEN_SHADE[i], golden);
            key[i] = 1f + (direct - 1f) * warmth * clear;
            fill[i] = 1f + (shade - 1f) * coolShade * clear;
        }
        equalLuma(key);
        equalLuma(fill);
        // Shade starts as warm light with a share removed. Solve for the share that leaves the fill colour behind:
        // key * (1 - contrast * shadow) = key * (1 - contrast) * wanted.
        for (int i = 0; i < 3; i++) shadow[i] = Math.clamp(fill[i] / Math.max(key[i], 0.05f), 0.45f, 1.9f);
        float scale = 1f / Math.max(luma(key[0] * shadow[0], key[1] * shadow[1], key[2] * shadow[2]), 0.0001f);
        for (int i = 0; i < 3; i++)
            shadow[i] = Math.clamp((1f - (1f - contrast) * shadow[i] * scale) / SHADOW_CONTRAST, 0f, 1f / SHADOW_CONTRAST);
    }

    /** Amber for dim block light. Vanilla fades to white near the source by itself. */
    public static void warmLamps(float warmth, float[] into) {
        into[0] = mix(1f, 1.10f, warmth);
        into[1] = mix(1f, 0.99f, warmth);
        into[2] = mix(1f, 0.74f, warmth);
        equalLuma(into);
    }
}
