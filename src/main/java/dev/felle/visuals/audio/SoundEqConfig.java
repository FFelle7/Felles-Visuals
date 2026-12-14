package dev.felle.visuals.audio;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Settings and presets for the Sound Equalizer module, stored in {@code config/fellesvisuals-eq.json}. */
public final class SoundEqConfig {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record Preset(String name, float preamp, float bassBoost, float trebleBoost, float[] gains) {}

    public static final Map<String, Preset> PRESETS = new LinkedHashMap<>();

    static {
        preset("Flat", 0f, 0f, 0f, 0, 0, 0, 0, 0, 0, 0, 0);
        preset("Bass Boost", -4f, 0f, 0f, 6, 6, 2, 0, 0, 0, 0, 0);
        preset("Super Bass", -8f, 0f, 0f, 14, 12, 4, -2, 0, 0, -1, 0);
        preset("V-Shape", -4f, 0f, 0f, 6, 4, -1, -3, -1, 3, 5, 4);
        preset("Footsteps", -3f, 0f, 0f, -6, -4, -2, 1, 4, 6, 3, 0);
        preset("Night", 0f, 0f, 0f, -8, -5, 0, 0, 0, -2, -3, -4);
    }

    private static void preset(String name, float preamp, float bassBoost, float trebleBoost, float... gains) {
        PRESETS.put(name, new Preset(name, preamp, bassBoost, trebleBoost, gains));
    }

    public static List<String> presetNames() {
        return List.copyOf(PRESETS.keySet());
    }

    public boolean enabled = false;
    public String preset = "Bass Boost";
    public float bassBoost = 0f;
    public float trebleBoost = 0f;
    public float preamp = -4f;
    public boolean limiter = true;
    public float[] gains = new float[] {6f, 6f, 2f, 0f, 0f, 0f, 0f, 0f};

    public SoundEqConfig copy() {
        SoundEqConfig c = new SoundEqConfig();
        c.enabled = enabled;
        c.preset = preset;
        c.bassBoost = bassBoost;
        c.trebleBoost = trebleBoost;
        c.preamp = preamp;
        c.limiter = limiter;
        c.gains = gains == null ? new float[SoundEqMath.BAND_COUNT] : gains.clone();
        return c;
    }

    public void applyPreset(String name) {
        Preset p = PRESETS.get(name);
        if (p == null) return;
        preset = p.name();
        preamp = p.preamp();
        bassBoost = p.bassBoost();
        trebleBoost = p.trebleBoost();
        gains = p.gains().clone();
        sanitize();
    }

    public void reset() {
        applyPreset("Flat");
    }

    public SoundEqConfig sanitize() {
        float[] clean = new float[SoundEqMath.BAND_COUNT];
        if (gains != null) {
            for (int i = 0; i < Math.min(clean.length, gains.length); i++) clean[i] = SoundEqMath.clampDb(gains[i]);
        }
        gains = clean;
        bassBoost = clamp(bassBoost, 0f, 24f);
        trebleBoost = clamp(trebleBoost, -12f, 18f);
        preamp = clamp(preamp, -24f, 0f);
        if (preset == null || preset.isBlank()) preset = "Custom";
        return this;
    }

    public boolean isActive() {
        return enabled && (!SoundEqMath.isFlat(this) || limiter);
    }

    public static SoundEqConfig load(Path file) {
        if (file == null || !Files.isRegularFile(file)) return new SoundEqConfig().sanitize();
        try {
            SoundEqConfig loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), SoundEqConfig.class);
            return loaded == null ? new SoundEqConfig().sanitize() : loaded.sanitize();
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not read sound EQ settings; using defaults", error);
            return new SoundEqConfig().sanitize();
        }
    }

    public void save(Path file) {
        if (file == null) return;
        sanitize();
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(this), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ignored) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            LOGGER.log(Level.WARNING, "Could not save sound EQ settings", error);
        }
    }

    private static float clamp(float v, float lo, float hi) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return lo <= 0f && hi >= 0f ? 0f : lo;
        return Math.max(lo, Math.min(hi, v));
    }
}
