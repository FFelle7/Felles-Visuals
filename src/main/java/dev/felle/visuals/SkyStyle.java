package dev.felle.visuals;

import java.util.Arrays;
import java.util.List;

/** Sky looks. The shader selects by ordinal, so new styles are only ever appended; retired ones stay as placeholders. */
public enum SkyStyle {
    NATURAL("Natural", "A real sun and moon: blue days, golden hours, twilight and starry nights"),
    /** Retired: Norrland carries the aurora now. Kept so ordinals and old configs still resolve. */
    AURORA("Aurora", "Retired"),
    COSMIC("Cosmic", "A soft Milky Way band with dark dust lanes over a quiet, deep-navy night"),
    GALAXY("Galaxy", "A distant ringed planet over a navy sky with lavender dust"),
    NEBULA("Nebula", "Banks of violet and blue gas lit by a knot of young stars, with comets and a river of starlight"),
    CAUSTICS("Caustics", "Rippling underwater light across a teal sky"),
    SAKURA("Sakura", "Pink horizons, lilac skies and spring clouds for the sakura arena"),
    ECLIPSE("Eclipse", "A total eclipse: a thin silver corona with fine rays over a silver-blue horizon"),
    SOLSTICE("Solstice", "Golden hour: a low warm sun, gold-edged clouds and a honey-to-blue sky"),
    LIGHTNING("Lightning", "Electric veins across a dark storm sky"),
    WINTER("Norrland", "A northern Swedish winter: a sun that only skims the horizon, rose-lilac haze and northern lights"),
    SINGULARITY("Singularity", "A black hole: a photon ring and a glowing accretion disc bending the stars around it"),
    AZURE("Azure", "A deep blue summer day with wind-swept white cirrus over a pale cyan horizon"),
    AFTERGLOW("Afterglow", "Rose-pink days and peach-lit clouds fading into a violet, starry night"),
    OVERCAST("Overcast", "A continuous ceiling of dark slate clouds fading into a grey horizon"),
    DAYBREAK("Daybreak", "A teal dawn with long green-gold cloud ribbons along the horizon"),
    TWILIGHT("Twilight", "Indigo dusk fading to pink at the horizon, with pink-lit wisps"),
    POLAR_NIGHT("Polar Night", "A deep blue night with blue aurora ribbons and moonlit clouds"),
    INFERNO("Inferno", "A firestorm: smoky clouds lit by a churning eye of fire, with embers, red lightning and a glowing haze"),
    RINGED_PLANET("Ringed World", "A vast ringed planet sinking into the haze, among banks of lit gas or under northern lights"),
    COSMIC_VORTEX("Cosmic Vortex", "A torn spiral of plasma deep in a storm of nebula, with comets and faint lightning");

    private static final List<SkyStyle> CHOICES = Arrays.stream(values()).filter(SkyStyle::selectable).toList();

    public final String label;
    public final String description;
    SkyStyle(String label, String description) { this.label = label; this.description = description; }
    /** Retired skies keep their place in the list so ordinals and old configs still resolve. */
    public boolean selectable() {
        return this != NATURAL && this != AURORA && this != COSMIC && this != SOLSTICE && this != WINTER;
    }
    /**
     * Space and fantasy skies have no weather of their own: no white clouds across a nebula, a galaxy, an eclipse
     * or a black hole.
     */
    public boolean hasClouds() {
        return this != NEBULA && this != COSMIC && this != GALAXY && this != ECLIPSE && this != CAUSTICS && this != LIGHTNING
            && this != SINGULARITY && this != INFERNO && this != RINGED_PLANET && this != COSMIC_VORTEX;
    }
    /** Scenes of the night sky: they look the same at every hour instead of fading into a blue day. */
    public boolean nightOnly() {
        return switch (this) {
            case COSMIC, GALAXY, NEBULA, CAUSTICS, LIGHTNING, ECLIPSE, SINGULARITY, INFERNO, RINGED_PLANET, COSMIC_VORTEX -> true;
            default -> false;
        };
    }
    /** The painted skies (Azure to Polar Night): own colours for day, dusk and night, painted clouds and volumetric ones. */
    public boolean painted() { return ordinal() >= AZURE.ordinal() && ordinal() <= POLAR_NIGHT.ordinal(); }
    /** The moon is drawn (an eclipse, a black hole, the ringed world and the vortex have none). */
    public boolean hasMoon() { return this != ECLIPSE && this != SINGULARITY && this != RINGED_PLANET && this != COSMIC_VORTEX; }
    /** Thin cirrus keeps its screen-pixel filaments. Billows and aurora share a hemispherical cache. */
    public boolean usesSkyLayer(float coverage) {
        return this == WINTER || this == AURORA || hasClouds() && coverage > 0.001f || painted() && this != DAYBREAK && this != TWILIGHT;
    }
    /** Skies that look the same at every hour of the world. */
    public boolean fixedLook() { return nightOnly(); }
    /**
     * Display-space colour of this sky's horizon, which world fog takes so distant terrain fades into it; null for
     * skies that follow world time and keep the world's own fog. Lightning's is recoloured by its hue setting.
     */
    public float[] fogColor() {
        return switch (this) {
            case COSMIC, GALAXY, CAUSTICS, ECLIPSE, SINGULARITY -> new float[] {0.050f, 0.062f, 0.078f};
            // The violet haze along the foot of the nebula (recoloured by its hue setting).
            case NEBULA -> new float[] {0.133f, 0.133f, 0.282f};
            case LIGHTNING -> new float[] {0.240f, 0.165f, 0.440f};
            // The palette skies: their default preset's horizon (a worn preset overrides it).
            case INFERNO, RINGED_PLANET, COSMIC_VORTEX -> SkyPalette.chosen(this, null).horizonColor();
            default -> null;
        };
    }
    /** Horizon colour at a sun height (-1 to 1) for skies that follow the hour; null for night-only ones. */
    public float[] fogColor(float sunY) {
        if (nightOnly()) return fogColor();
        float[][] hours = switch (this) {
            case AZURE -> new float[][] {{0.76f, 0.94f, 1.00f}, {0.93f, 0.66f, 0.54f}, {0.07f, 0.15f, 0.30f}};
            case AFTERGLOW -> new float[][] {{1.00f, 0.75f, 0.80f}, {0.88f, 0.56f, 0.52f}, {0.50f, 0.20f, 0.38f}};
            case OVERCAST -> new float[][] {{0.34f, 0.39f, 0.47f}, {0.66f, 0.58f, 0.62f}, {0.10f, 0.13f, 0.19f}};
            case DAYBREAK -> new float[][] {{0.66f, 0.88f, 0.86f}, {0.71f, 0.88f, 0.57f}, {0.06f, 0.20f, 0.24f}};
            case TWILIGHT -> new float[][] {{0.74f, 0.76f, 0.96f}, {0.66f, 0.42f, 0.68f}, {0.15f, 0.12f, 0.32f}};
            case POLAR_NIGHT -> new float[][] {{0.64f, 0.82f, 0.96f}, {0.62f, 0.56f, 0.78f}, {0.16f, 0.36f, 0.72f}};
            default -> new float[][] {{0.70f, 0.80f, 1.00f}, {0.80f, 0.55f, 0.42f}, {0.050f, 0.062f, 0.078f}};
        };
        // The same weights as the shader's sceneHours().
        float day = smooth(0.06f, 0.36f, sunY), night = 1f - smooth(-0.26f, -0.04f, sunY), dusk = 1f - day - night;
        // Nights keep some of the colours the sky was painted in, as in the shader's sceneNow().
        if (this == AFTERGLOW || this == DAYBREAK || this == TWILIGHT) { dusk += 0.38f * night; night *= 0.62f; }
        else if (this == AZURE || this == OVERCAST) { day += 0.14f * night; night *= 0.86f; }
        float[] color = new float[3];
        for (int i = 0; i < 3; i++) color[i] = hours[0][i] * day + hours[1][i] * dusk + hours[2][i] * night;
        return color;
    }
    private static float smooth(float from, float to, float value) {
        float t = Math.clamp((value - from) / (to - from), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
    /** Styles offered in the settings, without retired ones. */
    public static List<SkyStyle> choices() { return CHOICES; }
    public SkyStyle next() { return CHOICES.get((Math.max(CHOICES.indexOf(this), 0) + 1) % CHOICES.size()); }
}
