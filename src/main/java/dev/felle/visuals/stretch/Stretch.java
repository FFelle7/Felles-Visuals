package dev.felle.visuals.stretch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Stretched resolution without touching the display. You pick a width in pixels; the height stays your native or
 * chosen fullscreen resolution, and only the world's X scale changes, so 1440 x 1080 on a 1920 x 1080 screen draws the
 * world at 75% width and spreads it across the window. It works in a window, borderless or fullscreen and costs
 * nothing. Menus and the HUD stay as they are. Saved to config/fellesvisuals/stretch.json.
 */
public final class Stretch {
    public record Preset(String name, float aspect) {}

    public static final List<Preset> PRESETS = List.of(new Preset("4:3", 4f / 3f), new Preset("5:4", 5f / 4f), new Preset("3:2", 3f / 2f), new Preset("16:10", 16f / 10f));
    private static final float DEFAULT_ASPECT = 4f / 3f, MIN_WIDTH_FRACTION = 0.5f;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class Config {
        public boolean enabled = false;
        /** The width in pixels, as in 1440 x 1080; zero until chosen, which means 4:3 of your screen. */
        public int width = 0;
    }

    public static final Config CONFIG = load();
    private static int nativeWidth = 1920, nativeHeight = 1080;

    private Stretch() {}

    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("stretch.json"); }

    private static Config load() {
        try {
            if (Files.exists(path())) {
                Config loaded = GSON.fromJson(Files.readString(path()), Config.class);
                if (loaded != null) return loaded;
            }
        } catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not read stretch settings", e); }
        return new Config();
    }

    public static void save() {
        try { Files.createDirectories(path().getParent()); Files.writeString(path(), GSON.toJson(CONFIG)); }
        catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not save stretch settings", e); }
    }

    public static void toggle() { CONFIG.enabled = !CONFIG.enabled; save(); }

    /** Reads your fullscreen resolution from the video settings, or the monitor's own when none is set. */
    public static void refreshNative() {
        var window = Minecraft.getInstance().getWindow();
        var monitor = window.findBestMonitor();
        if (monitor == null) return;
        var mode = monitor.getPreferredVideoMode(window.getPreferredFullscreenVideoMode());
        if (mode.getWidth() > 0 && mode.getHeight() > 0) { nativeWidth = mode.getWidth(); nativeHeight = mode.getHeight(); }
    }

    public static int nativeWidth() { return nativeWidth; }
    public static int nativeHeight() { return nativeHeight; }
    public static int minWidth() { return Math.round(nativeWidth * MIN_WIDTH_FRACTION); }

    /** The chosen width, kept within your screen. */
    public static int width() {
        int chosen = CONFIG.width > 0 ? CONFIG.width : Math.round(nativeHeight * DEFAULT_ASPECT);
        return Math.clamp(chosen, minWidth(), nativeWidth);
    }

    public static int presetWidth(Preset preset) { return Math.clamp(Math.round(nativeHeight * preset.aspect()), minWidth(), nativeWidth); }

    /** The width to project the world at for a window this wide. Height never changes. */
    public static float width(float windowWidth) {
        return CONFIG.enabled ? windowWidth * width() / (float) nativeWidth : windowWidth;
    }

    /** The named preset the current width matches, or null for a custom one. */
    public static Preset preset() {
        for (Preset preset : PRESETS) if (presetWidth(preset) == width()) return preset;
        return null;
    }
}
