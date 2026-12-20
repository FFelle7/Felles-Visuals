package dev.felle.visuals;

/**
 * North-facing compositions. Focus is measured in fractions of the original 16:9 canvas,
 * radius in fractions of its width. The shader works in square units around that point.
 * The file can be shared by different colourways. Only the active one needs to be resident.
 */
public enum SkyArt {
    SOLAR("eclipse_solar", .592f, .403f, .068f, Effect.RING),
    CYAN("eclipse_cyan", .592f, .403f, .068f, Effect.RING),
    VIOLET("eclipse_violet", .585f, .328f, .022f, Effect.STILL),
    CRIMSON("eclipse_crimson", .500f, .385f, .069f, Effect.STILL),
    GOLDEN_HOLE("hole_golden", .527f, .288f, .046f, Effect.STILL),
    BLUE_HOLE("hole_golden", .527f, .288f, .046f, Effect.BLUE),
    RED_HOLE("hole_golden", .527f, .288f, .046f, Effect.RED),
    EMBER("ring_ember", .592f, .403f, .068f, Effect.STILL),
    EMERALD("ring_emerald", .592f, .403f, .068f, Effect.STILL),
    GOLD("ring_golden", .592f, .403f, .068f, Effect.STILL),
    TURQUOISE("ring_turquoise", .592f, .403f, .068f, Effect.STILL),
    FROST("ring_frost", .509f, .431f, .086f, Effect.ICE),
    AZURE("vortex_azure", .508f, .243f, .060f, Effect.SPIN),
    FLARE("vortex_gold", .587f, .242f, .050f, Effect.FLARE),
    RIFT("vortex_amethyst", .499f, .217f, .065f, Effect.STILL),
    SPIRAL("vortex_violet", .592f, .292f, .066f, Effect.SPIN),
    PRISM("vortex_prismatic", .592f, .402f, .072f, Effect.SPIN),
    INFERNO("inferno", .570f, .208f, .090f, Effect.SPIN),
    STORM("firestorm", .500f, .320f, .100f, Effect.STILL),
    BRIMSTONE("inferno", .570f, .208f, .090f, Effect.BRIMSTONE),
    ASH("firestorm", .500f, .320f, .100f, Effect.BRIMSTONE),
    NEBULA("nebula", .610f, .280f, .105f, Effect.STILL);

    // PaletteCloud.w in premium_sky.fsh. Zero selects the procedural fallback.
    private static class Effect {
        static final int STILL = 1, RING = 2, ICE = 3, SPIN = 4, FLARE = 5, BLUE = 6, RED = 7, BRIMSTONE = 8;
    }

    public final String path;
    private final float x, y, radius;
    private final int effect;

    SkyArt(String file, float x, float y, float radius, int effect) {
        this.path = "textures/sky/art/" + file + ".jpg";
        this.x = x;
        this.y = y;
        this.radius = radius;
        this.effect = effect;
    }

    public static boolean supports(SkyStyle style) {
        return switch (style) {
            case NEBULA, ECLIPSE, SINGULARITY, INFERNO, RINGED_PLANET, COSMIC_VORTEX -> true;
            default -> false;
        };
    }

    public static SkyArt forSky(SkyStyle style, SkyPalette preset, boolean eye) {
        if (style == SkyStyle.NEBULA) return NEBULA;
        if (preset == null || preset.owner != style) return null;
        return switch (preset) {
            case ECLIPSE_SOLAR -> SOLAR;
            case ECLIPSE_CRIMSON -> CRIMSON;
            case ECLIPSE_VIOLET -> VIOLET;
            case ECLIPSE_CYAN -> CYAN;
            case HOLE_GOLDEN -> GOLDEN_HOLE;
            case HOLE_CYAN -> BLUE_HOLE;
            case HOLE_CRIMSON -> RED_HOLE;
            case RING_EMBER -> EMBER;
            case RING_EMERALD -> EMERALD;
            case RING_GOLDEN -> GOLD;
            case RING_TURQUOISE -> TURQUOISE;
            case RING_FROST -> FROST;
            case VORTEX_AZURE -> AZURE;
            case VORTEX_GOLD -> FLARE;
            case VORTEX_AMETHYST -> RIFT;
            case VORTEX_VIOLET -> SPIRAL;
            case VORTEX_PRISMATIC -> PRISM;
            case INFERNO_FIRESTORM -> eye ? INFERNO : STORM;
            case INFERNO_BRIMSTONE -> eye ? BRIMSTONE : ASH;
            default -> null;
        };
    }

    /** Match the turquoise horizon to the hue slider, including the softer violet of older configs. */
    public static float[] nebulaFog(float hue, float saturation) {
        float violet = Math.max(0f, 1f - Math.abs(hue - 265f) / 65f);
        float value = .453f - .088f * violet;
        float chroma = value * (.75f - .24f * violet);
        float[] rgb = new float[3];
        for (int i = 0; i < 3; i++) {
            float t = (hue / 60f + 6f - 2f * i) % 6f;
            rgb[i] = value - chroma * Math.clamp(2f - Math.abs(t - 3f), 0f, 1f);
        }
        float luma = rgb[0] * .299f + rgb[1] * .587f + rgb[2] * .114f;
        for (int i = 0; i < 3; i++) rgb[i] = Math.clamp(luma + (rgb[i] - luma) * saturation, 0f, 1f);
        return rgb;
    }

    /** Replace the procedural shape only when the GPU has the artwork. Preserve all colour and switch bits. */
    public void apply(float[] palette) {
        palette[3] = x;
        palette[7] = y;
        palette[11] = radius;
        palette[23] = effect;
    }
}
