package dev.felle.visuals.hdr;

import dev.felle.visuals.SettingsFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Optional display tuning for over-bright SDR Minecraft output viewed through HDR displays. */
public final class HdrSettings {
    public static final class Config {
        public boolean enabled = false;
        public float exposure = 0.85f;
        public float highlights = 0.55f;
        public float bloomReduction = 0.5f;
        public void normalize() {
            exposure = bound(exposure, 0.4f, 1.4f, 0.85f);
            highlights = bound(highlights, 0f, 1f, 0.55f);
            bloomReduction = bound(bloomReduction, 0f, 1f, 0.5f);
        }
        private static float bound(float n, float min, float max, float fallback) {
            return Float.isFinite(n) ? Math.clamp(n, min, max) : fallback;
        }
    }
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals-hdr.json");
    public static final Config CONFIG = load();
    private HdrSettings() {}
    private static Config load() {
        try {
            if (Files.exists(PATH)) {
                Config c = SettingsFiles.read(PATH, text -> GSON.fromJson(text, Config.class));
                if (c != null) { c.normalize(); return c; }
            }
        } catch (Exception e) { org.slf4j.LoggerFactory.getLogger("FellesVisuals").warn("Could not load HDR tuning settings", e); }
        return new Config();
    }
    public static void save() {
        CONFIG.normalize();
        try { Files.createDirectories(PATH.getParent()); SettingsFiles.write(PATH, GSON.toJson(CONFIG)); }
        catch (Exception e) { org.slf4j.LoggerFactory.getLogger("FellesVisuals").warn("Could not save HDR tuning settings", e); }
    }
}
