package dev.felle.visuals.nativeshader;

import java.nio.ByteBuffer;
import org.joml.Matrix4fc;

/**
 * The shader parameter block in the order of native_shader_data.glsl. One preallocated array of floats: every member is
 * a mat4 or vec4, so std140 has no padding and both backends read the same bytes.
 */
public final class NativeShaderFrame {
    public static final int INVERSE = 0, FRAME = 16, SUN_DIR = 20, KEY = 24, FILL = 28, SHADOW = 32, HORIZON = 36, ZENITH = 40,
        HAZE = 44, OCCLUSION = 48, HAND = 52, TONE = 56, GLOW = 60, SUN_SCREEN = 64, WATER = 68, WATER_STILL = 72, WATER_FLOW = 76,
        CAMERA = 80, COOL_LIGHTS = 84, COOL_COLORS = 100, FORWARD = 116, LAGOON = 132, GRADE = 136,
        DIVE = 140, SWAY = 144, SWAY_KINDS = 148, SWAY_RECTS = 152, SWAY_COUNT = 32, FLOATS = SWAY_RECTS + 4 * SWAY_COUNT, BYTES = FLOATS * Float.BYTES, COOL_COUNT = 4;

    public final float[] values = new float[FLOATS];

    public NativeShaderFrame() { neutral(); }

    /** What Better Shadows sees while the module is off: every tint is white and every strength zero. */
    public void neutral() {
        java.util.Arrays.fill(values, 0f);
        for (int i = 0; i < 16; i += 5) values[INVERSE + i] = values[FORWARD + i] = 1f;
        put(FRAME, 1, 1, 0, 1);
        put(SUN_DIR, 0, 1, 0, 0);
        put(KEY, 1, 1, 1, 0);
        put(FILL, 1, 1, 1, 0);
        put(SHADOW, 1, 1, 1, 0);
        put(TONE, 1, 1, 1, 0);
        put(GRADE, 0, 0, 1, 0);
        // An empty rectangle no texture coordinate can be inside.
        put(WATER_STILL, 2, 2, -1, -1);
        put(WATER_FLOW, 2, 2, -1, -1);
    }

    public void put(int at, float x, float y, float z, float w) {
        values[at] = x; values[at + 1] = y; values[at + 2] = z; values[at + 3] = w;
    }

    public void put(int at, float[] rgb, float w) { put(at, rgb[0], rgb[1], rgb[2], w); }

    public void inverse(Matrix4fc matrix) { matrix.get(values, INVERSE); }
    public void forward(Matrix4fc matrix) { matrix.get(values, FORWARD); }

    /** One bad number would spread over the screen through the blur, so it never leaves the processor. */
    public boolean finite() {
        for (float value : values) if (!Float.isFinite(value)) return false;
        return true;
    }

    public void write(ByteBuffer bytes) {
        for (float value : values) bytes.putFloat(value);
    }
}
