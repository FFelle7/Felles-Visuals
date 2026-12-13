package dev.felle.visuals.portal;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import java.util.logging.Logger;

/** How Nether and End portals look, and what travelling through them looks like; saved to config/fellesvisuals/portals.json. */
public final class PortalSettings {
    /** The interior's look; ids are read by portal_surface.fsh. */
    public enum Look {
        VORTEX("Vortex"), RIFT("Rift"), STARFIELD("Starfield"), LIQUID("Liquid");
        public final String label;
        Look(String label) { this.label = label; }
    }

    /** What covers the screen while you stand in a Nether portal. */
    public enum Entry {
        WARP("Warp tunnel"), VEIL("Soft veil"), VANILLA("Vanilla");
        public final String label;
        Entry(String label) { this.label = label; }
    }

    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean netherEnabled = true, endEnabled = true;
    public Look netherLook = Look.VORTEX, endLook = Look.STARFIELD;
    public int netherColor = 0xB45CFF, netherColor2 = 0x3A0E8A, endColor = 0x8FE3FF, endColor2 = 0x2A1450;
    /** Swirl speed 0..4, depth 0..2, edge glow 0..2, shimmer 0..1. */
    public float speed = 1f, depth = 1f, glow = 0.8f, shimmer = 0.5f;
    public Entry entry = Entry.WARP;
    public boolean loadingScreen = true, arrival = true;

    void normalize() {
        if (netherLook == null) netherLook = Look.VORTEX;
        if (endLook == null) endLook = Look.STARFIELD;
        if (entry == null) entry = Entry.WARP;
        netherColor &= 0xFFFFFF; netherColor2 &= 0xFFFFFF; endColor &= 0xFFFFFF; endColor2 &= 0xFFFFFF;
        speed = bound(speed, 0, 4, 1);
        depth = bound(depth, 0, 2, 1);
        glow = bound(glow, 0, 2, 0.8f);
        shimmer = bound(shimmer, 0, 1, 0.5f);
    }

    private static float bound(float v, float min, float max, float fallback) { return Float.isFinite(v) ? Math.clamp(v, min, max) : fallback; }

    public static PortalSettings load(Path file) {
        if (!Files.exists(file)) return new PortalSettings();
        try {
            PortalSettings settings = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), PortalSettings.class);
            if (settings == null) throw new JsonParseException("empty");
            settings.normalize();
            return settings;
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not read portal settings; using defaults: " + file, error);
            return new PortalSettings();
        }
    }

    public void save(Path file) {
        normalize();
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(temporary, GSON.toJson(this) + System.lineSeparator(), StandardCharsets.UTF_8);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            LOGGER.log(Level.WARNING, "Could not save portal settings: " + file, error);
        }
    }
}
