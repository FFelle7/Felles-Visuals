package dev.felle.visuals.music.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.felle.visuals.SettingsFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persisted music visualizer settings ({@code config/fellesvisuals-music.json}). Independent of
 * Minecraft so it can be tested headless. Mutated on the client thread only; readers on other threads
 * use {@link #copy()} snapshots.
 */
public final class MusicVisualizerConfig {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Curated text/accent pairs; any other hex pair from the file shows as "Custom". */
    public record ColorTheme(String label, int text, int accent) {}
    public static final List<ColorTheme> THEMES = List.of(
            new ColorTheme("Aurora", 0xFFFFFF, 0x70D8DC),
            new ColorTheme("Neon", 0xF6FFFE, 0xFF4FD8),
            new ColorTheme("Sunset", 0xFFE9D6, 0xFF8A5B),
            new ColorTheme("Mint", 0xF0FFF7, 0x5CF2A6),
            new ColorTheme("Gold", 0xFFF6DD, 0xFFC94D),
            new ColorTheme("Mono", 0xFFFFFF, 0xB8C4D6),
            new ColorTheme("Orchid", 0xFFF9FF, 0xDEABFF),
            new ColorTheme("Ice", 0xF5FAFF, 0x88CBFF));

    public boolean enabled = false;
    public MusicSourcePreference source = MusicSourcePreference.AUTOMATIC;
    public boolean showLyrics = true;
    /** Draws lyrics in the world. Off keeps lyric lookup and the HUD caption without any world text. */
    public boolean worldLyrics = true;
    /** Studio adds a choice of layouts for recording clips. */
    public LyricsMode lyricsMode = LyricsMode.CINEMATIC;
    public LyricsLayout lyricsLayout = LyricsLayout.SCATTER;
    /** Limit new world placements to the central 9 × 16 crop. */
    public boolean portraitFraming = false;
    /** Lettering reacts subtly to the music, judged from lyric density. */
    public boolean lyricsReactive = true;
    /** Places lyrics farther away when their initial placement points into open sky. */
    public boolean preferSkyLyrics = true;
    /** Lyrics only ever appear high in the sky, whatever the view direction (falls back where there is no sky). */
    public boolean lyricsSkyOnly = false;
    public boolean showHud = true;
    public boolean showAlbumArt = true;
    public HudCorner hudCorner = HudCorner.TOP_CENTER;
    /** Fades the music HUD out while the world lyrics show the active line. */
    public boolean hudAutoHide = false;
    public LyricsAnimationStyle animationStyle = LyricsAnimationStyle.KINETIC;
    public LyricsFontStyle fontStyle = LyricsFontStyle.SCRIPT;
    // Keep an explicit choice of Single or Highlight after the Studio preset changes.
    private final int lyricsLayoutVersion = 3;
    public LyricsReveal lyricsReveal = LyricsReveal.SINGLE;
    public boolean glow = true;
    public boolean showNextLine = true;
    public String textColor = "#FFFFFF";
    public String accentColor = "#70D8DC";
    public float textScale = 1f;
    public float opacity = 1f;
    public float animationSpeed = 1f;
    public float animationIntensity = 1f;
    /** -1 bottom of view .. 1 top of view. */
    public float verticalPosition = 0.15f;
    /** Added to lyric timestamps; positive shows lyrics later. */
    public int timingOffsetMs = 0;

    /** Static words that only fade. */
    public boolean reduceMotion = false;

    // These are also read in the inner word loop. Reparse only on an edit.
    private transient String lastText, lastAccent;
    private transient int paper = 0xFFFFFF, ink = 0x70D8DC;
    public int textRgb() {
        if (lastText != textColor) { lastText = textColor; paper = parseColor(lastText, 0xFFFFFF); }
        return paper;
    }
    public int accentRgb() {
        if (lastAccent != accentColor) { lastAccent = accentColor; ink = parseColor(lastAccent, 0x70D8DC); }
        return ink;
    }

    public String themeLabel() {
        for (ColorTheme theme : THEMES) if (theme.text == textRgb() && theme.accent == accentRgb()) return theme.label;
        return "Custom";
    }

    public void nextTheme() {
        int current = -1;
        for (int i = 0; i < THEMES.size(); i++) if (THEMES.get(i).text == textRgb() && THEMES.get(i).accent == accentRgb()) current = i;
        ColorTheme theme = THEMES.get((current + 1) % THEMES.size());
        textColor = hex(theme.text);
        accentColor = hex(theme.accent);
    }

    public void normalize() {
        if (source == null) source = MusicSourcePreference.AUTOMATIC;
        if (hudCorner == null) hudCorner = HudCorner.TOP_CENTER;
        if (lyricsMode == null) lyricsMode = LyricsMode.CINEMATIC;
        if (lyricsLayout == null) lyricsLayout = LyricsLayout.SCATTER;
        if (animationStyle == null) animationStyle = LyricsAnimationStyle.KINETIC;
        if (fontStyle == null) fontStyle = LyricsFontStyle.SCRIPT;
        if (lyricsReveal == null) lyricsReveal = LyricsReveal.SINGLE;
        textColor = hex(textRgb());
        accentColor = hex(accentRgb());
        textScale = bound(textScale, 0.5f, 2f, 1f);
        opacity = bound(opacity, 0.2f, 1f, 1f);
        animationSpeed = bound(animationSpeed, 0.25f, 2.5f, 1f);
        animationIntensity = bound(animationIntensity, 0f, 2f, 1f);
        verticalPosition = bound(verticalPosition, -0.9f, 0.9f, 0.15f);
        timingOffsetMs = Math.clamp(timingOffsetMs, -5000, 5000);
    }

    public MusicVisualizerConfig copy() {
        MusicVisualizerConfig copy = new MusicVisualizerConfig();
        copy.copyFrom(this);
        return copy;
    }

    /** Each layout starts with a matching font. The font control can override it. */
    public void layout(LyricsLayout value) {
        lyricsLayout = value;
        fontStyle = value.font;
    }

    /** Set up the recording preset without changing source, colours, sync or accessibility. */
    public void studio() {
        worldLyrics = showLyrics = true;
        lyricsMode = LyricsMode.STUDIO;
        layout(LyricsLayout.SCATTER);
        lyricsReveal = LyricsReveal.WORD_BY_WORD;
        animationStyle = LyricsAnimationStyle.KINETIC;
        showHud = true;
        hudCorner = HudCorner.TOP_CENTER;
        hudAutoHide = false;
        verticalPosition = .16f;
    }

    public void copyFrom(MusicVisualizerConfig other) {
        enabled = other.enabled; source = other.source; showLyrics = other.showLyrics; showHud = other.showHud;
        preferSkyLyrics = other.preferSkyLyrics;
        lyricsSkyOnly = other.lyricsSkyOnly;
        worldLyrics = other.worldLyrics; lyricsMode = other.lyricsMode; lyricsReactive = other.lyricsReactive;
        lyricsLayout = other.lyricsLayout; portraitFraming = other.portraitFraming;
        hudAutoHide = other.hudAutoHide;
        showAlbumArt = other.showAlbumArt; hudCorner = other.hudCorner; animationStyle = other.animationStyle;
        fontStyle = other.fontStyle; lyricsReveal = other.lyricsReveal; glow = other.glow; showNextLine = other.showNextLine; textColor = other.textColor;
        accentColor = other.accentColor; textScale = other.textScale; opacity = other.opacity;
        animationSpeed = other.animationSpeed; animationIntensity = other.animationIntensity;
        verticalPosition = other.verticalPosition; timingOffsetMs = other.timingOffsetMs;
        reduceMotion = other.reduceMotion;
    }

    static int parseColor(String value, int fallback) {
        if (value == null) return fallback;
        String hex = value.strip();
        if (hex.startsWith("#")) hex = hex.substring(1);
        if (!hex.matches("[0-9a-fA-F]{6}")) return fallback;
        return Integer.parseInt(hex, 16);
    }

    static String hex(int rgb) { return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF); }

    private static float bound(float value, float min, float max, float fallback) {
        float normalized = Float.isFinite(value) ? Math.clamp(value, min, max) : fallback;
        if (!Float.isFinite(value) || normalized != value)
            LOGGER.warning("Out-of-range FellesVisuals music setting; recovered to " + normalized);
        return normalized;
    }

    public static MusicVisualizerConfig load(Path file) {
        MusicVisualizerConfig result = new MusicVisualizerConfig();
        try {
            JsonObject json = SettingsFiles.readObject(file);
            if (json == null) return result;
            read(json, "enabled", value -> result.enabled = bool(value));
            read(json, "source", value -> result.source = MusicSourcePreference.valueOf(value.getAsString()));
            read(json, "showLyrics", value -> result.showLyrics = bool(value));
            read(json, "preferSkyLyrics", value -> result.preferSkyLyrics = bool(value));
            read(json, "lyricsSkyOnly", value -> result.lyricsSkyOnly = bool(value));
            read(json, "worldLyrics", value -> result.worldLyrics = bool(value));
            read(json, "lyricsMode", value -> result.lyricsMode = LyricsMode.valueOf(value.getAsString()));
            read(json, "lyricsLayout", value -> result.lyricsLayout = LyricsLayout.valueOf(value.getAsString()));
            read(json, "portraitFraming", value -> result.portraitFraming = bool(value));
            read(json, "lyricsReactive", value -> result.lyricsReactive = bool(value));
            read(json, "hudAutoHide", value -> result.hudAutoHide = bool(value));
            read(json, "showHud", value -> result.showHud = bool(value));
            read(json, "showAlbumArt", value -> result.showAlbumArt = bool(value));
            read(json, "hudCorner", value -> result.hudCorner = HudCorner.valueOf(value.getAsString()));
            read(json, "animationStyle", value -> result.animationStyle = LyricsAnimationStyle.valueOf(value.getAsString()));
            read(json, "fontStyle", value -> result.fontStyle = LyricsFontStyle.valueOf(value.getAsString()));
            read(json, "lyricsReveal", value -> result.lyricsReveal = LyricsReveal.valueOf(value.getAsString()));
            read(json, "glow", value -> result.glow = bool(value));
            read(json, "showNextLine", value -> result.showNextLine = bool(value));
            read(json, "textColor", value -> result.textColor = value.getAsString());
            read(json, "accentColor", value -> result.accentColor = value.getAsString());
            read(json, "textScale", value -> result.textScale = value.getAsFloat());
            read(json, "opacity", value -> result.opacity = value.getAsFloat());
            read(json, "animationSpeed", value -> result.animationSpeed = value.getAsFloat());
            read(json, "animationIntensity", value -> result.animationIntensity = value.getAsFloat());
            read(json, "verticalPosition", value -> result.verticalPosition = value.getAsFloat());
            read(json, "timingOffsetMs", value -> result.timingOffsetMs = value.getAsInt());
            // Older configs kept reduced motion under the removed True Cinema settings.
            read(json, "cinemaReduceMotion", value -> result.reduceMotion = bool(value));
            read(json, "reduceMotion", value -> result.reduceMotion = bool(value));
            // Studio originally used Highlight, then Single. Match each preset only
            // in the version where it was the default, preserving deliberate choices.
            boolean previousReveal = !json.has("lyricsLayoutVersion")
                    ? result.lyricsReveal == LyricsReveal.HIGHLIGHT
                    : new JsonPrimitive(2).equals(json.get("lyricsLayoutVersion"))
                        && result.lyricsReveal == LyricsReveal.SINGLE;
            if (previousReveal && !json.has("lyricsLayout") && result.lyricsMode == LyricsMode.STUDIO
                    && result.fontStyle == LyricsFontStyle.DUET && result.hudAutoHide
                    && result.animationStyle == LyricsAnimationStyle.KINETIC) {
                result.layout(LyricsLayout.SCATTER);
                result.lyricsReveal = LyricsReveal.WORD_BY_WORD;
                result.hudAutoHide = false;
            }
            result.normalize();
        } catch (IOException | RuntimeException error) {
            LOGGER.warning("Could not read music settings (" + error.getClass().getSimpleName() + "). Using defaults.");
            return new MusicVisualizerConfig();
        }
        return result;
    }

    private static boolean bool(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("Expected boolean");
        return value.getAsBoolean();
    }

    private static void read(JsonObject json, String key, Consumer<JsonElement> setter) {
        if (!json.has(key)) return;
        try { setter.accept(json.get(key)); }
        catch (RuntimeException error) { LOGGER.warning("Invalid FellesVisuals music setting '" + key + "'; using default"); }
    }

    public void save(Path file) {
        normalize();
        try {
            SettingsFiles.write(file, GSON.toJson(this) + System.lineSeparator());
        } catch (IOException error) {
            LOGGER.log(Level.WARNING, "Could not save FellesVisuals music settings: " + file, error);
        }
    }
}
