package dev.felle.visuals.killlab;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** What a hit looks like; saved to config/fellesvisuals/impacts.json. Only you see it. */
public final class ImpactSettings {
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
            Path path = path();
            if (Files.exists(path)) {
                ImpactSettings loaded = GSON.fromJson(Files.readString(path), ImpactSettings.class);
                if (loaded != null) { loaded.normalize(); return loaded; }
            }
        } catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not read impact settings", e); }
        return new ImpactSettings();
    }

    public void save() {
        normalize();
        try { Path path = path(); Files.createDirectories(path.getParent()); Files.writeString(path, GSON.toJson(this)); }
        catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not save impact settings", e); }
    }
}
