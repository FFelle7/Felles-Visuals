package dev.felle.visuals.worldcolor;

import dev.felle.visuals.SettingsFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.felle.visuals.ambience.AmbiencePost;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.world.level.material.FogType;

/**
 * World Colours: a colour grade over the whole world (tint, saturation, contrast, brightness, vignette) and your
 * own fog colour and thickness, from a preset or by hand. Recolouring grass, leaves and water is an optional
 * extra, off by default. Only you see it.
 */
public final class WorldColors {
    public static final class Config {
        public boolean enabled = false;
        public String preset = "Sakura";
        /** Grade. */
        public int tint = 0xFFD6E8;
        public float tintAmount = 0.35f, saturation = 1.1f, contrast = 1.03f, brightness = 1.02f, vignette = 0.12f;
        /** Fog: colour, how much of it replaces the world's fog colour, and how close it comes (0 = vanilla distance). */
        public int fogColor = 0xF2B8D0;
        public float fogAmount = 0.7f, fogDensity = 0.3f;
        /** Optional block recolour. */
        public boolean recolourBlocks = false;
        public int grass = 0x8DB35E, foliage = 0xF29CC4, water = 0x6FB9E8;
        /** How far biome colours move to yours, 0..1. */
        public float strength = 0.85f;
        /** 0: grass recolours evenly. Higher: it recolours in drifts across the land, the biome colour showing between. */
        public float patchiness = 0f;

        void normalize() {
            tint &= 0xFFFFFF; fogColor &= 0xFFFFFF; grass &= 0xFFFFFF; foliage &= 0xFFFFFF; water &= 0xFFFFFF;
            tintAmount = bound(tintAmount, 0f, 1f, 0.35f);
            saturation = bound(saturation, 0f, 2f, 1f);
            contrast = bound(contrast, 0.5f, 1.5f, 1f);
            brightness = bound(brightness, 0.5f, 1.5f, 1f);
            vignette = bound(vignette, 0f, 0.6f, 0f);
            fogAmount = bound(fogAmount, 0f, 1f, 0.7f);
            fogDensity = bound(fogDensity, 0f, 1f, 0.3f);
            strength = bound(strength, 0f, 1f, 0.85f);
            patchiness = bound(patchiness, 0f, 1f, 0f);
            if (preset == null) preset = "Custom";
        }

        private static float bound(float v, float min, float max, float fallback) { return Float.isFinite(v) ? Math.clamp(v, min, max) : fallback; }
    }

    public record Preset(String name, int tint, float tintAmount, float saturation, float contrast, float brightness, float vignette,
                         int fogColor, float fogAmount, float fogDensity, int grass, int foliage, int water) {}

    public static final List<Preset> PRESETS = List.of(
        new Preset("Sakura", 0xFFD6E8, 0.35f, 1.10f, 1.03f, 1.02f, 0.12f, 0xF2B8D0, 0.70f, 0.30f, 0x8DB35E, 0xF29CC4, 0x6FB9E8),
        new Preset("Golden Hour", 0xFFD9A0, 0.45f, 1.12f, 1.06f, 1.03f, 0.18f, 0xF5C88A, 0.65f, 0.22f, 0xA9B85A, 0xC9A23E, 0x4F9BC4),
        new Preset("Frost", 0xD6ECFF, 0.40f, 0.85f, 1.02f, 1.04f, 0.10f, 0xCFE3F2, 0.80f, 0.40f, 0xC8DCD8, 0xA9C9DA, 0x9AD0F0),
        new Preset("Neon Night", 0xD9B8FF, 0.45f, 1.35f, 1.12f, 0.98f, 0.25f, 0x7A3CFF, 0.60f, 0.28f, 0x6B2BFF, 0x2BFFB0, 0xFF2BD6),
        new Preset("Mystic", 0xBFF2E6, 0.40f, 1.05f, 1.05f, 0.97f, 0.22f, 0x3FA89A, 0.75f, 0.45f, 0x3A9E8C, 0x8A5BFF, 0x2B3BFF),
        new Preset("Desert Haze", 0xFFE2B0, 0.40f, 0.95f, 1.02f, 1.04f, 0.14f, 0xE8C890, 0.80f, 0.38f, 0xC9A55A, 0xD9B44A, 0x3FB8C8),
        new Preset("Moody", 0xDCE4F0, 0.25f, 0.70f, 1.15f, 0.94f, 0.30f, 0x8A93A0, 0.75f, 0.42f, 0x6F8A5A, 0x55704A, 0x3E5F7A),
        new Preset("Norrland", 0xD6E7FF, 0.24f, 0.88f, 1.07f, 1.06f, 0.12f, 0xCFDDEC, 0.55f, 0.24f, 0xC4D6D4, 0x5A7D74, 0x4F86B8),
        new Preset("Vivid", 0xFFFFFF, 0.00f, 1.35f, 1.08f, 1.02f, 0.08f, 0xFFFFFF, 0.00f, 0.00f, 0x6CCB3C, 0x4FBF2A, 0x3F76E4));

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final Config CONFIG = load();
    private static long changedAt;
    private static boolean rebuildPending;

    private WorldColors() {}

    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("worldcolors.json"); }

    private static Config load() {
        try {
            Path path = path();
            if (Files.exists(path)) {
                Config c = SettingsFiles.read(path, text -> GSON.fromJson(text, Config.class));
                if (c != null) { c.normalize(); return c; }
            }
        } catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not load world colours", e); }
        return new Config();
    }

    public static void save() {
        CONFIG.normalize();
        try { Path path = path(); Files.createDirectories(path.getParent()); SettingsFiles.write(path, GSON.toJson(CONFIG)); }
        catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not save world colours", e); }
    }

    public static void applyPreset(Preset p) {
        Config c = CONFIG;
        c.tint = p.tint(); c.tintAmount = p.tintAmount(); c.saturation = p.saturation(); c.contrast = p.contrast();
        c.brightness = p.brightness(); c.vignette = p.vignette();
        c.fogColor = p.fogColor(); c.fogAmount = p.fogAmount(); c.fogDensity = p.fogDensity();
        c.grass = p.grass(); c.foliage = p.foliage(); c.water = p.water();
        c.preset = p.name(); c.patchiness = 0f;
        if (c.recolourBlocks) changed();
    }

    /** Call after any change: block colours are redrawn shortly after the last one, not on every slider step. */
    public static void changed() {
        changedAt = System.nanoTime();
        rebuildPending = true;
    }

    public static void tick(Minecraft client) {
        if (!rebuildPending || System.nanoTime() - changedAt < 250_000_000L) return;
        rebuildPending = false;
        if (client.level != null) client.levelExtractor.allChanged();
    }

    // ------------------------------------------------------------------ grade and fog

    /**
     * Folds the grade into the post look after the ambience has set its own for this tick: the ambience's grade
     * at its own strength, then ours on top, at full strength.
     */
    public static void grade(AmbiencePost.Look look) {
        Config c = CONFIG;
        if (!c.enabled || Minecraft.getInstance().level == null) return;
        float k = look.strength;
        float[] tint = tintMultiplier(c.tint, c.tintAmount);
        look.tintR = lerp(1f, look.tintR, k) * tint[0] * c.brightness;
        look.tintG = lerp(1f, look.tintG, k) * tint[1] * c.brightness;
        look.tintB = lerp(1f, look.tintB, k) * tint[2] * c.brightness;
        look.saturation = lerp(1f, look.saturation, k) * c.saturation;
        look.contrast = lerp(1f, look.contrast, k) * c.contrast;
        look.vignette = look.vignette * k + c.vignette;
        look.strength = 1f;
    }

    /** A colour as a per-channel multiplier of unchanged brightness, {@code amount} of the way from neutral. */
    public static float[] tintMultiplier(int rgb, float amount) {
        float r = (rgb >>> 16 & 255) / 255f, g = (rgb >>> 8 & 255) / 255f, b = (rgb & 255) / 255f;
        float luma = Math.max(0.05f, r * 0.2126f + g * 0.7152f + b * 0.0722f);
        return new float[] {lerp(1f, Math.min(2f, r / luma), amount), lerp(1f, Math.min(2f, g / luma), amount), lerp(1f, Math.min(2f, b / luma), amount)};
    }

    public static void applyFog(Camera camera, FogData fog) {
        Config c = CONFIG;
        if (!c.enabled || fog == null || camera.getFluidInCamera() != FogType.NONE) return;
        if (c.fogDensity > 0f) {
            // A haze that thickens toward the horizon: fully opaque at 3x the render distance when barely on,
            // at 0.6x when full. Vanilla's own end is far beyond the render distance in clear weather.
            float end = fog.renderDistanceEnd * lerp(3f, 0.6f, c.fogDensity);
            fog.environmentalEnd = Math.min(fog.environmentalEnd, end);
            fog.environmentalStart = Math.min(fog.environmentalStart, end * 0.1f);
        }
        if (c.fogAmount > 0f) {
            // Keep the world's day/night brightness: our hue at the fog's current luminance.
            float lum = fog.color.x() * 0.2126f + fog.color.y() * 0.7152f + fog.color.z() * 0.0722f;
            float[] m = tintMultiplier(c.fogColor, 1f);
            float a = c.fogAmount;
            fog.color.set(lerp(fog.color.x(), Math.min(1f, lum * m[0]), a), lerp(fog.color.y(), Math.min(1f, lum * m[1]), a),
                lerp(fog.color.z(), Math.min(1f, lum * m[2]), a), fog.color.w());
        }
    }

    /** How much of the sky near the horizon fades into the fog, so land and sky meet in one colour. */
    public static float horizonHaze() {
        Config c = CONFIG;
        return c.enabled ? c.fogAmount * (0.35f + 0.5f * c.fogDensity) : 0f;
    }

    // ------------------------------------------------------------------ block colours (pure)

    private static boolean recolouring() { return CONFIG.enabled && CONFIG.recolourBlocks; }

    public static int grass(int biome) { return recolouring() ? blend(biome, CONFIG.grass, CONFIG.strength) : biome; }

    /** Grass at a world position: with patchiness the recolour gathers in soft drifts, the biome colour showing between. */
    public static int grass(int biome, double x, double z) {
        if (!recolouring()) return biome;
        float patch = CONFIG.patchiness;
        if (patch <= 0f) return blend(biome, CONFIG.grass, CONFIG.strength);
        float n = drift(x / 11.0, z / 11.0) * 0.65f + drift(x / 3.7 + 17.0, z / 3.7 - 9.0) * 0.35f;
        float cover = 1f - patch + patch * smooth(0.25f, 0.75f, n) * 1.25f;
        return blend(biome, CONFIG.grass, Math.min(1f, CONFIG.strength * cover));
    }

    /** Smooth value noise in 0..1 on a unit grid. */
    static float drift(double x, double z) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        float fx = (float) (x - ix), fz = (float) (z - iz);
        fx = fx * fx * (3f - 2f * fx); fz = fz * fz * (3f - 2f * fz);
        float a = cell(ix, iz), b = cell(ix + 1, iz), c = cell(ix, iz + 1), d = cell(ix + 1, iz + 1);
        return lerp(lerp(a, b, fx), lerp(c, d, fx), fz);
    }

    private static float cell(int x, int z) {
        int h = x * 0x27D4EB2D ^ z * 0x165667B1;
        h = (h ^ h >>> 15) * 0x85EBCA77; h ^= h >>> 13;
        return (h & 0xFFFF) / 65535f;
    }

    private static float smooth(float a, float b, float v) { float t = Math.clamp((v - a) / (b - a), 0f, 1f); return t * t * (3f - 2f * t); }

    public static int foliage(int biome) { return recolouring() ? blend(biome, CONFIG.foliage, CONFIG.strength) : biome; }

    public static int water(int biome) { return recolouring() ? blend(biome, CONFIG.water, CONFIG.strength) : biome; }

    /** The biome's colour moved toward yours; the alpha byte of the original is kept. */
    public static int blend(int biome, int chosen, float strength) {
        int r = mix(biome >>> 16 & 255, chosen >>> 16 & 255, strength);
        int g = mix(biome >>> 8 & 255, chosen >>> 8 & 255, strength);
        int b = mix(biome & 255, chosen & 255, strength);
        return (biome & 0xFF000000) | r << 16 | g << 8 | b;
    }

    private static int mix(int a, int b, float t) { return Math.round(a + (b - a) * t); }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
