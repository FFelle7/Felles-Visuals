package dev.felle.visuals.killlab;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.felle.visuals.SettingsFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.fabricmc.loader.api.FabricLoader;

/** What a hit looks like; saved to config/fellesvisuals/impacts.json. Only you see it. */
public final class ImpactSettings {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean enabled = true;
    public int color = 0xFFC24A;
    public float strength = 1f;
    /** The wave of energy that runs over the body in place of the red tint. */
    public boolean bodyWave = true;
    public boolean groundRipple = true, sparks = true, arcs = true;
    /** Hides vanilla's hearts, crit stars and sweep marks around a hit. */
    public boolean hideVanillaParticles = false;
    /** Off: every living thing you can see reacts to its hits. */
    public boolean onlyMyHits = false;

    private void normalize() {
        color &= 0xFFFFFF;
        strength = Float.isFinite(strength) ? Math.clamp(strength, 0.25f, 2f) : 1f;
    }

    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("impacts.json"); }

    static ImpactSettings load() {
        try {
            return load(path());
        } catch (RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not locate impact settings", error);
            return new ImpactSettings();
        }
    }

    static ImpactSettings load(Path file) {
        try {
            ImpactSettings loaded = SettingsFiles.read(file, text -> {
                var root = JsonParser.parseString(text).getAsJsonObject();
                for (var entry : root.entrySet()) {
                    boolean valid = switch (entry.getKey()) {
                        case "enabled", "bodyWave", "groundRipple", "sparks", "arcs",
                                "hideVanillaParticles", "onlyMyHits" -> KillLabSettings.flag(entry.getValue());
                        case "strength" -> KillLabSettings.finite(entry.getValue());
                        case "color" -> KillLabSettings.color(entry.getValue());
                        default -> true;
                    };
                    if (!valid) throw new JsonParseException("Invalid impact setting " + entry.getKey());
                }
                return GSON.fromJson(root, ImpactSettings.class);
            });
            if (loaded == null) return new ImpactSettings();
            loaded.normalize();
            return loaded;
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not read impact settings: " + file, error);
            return new ImpactSettings();
        }
    }

    public void save() {
        try {
            save(path());
        } catch (RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not locate impact settings", error);
        }
    }

    void save(Path file) {
        try {
            normalize();
            SettingsFiles.write(file, GSON.toJson(this));
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not save impact settings: " + file, error);
        }
    }
}
