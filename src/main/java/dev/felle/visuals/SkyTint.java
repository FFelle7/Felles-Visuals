package dev.felle.visuals;

/**
 * Colour presets for the Nebula and Caustics skies. The shader rotates the sky's hue and scales its
 * saturation, so the light and dark structure stays intact. A NaN hue means the style's own colour.
 */
public enum SkyTint {
    ORIGINAL("Original", Float.NaN, 1f, 0),
    GRAY("Gray", Float.NaN, 0f, 0x8A8F98),
    PINK("Pink", 325f, 1f, 0xFF6FB5),
    RED("Red", 355f, 1.1f, 0xE8474F),
    AMBER("Amber", 35f, 1.1f, 0xF2A33A),
    GREEN("Green", 140f, 1f, 0x3FD98A),
    BLUE("Blue", 220f, 1f, 0x4C8DFF),
    VIOLET("Violet", 275f, 1f, 0x9B6BFF),
    TURQUOISE("Turquoise", 186f, 1f, 0x41DFDE);

    public final String label;
    public final float hue, saturation;
    public final int swatch;

    SkyTint(String label, float hue, float saturation, int swatch) {
        this.label = label;
        this.hue = hue;
        this.saturation = saturation;
        this.swatch = swatch;
    }

    /** Hue (degrees) this preset sets for a style whose own colour sits at {@code baseHue}. */
    public float hueFor(float baseHue) { return Float.isNaN(hue) ? baseHue : hue; }

    /** The preset matching a hue/saturation pair, or -1 for a custom colour. */
    public static int matching(float hue, float saturation, float baseHue) {
        for (SkyTint tint : values())
            if (Math.abs(tint.hueFor(baseHue) - hue) < 0.5f && Math.abs(tint.saturation - saturation) < 0.01f) return tint.ordinal();
        return -1;
    }

    /** Hue shift in turns and saturation for the shader, relative to the style's own colour. */
    public static float[] shaderTint(float hue, float saturation, float baseHue) {
        return new float[] {(hue - baseHue) / 360f, saturation};
    }
}
