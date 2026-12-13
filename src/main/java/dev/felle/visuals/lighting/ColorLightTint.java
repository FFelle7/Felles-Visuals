package dev.felle.visuals.lighting;

import dev.felle.visuals.FellesVisualsClient;

/**
 * Colours terrain vertices while chunks are meshed (called from mesher threads). Each vertex takes the RGB
 * block light in front of its face and is tinted toward that colour in proportion to how much block light
 * (not sunlight) lights it, so lamp-lit spots take the lamp's colour and daylight stays untouched.
 */
public final class ColorLightTint {
    private static final ThreadLocal<int[]> ORIGIN = ThreadLocal.withInitial(() -> new int[] {0, 0, 0, 0});

    private ColorLightTint() {}

    /** The mesher starts a section at this block origin (world coordinates). */
    public static void begin(int x, int y, int z) {
        int[] origin = ORIGIN.get();
        origin[0] = x; origin[1] = y; origin[2] = z; origin[3] = 1;
    }

    public static void end() { ORIGIN.get()[3] = 0; }

    /**
     * Tints one quad in place. Positions are section-local floats; colours are ABGR; light is the vanilla
     * packed lightmap value (block << 4 | sky << 20).
     */
    public static void tintQuad(float[] xs, float[] ys, float[] zs, int[] colors, int[] lights) {
        int[] origin = ORIGIN.get();
        if (origin[3] == 0 || !FellesVisualsClient.settings().coloredLights) return;
        float strength = FellesVisualsClient.settings().coloredLightStrength;
        // Face normal from the quad, to sample the air just in front of it.
        float ax = xs[1] - xs[0], ay = ys[1] - ys[0], az = zs[1] - zs[0], bx = xs[2] - xs[0], by = ys[2] - ys[0], bz = zs[2] - zs[0];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1e-6f) { nx /= len; ny /= len; nz /= len; }
        for (int v = 0; v < 4; v++) {
            int block = (lights[v] >> 4) & 15, sky = (lights[v] >> 20) & 15;
            if (block == 0) continue;
            int rgb = sample(origin[0] + xs[v] + nx * 0.5f, origin[1] + ys[v] + ny * 0.5f, origin[2] + zs[v] + nz * 0.5f);
            if (rgb == 0) continue;
            int r = rgb & 15, g = (rgb >> 4) & 15, b = (rgb >> 8) & 15;
            int max = Math.max(r, Math.max(g, b));
            if (max == 0) continue;
            // How much this vertex is lit by block light rather than the sky.
            float weight = (float) Math.pow(block / 15f, 0.75) * (1f - 0.55f * sky / 15f) * Math.min(1.5f, strength) * 0.85f;
            float fr = 1f - (1f - r / (float) max) * weight, fg = 1f - (1f - g / (float) max) * weight, fb = 1f - (1f - b / (float) max) * weight;
            colors[v] = scale(colors[v], fr, fg, fb);
        }
    }

    /** Smooth sample: the nearest block's colour, blended with its neighbours along the dominant axes. */
    private static int sample(float x, float y, float z) {
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        int r = 0, g = 0, b = 0, n = 0;
        for (int dx = 0; dx <= 1; dx++)
            for (int dz = 0; dz <= 1; dz++) {
                int value = combined(bx - (x - bx < 0.5f ? 1 : 0) + dx, by, bz - (z - bz < 0.5f ? 1 : 0) + dz);
                if (value == 0) continue;
                r += value & 15; g += (value >> 4) & 15; b += (value >> 8) & 15; n++;
            }
        if (n == 0) return combined(bx, by, bz);
        return Math.round(r / (float) n) | Math.round(g / (float) n) << 4 | Math.round(b / (float) n) << 8;
    }

    /** Static coloured light and coloured dynamic light, per channel the stronger of the two. */
    private static int combined(int x, int y, int z) {
        int a = ColorLightField.at(x, y, z), b = DynamicLights.colorAt(x, y, z);
        if (b == 0) return a;
        if (a == 0) return b;
        return Math.max(a & 15, b & 15) | Math.max((a >> 4) & 15, (b >> 4) & 15) << 4 | Math.max((a >> 8) & 15, (b >> 8) & 15) << 8;
    }

    /** Multiplies an ABGR colour's RGB channels. */
    static int scale(int abgr, float fr, float fg, float fb) {
        int r = Math.round((abgr & 255) * fr), g = Math.round(((abgr >> 8) & 255) * fg), b = Math.round(((abgr >> 16) & 255) * fb);
        return (abgr & 0xFF000000) | Math.min(255, b) << 16 | Math.min(255, g) << 8 | Math.min(255, r);
    }
}
