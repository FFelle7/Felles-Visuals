package dev.felle.visuals;

import java.util.Arrays;
import java.util.List;

/**
 * Colour presets of the recolourable skies, and the single place their colours live: the sky shader receives the worn
 * one as uniforms, world fog takes its horizon, and back gear reads it for "Match sky". Colours are on-screen RGB, so
 * they can be picked straight from a reference picture.
 *
 * <p>The four shape numbers mean something different for each sky:
 * <ul>
 * <li>Eclipse: disc radius (radians), corona reach, ring squash, ring roll (radians)
 * <li>Singularity: unused (every palette shares one composition)
 * <li>Ringed World: planet radius (radians), ring squash, ring roll (radians), aurora strength
 * <li>Cosmic Vortex: squash (1 round, below 0.45 a torn rift), twist, arm count, roll (radians)
 * <li>Inferno: eye radius (radians), twist, arm count, cloud edge contrast
 * </ul>
 *
 * <p>A palette with no owner is a reserved hook for a future sky and is never offered.
 */
public enum SkyPalette {
    //                owner, label,            core,     glow,     accent,   deep,     horizon,  second gas, shape a, b, c, d, traits
    ECLIPSE_SILVER(SkyStyle.ECLIPSE, "Silver",       0xF0F4FF, 0xC9D4E8, 0x5A6A8A, 0x080A12, 0x0D1014, 0x404858, 0.100f, 1.00f, 0.28f, -0.35f, Trait.SHIPPED),
    ECLIPSE_SOLAR(SkyStyle.ECLIPSE, "Solar",         0xFFEBB0, 0xFF9C22, 0xB5651D, 0x140C07, 0x885432, 0x5A2A10, 0.120f, 1.60f, 0.26f, -0.38f, Trait.RINGED),
    ECLIPSE_CRIMSON(SkyStyle.ECLIPSE, "Crimson",     0xFFD27A, 0xFF3A18, 0x8E1A14, 0x16070A, 0x721E19, 0x5A1420, 0.140f, 1.70f, 0.22f, -0.20f, 0),
    ECLIPSE_VIOLET(SkyStyle.ECLIPSE, "Violet",       0xF2E8FF, 0xC29CE4, 0x6E4E96, 0x0B0A1C, 0x3D2E59, 0x3C2C48, 0.062f, 2.40f, 0.30f, -0.30f, 0),
    ECLIPSE_CYAN(SkyStyle.ECLIPSE, "Cyan violet",    0xE8F8FF, 0x74C8EA, 0xA468D4, 0x090D20, 0x172640, 0x54387A, 0.108f, 1.20f, 0.27f, -0.36f, Trait.RINGED),

    HOLE_EMBER(SkyStyle.SINGULARITY, "Ember",        0xFFE0C0, 0xFF7A22, 0x5A2EA0, 0x050308, 0x0D1014, 0x402870, 1.00f, 0.00f, 0f, 0f, Trait.SHIPPED),
    HOLE_CYAN(SkyStyle.SINGULARITY, "Nebula",        0xF2EAFF, 0xB84DFF, 0x3CF2FF, 0x070A18, 0x162946, 0x121830, 1.00f, 0.00f, 0f, 0f, 0),
    HOLE_GOLDEN(SkyStyle.SINGULARITY, "Solar",       0xFFF4D8, 0xD97218, 0xFFD478, 0x0D0906, 0x152640, 0x1F1712, 1.00f, 0.00f, 0f, 0f, 0),
    HOLE_CRIMSON(SkyStyle.SINGULARITY, "Crimson",    0xFFE8D2, 0xD0303A, 0xFF7A2A, 0x0C0406, 0x471A24, 0x26101A, 1.00f, 0.00f, 0f, 0f, 0),

    RING_EMBER(SkyStyle.RINGED_PLANET, "Ember",      0xFFE27A, 0xFF6A1C, 0xB83622, 0x120A0C, 0x643128, 0x70345C, 0.135f, 0.30f, 0.36f, 0f, 0),
    RING_EMERALD(SkyStyle.RINGED_PLANET, "Emerald",  0xD8FFB0, 0x4CE06A, 0x1FA58A, 0x06121A, 0x21826F, 0x24587C, 0.135f, 0.30f, 0.36f, 0f, Trait.MUTED),
    RING_GOLDEN(SkyStyle.RINGED_PLANET, "Golden",    0xFFF3C0, 0xF0C050, 0x3E8CA0, 0x14110C, 0xAC906E, 0x2A6680, 0.135f, 0.30f, 0.36f, 0f, 0),
    RING_TURQUOISE(SkyStyle.RINGED_PLANET, "Turquoise", 0xD6FFF6, 0x3FD8C8, 0x2F9E6A, 0x06101C, 0x296F8D, 0x20508C, 0.135f, 0.30f, 0.36f, 0f, 0),
    RING_FROST(SkyStyle.RINGED_PLANET, "Frost",      0xF6FFFF, 0xBCE2FF, 0x6A9CD0, 0x081230, 0xAFC7E4, 0x56699E, 0.360f, 0.28f, 0.34f, 1f, 0),

    VORTEX_AZURE(SkyStyle.COSMIC_VORTEX, "Azure",    0xE8FCFF, 0x45D4EE, 0x1C58B4, 0x030A1C, 0x106281, 0x1C5660, 0.88f, 3.0f, 3f, 0.00f, 0),
    VORTEX_GOLD(SkyStyle.COSMIC_VORTEX, "Golden rift", 0xFFF6D8, 0xFFB040, 0xB04A28, 0x100A08, 0x805030, 0x6A2430, 0.60f, 1.8f, 2f, 0.55f, Trait.FLARE),
    VORTEX_AMETHYST(SkyStyle.COSMIC_VORTEX, "Amethyst", 0xFFD0FF, 0xB050C4, 0x4C3894, 0x0C0818, 0x3F305A, 0x564660, 0.32f, 1.0f, 2f, 0.55f, 0),

    VORTEX_VIOLET(SkyStyle.COSMIC_VORTEX, "Violet", 0xFFE7FF, 0xC478F9, 0x8148C4, 0x0B081C, 0x392953, 0x4C3268, 0.88f, 3.2f, 3f, 0f, 0),
    VORTEX_PRISMATIC(SkyStyle.COSMIC_VORTEX, "Prismatic", 0xE2FFFF, 0x68E6EE, 0xD778DD, 0x090D1E, 0x1B2941, 0x4EAC87, 0.76f, 3f, 3f, 0.4f, 0),

    INFERNO_FIRESTORM(SkyStyle.INFERNO, "Firestorm", 0xFFE6A8, 0xFF7414, 0xAE2A0C, 0x1E0808, 0x972A13, 0x54342C, 0.15f, 3.0f, 3f, 1.0f, 0),
    /** The Brimstone Crags hook, worn on the Inferno silhouette. */
    INFERNO_BRIMSTONE(SkyStyle.INFERNO, "Brimstone", 0xFFC0E0, 0xF02860, 0x7A0E3C, 0x14040C, 0x761534, 0x3C1830, 0.15f, 3.4f, 4f, 1.15f, 0),

    // Reserved hooks: give one an owner (a new, appended SkyStyle) to offer it.
    HALLOW_PRISM(null, "Hallow",                     0xFFFFFF, 0xFF8AD8, 0x6FD8FF, 0x2A1E5A, 0xC8A8E8, 0x9AB0FF, 0f, 0f, 0f, 0f, 0),
    ABYSSAL_VENT(null, "Abyssal vent",               0xC8FFE8, 0x20D8A8, 0x0C5C6E, 0x010508, 0x052A30, 0x103848, 0f, 0f, 0f, 0f, 0);

    /** Bits of the shader's PaletteHorizon.w; they must match premium_sky.fsh. */
    public static final int FLAG_REPAINT = 1, FLAG_RING = 2, FLAG_EYE = 4, FLAG_FLARE = 8, FLAG_MUTED = 16;
    /** Floats in the shader's six palette vec4s. */
    public static final int UNIFORM_FLOATS = 24;

    /** Properties of a preset; a holder class so the constants above can name them. */
    private static final class Trait {
        /** The sky's own shipped rendering: drawn exactly as before, the colours only feed cosmetics and swatches. */
        static final int SHIPPED = 1, FLARE = 2;
        /** A ringed world with a softer surface and a wisp of cloud across its lower limb. */
        static final int MUTED = 4;
        /** An eclipse preset whose signature look carries luminous planetary rings by default. */
        static final int RINGED = 8;
    }

    public final SkyStyle owner;
    public final String label;
    public final int core, glow, accent, deep, horizon, cloud;
    private final float a, b, c, d;
    private final int traits;

    SkyPalette(SkyStyle owner, String label, int core, int glow, int accent, int deep, int horizon, int cloud,
               float a, float b, float c, float d, int traits) {
        this.owner = owner;
        this.label = label;
        this.core = core;
        this.glow = glow;
        this.accent = accent;
        this.deep = deep;
        this.horizon = horizon;
        this.cloud = cloud;
        this.a = a;
        this.b = b;
        this.c = c;
        this.d = d;
        this.traits = traits;
    }

    /** Whether the sky is repainted in these colours, rather than drawn as it shipped. */
    public boolean repaints() { return (traits & Trait.SHIPPED) == 0; }

    /** The presets a sky offers, in order; the first is its default. Empty for skies without presets. */
    private static final java.util.Map<SkyStyle, List<SkyPalette>> BY_STYLE = Arrays.stream(values())
        .filter(p -> p.owner != null).collect(java.util.stream.Collectors.groupingBy(p -> p.owner,
            () -> new java.util.EnumMap<>(SkyStyle.class), java.util.stream.Collectors.toUnmodifiableList()));

    public static List<SkyPalette> of(SkyStyle style) {
        return BY_STYLE.getOrDefault(style, List.of());
    }

    /** The named preset if it belongs to {@code style}, else the sky's default; null for skies without presets. */
    public static SkyPalette chosen(SkyStyle style, String name) {
        List<SkyPalette> choices = of(style);
        for (SkyPalette p : choices) if (p.name().equals(name)) return p;
        return choices.isEmpty() ? null : choices.getFirst();
    }

    /** The horizon colour, which world fog takes so distant terrain fades into the sky. */
    public float[] horizonColor() { return new float[] {channel(horizon, 16), channel(horizon, 8), channel(horizon, 0)}; }

    /** The shader's PaletteCore, Glow, Accent, Deep, Horizon and Cloud; all zero for skies without presets. */
    public static float[] uniforms(SkyPalette p, boolean eclipseRing, boolean infernoEye) {
        float[] out = new float[UNIFORM_FLOATS];
        if (p == null) return out;
        int flags = p.repaints() ? FLAG_REPAINT : 0;
        if (p.owner == SkyStyle.ECLIPSE && (eclipseRing || (p.traits & Trait.RINGED) != 0)) flags |= FLAG_RING;
        if (p.owner == SkyStyle.INFERNO && infernoEye) flags |= FLAG_EYE;
        if ((p.traits & Trait.FLARE) != 0) flags |= FLAG_FLARE;
        if ((p.traits & Trait.MUTED) != 0) flags |= FLAG_MUTED;
        put(out, 0, p.core, p.a);
        put(out, 4, p.glow, p.b);
        put(out, 8, p.accent, p.c);
        put(out, 12, p.deep, p.d);
        put(out, 16, p.horizon, flags);
        put(out, 20, p.cloud, 0f);
        return out;
    }

    private static void put(float[] out, int at, int rgb, float w) {
        out[at] = channel(rgb, 16);
        out[at + 1] = channel(rgb, 8);
        out[at + 2] = channel(rgb, 0);
        out[at + 3] = w;
    }

    private static float channel(int rgb, int shift) { return (rgb >> shift & 0xFF) / 255f; }

    /**
     * {body, glow} colours for cosmetics that follow the worn sky, or null when the sky has none of its own and the
     * cosmetic keeps its defaults.
     */
    public static int[] matchColors(SkySettings s) {
        SkyPalette p = s.palette(s.style);
        if (p != null) return new int[] {mix(p.deep, p.accent, 0.45f), p.glow};
        return switch (s.style) {
            case NEBULA -> hued(s.nebulaHue, s.nebulaSaturation);
            case CAUSTICS -> hued(s.causticsHue, s.causticsSaturation);
            case LIGHTNING -> hued(s.lightningHue, s.lightningSaturation);
            case GALAXY -> new int[] {0x221A3C, 0xB39CFF};
            case SAKURA -> new int[] {0x4A2038, 0xFF9EC4};
            case AZURE -> new int[] {0x1B3A66, 0x8FD8FF};
            case AFTERGLOW -> new int[] {0x3A2250, 0xFF9EC4};
            case OVERCAST -> new int[] {0x2A303C, 0xAFC0D8};
            case DAYBREAK -> new int[] {0x14404A, 0xCFF08A};
            case TWILIGHT -> new int[] {0x1C1E50, 0xF08FC8};
            case POLAR_NIGHT -> new int[] {0x0C1E48, 0x4FC8FF};
            default -> null;
        };
    }

    private static int[] hued(float hue, float saturation) {
        float s = Math.clamp(0.65f * saturation, 0f, 1f);
        return new int[] {hsv(hue, s, 0.28f), hsv(hue, s, 1f)};
    }

    private static int hsv(float degrees, float saturation, float value) {
        float h = ((degrees % 360f) + 360f) % 360f / 60f;
        int sector = (int) h;
        float f = h - sector, p = value * (1 - saturation), q = value * (1 - saturation * f), t = value * (1 - saturation * (1 - f));
        float r, g, b;
        switch (sector) {
            case 0 -> { r = value; g = t; b = p; }
            case 1 -> { r = q; g = value; b = p; }
            case 2 -> { r = p; g = value; b = t; }
            case 3 -> { r = p; g = q; b = value; }
            case 4 -> { r = t; g = p; b = value; }
            default -> { r = value; g = p; b = q; }
        }
        return Math.round(r * 255) << 16 | Math.round(g * 255) << 8 | Math.round(b * 255);
    }

    /** {@code from} moved {@code t} of the way to {@code to}, per channel. */
    public static int mix(int from, int to, float t) {
        int out = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = from >> shift & 0xFF, b = to >> shift & 0xFF;
            out |= Math.round(a + (b - a) * t) << shift;
        }
        return out;
    }
}
