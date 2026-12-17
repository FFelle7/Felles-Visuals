package dev.felle.visuals.menu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** The FellesVisuals main menu: on or vanilla, which scene, and its motion. Saved to config/fellesvisuals/menu.json. */
public final class MenuSettings {
    private static final Logger LOGGER = LogManager.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals");
    private static final Path FILE = DIR.resolve("menu.json");
    private static MenuSettings instance;
    private static Boolean lunar;

    /** Replace the vanilla title screen (never on Lunar, which has its own). */
    public boolean customMenu = false;
    /** How the main menu's buttons are drawn. */
    public enum ButtonStyle {
        OUTLINED("Outlined"), SOLID("Solid"), GLASS("Glass"),
        /** Minecraft's own button sprites, logo and shadowed white text. */
        DEFAULT("Default");
        public final String label;
        ButtonStyle(String label) { this.label = label; }
    }
    public ButtonStyle buttonStyle = ButtonStyle.OUTLINED;
    public MenuTheme theme = MenuTheme.NEBULA;
    public boolean loadingBackground = false;
    public boolean includeVideoAudio = false;
    /** Loudness of the background video's sound, 0..1. */
    public volatile float videoVolume = 1f;
    public boolean zoomToFill = false;
    public String mainMenuBackgroundFile = "";
    /** Time of day for the sky; AUTO uses the scene's own. */
    public MenuTheme.MenuTime time = MenuTheme.MenuTime.AUTO;
    /** What drifts over the sky (snow, petals, stars...); AUTO uses the scene's own. */
    public MenuTheme.MenuEffect effect = MenuTheme.MenuEffect.AUTO;
    /** How many particles, 0.25..2. */
    public float effectAmount = 1f;
    /** How quickly the view sways, 0 (still) .. 2. */
    public float motion = 1f;
    /** How far the view looks above the horizon, in degrees, 0..35. */
    public float tilt = 15f;
    /** Sky brightness, 0.5..1.5. */
    public float brightness = 1f;
    /** Show the mod's volumetric clouds in the menu sky. */
    public boolean clouds = true;
    /**
     * Draw the scene wherever Minecraft would show its panorama: behind vanilla menus outside a world, and behind
     * Lunar Client's menu when its "Vanilla" theme is selected.
     */
    public boolean replacePanorama = false;
    /** The scene drifts a little with the mouse. */
    public boolean parallax = true;

    public static MenuSettings get() {
        if (instance == null) instance = load();
        return instance;
    }

    /** True when the FellesVisuals title screen should replace the vanilla one. */
    public static boolean active() { return get().customMenu && !onLunar(); }

    /** Lunar Client draws its own main menu; ours stays out of its way. */
    public static boolean onLunar() {
        if (lunar == null) lunar = detectLunar();
        return lunar;
    }

    private static boolean detectLunar() {
        if (Boolean.getBoolean("fellesvisuals.pretendLunar")) return true;
        ClassLoader loader = MenuSettings.class.getClassLoader();
        for (String probe : new String[] {"com.moonsworth.lunar.genesis.Genesis", "com.moonsworth.lunar.genesis.ClientGameBootstrap"}) {
            try {
                Class.forName(probe, false, loader);
                return true;
            } catch (ClassNotFoundException | LinkageError ignored) {
                // not this one
            }
        }
        String launch = (System.getProperty("sun.java.command", "") + " " + System.getProperty("java.class.path", "")).toLowerCase(Locale.ROOT);
        return launch.contains("lunarclient") || launch.contains("ichor") || launch.contains("com.moonsworth");
    }

    private void normalize() {
        if (mainMenuBackgroundFile == null) mainMenuBackgroundFile = "";
        if (theme == null) theme = MenuTheme.NEBULA;
        if (buttonStyle == null) buttonStyle = ButtonStyle.OUTLINED;
        if (time == null) time = MenuTheme.MenuTime.AUTO;
        if (effect == null) effect = MenuTheme.MenuEffect.AUTO;
        videoVolume = bound(videoVolume, 0f, 1f, 1f);
        effectAmount = bound(effectAmount, 0.25f, 2f, 1f);
        motion = bound(motion, 0f, 2f, 1f);
        tilt = bound(tilt, 0f, 35f, 15f);
        brightness = bound(brightness, 0.5f, 1.5f, 1f);
    }

    private static float bound(float v, float min, float max, float fallback) { return Float.isFinite(v) ? Math.clamp(v, min, max) : fallback; }

    /** The scene's own time unless one is chosen. */
    public float sunAngle() {
        // A sky made only for the night stays there whatever time is picked.
        if (theme.sky != null && theme.sky.nightOnly()) return MenuTheme.MenuTime.NIGHT.sunAngle;
        return (time == MenuTheme.MenuTime.AUTO ? theme.time : time).sunAngle;
    }

    public MenuTheme.MenuEffect activeEffect() {
        // The regular panorama stays as Minecraft draws it: nothing drifts over it.
        if (theme.panorama()) return MenuTheme.MenuEffect.NONE;
        return effect == MenuTheme.MenuEffect.AUTO ? theme.effect : effect;
    }

    /** Minecraft's own buttons, logo and text. */
    public boolean defaultButtons() { return buttonStyle == ButtonStyle.DEFAULT; }

    private static MenuSettings load() {
        if (!Files.exists(FILE)) return new MenuSettings();
        try {
            MenuSettings settings = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), MenuSettings.class);
            if (settings == null) throw new JsonParseException("empty");
            settings.normalize();
            return settings;
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Could not read main menu settings; using defaults: {}", FILE, error);
            return new MenuSettings();
        }
    }

    public static void save() {
        MenuSettings settings = get();
        settings.normalize();
        Path temporary = FILE.resolveSibling("menu.json.tmp");
        try {
            Files.createDirectories(DIR);
            Files.writeString(temporary, GSON.toJson(settings), StandardCharsets.UTF_8);
            Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException error) {
            LOGGER.warn("Could not save main menu settings: {}", FILE, error);
        }
    }
}
