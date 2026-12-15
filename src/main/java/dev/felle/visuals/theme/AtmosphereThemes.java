package dev.felle.visuals.theme;

import dev.felle.visuals.SettingsFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkyStyle;
import dev.felle.visuals.weather.WeatherMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/**
 * World-wide atmosphere looks. A theme is a layer over your settings: it changes only the fields that make its look,
 * and switching it off hands every one of them back, except those you changed yourself while it was on.
 */
public final class AtmosphereThemes {
    public enum Theme {
        OFF("Off"), SAKURA("Sakura"), STORM("Storm"), SOLSTICE("Solstice"), WINTER("Norrland winter");
        public final String label;
        Theme(String label) { this.label = label; }
    }
    public static final class Config {
        /** Retired themes (Midnight, Eclipse) read back as null and fall back to Off. */
        public Theme theme = Theme.OFF;
        public float petalDensity = 0.8f;
        /** Your values under the active theme, and what the theme set them to. */
        public JsonObject skyBefore, skyApplied, coloursBefore, coloursApplied;
    }
    /** Everything a theme may set on the sky settings; quality and all other settings are never touched. */
    private static final List<String> SKY_FIELDS = List.of("enabled", "style", "weather", "showMoon",
        "cloudsEnabled", "cloudCoverage", "starDensity", "starBrightness", "ambienceAurora");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals-atmosphere-themes.json");
    private static final Config CONFIG = load();
    private AtmosphereThemes() {}
    private static Config load() {
        try { if (Files.isRegularFile(FILE)) { Config c = SettingsFiles.read(FILE, text -> GSON.fromJson(text, Config.class)); if (c != null) { if (c.theme == null) c.theme = Theme.OFF; c.petalDensity = Float.isFinite(c.petalDensity) ? Math.clamp(c.petalDensity, 0f, 1f) : .8f; return c; } } }
        catch (Exception e) { org.slf4j.LoggerFactory.getLogger("FellesVisuals").warn("Could not read atmosphere themes", e); }
        return new Config();
    }
    public static void save() {
        try { Files.createDirectories(FILE.getParent()); SettingsFiles.write(FILE, GSON.toJson(CONFIG)); }
        catch (Exception e) { org.slf4j.LoggerFactory.getLogger("FellesVisuals").warn("Could not save atmosphere themes", e); }
    }
    public static Theme selected() { return CONFIG.theme; }
    public static boolean sakura() { return CONFIG.theme == Theme.SAKURA; }
    public static float density() { return CONFIG.petalDensity; }
    public static void setDensity(float density) { CONFIG.petalDensity = Float.isFinite(density) ? Math.clamp(density, 0f, 1f) : .8f; save(); }
    /** Copy selection state for a visual snapshot without sharing mutable config. */
    public static Config snapshot() {
        Config copy = new Config(); copy.theme = CONFIG.theme; copy.petalDensity = CONFIG.petalDensity;
        copy.skyBefore = CONFIG.skyBefore; copy.skyApplied = CONFIG.skyApplied;
        copy.coloursBefore = CONFIG.coloursBefore; copy.coloursApplied = CONFIG.coloursApplied;
        return copy;
    }
    /** Restore state without applying preset defaults over the snapshot's own saved settings. */
    public static void restore(Config state) {
        CONFIG.theme = state == null || state.theme == null ? Theme.OFF : state.theme;
        CONFIG.petalDensity = state == null || !Float.isFinite(state.petalDensity) ? .8f : Math.clamp(state.petalDensity, 0f, 1f);
        CONFIG.skyBefore = state == null ? null : state.skyBefore; CONFIG.skyApplied = state == null ? null : state.skyApplied;
        CONFIG.coloursBefore = state == null ? null : state.coloursBefore; CONFIG.coloursApplied = state == null ? null : state.coloursApplied;
        save();
    }
    public static void select(Theme theme) {
        Theme next = theme == null ? Theme.OFF : theme;
        if (next == CONFIG.theme) return;
        var sky = FellesVisualsClient.settings();
        takeOff(sky);
        CONFIG.theme = next;
        if (next != Theme.OFF) putOn(sky, next);
        dev.felle.visuals.worldcolor.WorldColors.changed();
        dev.felle.visuals.worldcolor.WorldColors.save();
        save(); FellesVisualsClient.saveSettings();
    }

    private static void takeOff(dev.felle.visuals.SkySettings sky) {
        var colours = dev.felle.visuals.worldcolor.WorldColors.CONFIG;
        SettingsLayer.restore(sky, CONFIG.skyBefore, CONFIG.skyApplied);
        SettingsLayer.restore(colours, CONFIG.coloursBefore, CONFIG.coloursApplied);
        CONFIG.skyBefore = CONFIG.skyApplied = CONFIG.coloursBefore = CONFIG.coloursApplied = null;
    }

    private static void putOn(dev.felle.visuals.SkySettings sky, Theme theme) {
        var colours = dev.felle.visuals.worldcolor.WorldColors.CONFIG;
        List<String> colourFields = SettingsLayer.allFields(colours);
        CONFIG.skyBefore = SettingsLayer.capture(sky, SKY_FIELDS);
        CONFIG.coloursBefore = SettingsLayer.capture(colours, colourFields);
        applyPreset(sky, theme);
        applyWorldColours(theme);
        CONFIG.skyApplied = SettingsLayer.capture(sky, SKY_FIELDS);
        CONFIG.coloursApplied = SettingsLayer.capture(colours, colourFields);
    }

    /** The world grade each theme brings. Null: the theme leaves the colours alone. */
    private static dev.felle.visuals.worldcolor.WorldColors.Preset grade(Theme theme) {
        return switch (theme) {
            // A brighter storm light, so dark weather still shows the land.
            case STORM -> new dev.felle.visuals.worldcolor.WorldColors.Preset("Storm light", 0xDDE6F0, 0.18f, 0.92f, 1.05f, 1.10f, 0.12f,
                0xA9B4C0, 0.0f, 0.0f, 0x8DB35E, 0x5E9E3A, 0x3F76E4);
            // Warm late-summer sun on the land itself, with a faint warm haze toward the horizon.
            case SOLSTICE -> new dev.felle.visuals.worldcolor.WorldColors.Preset("Solstice light", 0xFFD7A0, 0.36f, 1.06f, 1.07f, 1.04f, 0.10f,
                0xF0C79A, 0.40f, 0.16f, 0x8DB35E, 0x5E9E3A, 0x3F76E4);
            case WINTER -> dev.felle.visuals.worldcolor.WorldColors.PRESETS.stream().filter(p -> p.name().equals("Norrland")).findFirst().orElse(null);
            default -> null;
        };
    }

    private static void applyWorldColours(Theme current) {
        var colours = dev.felle.visuals.worldcolor.WorldColors.CONFIG;
        var next = grade(current);
        if (next == null) return;
        dev.felle.visuals.worldcolor.WorldColors.applyPreset(next);
        colours.enabled = true;
        // Only Norrland recolours blocks: patchy frost on the grass, frosted evergreens, natural colour kept between.
        colours.recolourBlocks = current == Theme.WINTER;
        colours.strength = current == Theme.WINTER ? 0.62f : colours.strength;
        colours.patchiness = current == Theme.WINTER ? 0.6f : 0f;
    }

    /** Sets only what makes the theme's look. Weather belongs to Storm and Winter; Sakura and Solstice leave yours alone. */
    public static void applyPreset(dev.felle.visuals.SkySettings s, Theme theme) {
        if (theme == null || theme == Theme.OFF) return;
        s.enabled = true; s.cloudsEnabled = true;
        switch (theme) {
            case SAKURA -> { s.style = SkyStyle.SAKURA; s.cloudCoverage = .40f; }
            case STORM -> { s.style = SkyStyle.OVERCAST; s.weather = WeatherMode.THUNDER; s.cloudCoverage = .82f; }
            case WINTER -> { s.style = SkyStyle.WINTER; s.weather = WeatherMode.SNOW; s.showMoon = true; s.cloudCoverage = .45f; s.starDensity = .85f; s.starBrightness = 1.0f; s.ambienceAurora = true; }
            case SOLSTICE -> { s.style = SkyStyle.SOLSTICE; s.cloudCoverage = .38f; }
            case OFF -> { }
        }
    }
}
