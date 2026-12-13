package dev.felle.visuals.killlab;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Kill Lab configuration: your saved presets and which preset plays for players, for all mobs, and for
 * specific mob ids. Built-in presets are not saved; they always exist. Independent of Minecraft for tests.
 */
public final class KillLabSettings {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String VANILLA = "Vanilla";

    public boolean enabled = true;
    public String playerPreset = "Disintegrate", mobPreset = VANILLA;
    /** Mob id (e.g. "minecraft:zombie") to preset name; checked before the all-mobs preset. */
    public Map<String, String> mobOverrides = new LinkedHashMap<>();
    public List<KillPreset> custom = new ArrayList<>();

    public static List<KillPreset> builtIns() {
        return List.of(
                new KillPreset(VANILLA, DeathMotion.VANILLA, DeathEffect.NONE, DeathEffect.NONE, 0xFFFFFF, 0xFFFFFF, DeathSound.NONE),
                new KillPreset("Instant Disappear", DeathMotion.INSTANT, DeathEffect.NONE, DeathEffect.NONE, 0xFFFFFF, 0xFFFFFF, DeathSound.NONE),
                new KillPreset("Disintegrate", DeathMotion.DISSOLVE, DeathEffect.NONE, DeathEffect.NONE, 0xFF8A3C, 0xFFD27A, DeathSound.NONE),
                new KillPreset("Soul Rise", DeathMotion.FLOAT, DeathEffect.SOUL_WISPS, DeathEffect.TOTEM_RINGS, 0x6FE3FF, 0xB9F4FF, DeathSound.SOUL),
                new KillPreset("Ember Fade", DeathMotion.DISSOLVE, DeathEffect.EMBERS, DeathEffect.NONE, 0xFF7A2A, 0xFFC857, DeathSound.NONE),
                new KillPreset("Shatter", DeathMotion.DISSOLVE, DeathEffect.SHOCKWAVE, DeathEffect.NONE, 0xA8D8FF, 0xFFFFFF, DeathSound.GLASS),
                new KillPreset("Thunder Judge", DeathMotion.LAUNCH, DeathEffect.LIGHTNING, DeathEffect.SHOCKWAVE, 0xC9D8FF, 0x7FA6FF, DeathSound.THUNDER),
                new KillPreset("Glitch Out", DeathMotion.SPIN, DeathEffect.GLITCH, DeathEffect.NONE, 0xFF3B8D, 0x3BF0FF, DeathSound.AMETHYST),
                new KillPreset("Celebration", DeathMotion.COLLAPSE, DeathEffect.CONFETTI, DeathEffect.TOTEM_RINGS, 0xFFD23F, 0xFF5CA8, DeathSound.FIREWORK));
    }

    private transient List<KillPreset> builtInCache;

    /** Built-ins first, then your saved presets. */
    public List<KillPreset> all() {
        if (builtInCache == null) builtInCache = builtIns();
        List<KillPreset> list = new ArrayList<>(builtInCache);
        list.addAll(custom);
        return list;
    }

    public KillPreset find(String name) {
        for (KillPreset preset : all()) if (preset.name.equals(name)) return preset;
        return all().getFirst();
    }

    /** The preset for a dying entity: players, a specific mob id, or all mobs. Null means "do nothing". */
    public KillPreset resolve(boolean player, String mobId) {
        if (!enabled) return null;
        String name = player ? playerPreset : mobOverrides.getOrDefault(mobId, mobPreset);
        KillPreset preset = find(name);
        return preset.isVanilla() ? null : preset;
    }

    /** A free name like "My preset 3". */
    public String nextName(String base) {
        for (int i = 1; ; i++) {
            String candidate = base + " " + i;
            if (all().stream().noneMatch(p -> p.name.equalsIgnoreCase(candidate))) return candidate;
        }
    }

    public static String normalizeMobId(String raw) {
        String id = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (id.isEmpty()) return "";
        if (!id.contains(":")) id = "minecraft:" + id;
        return id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") ? id : "";
    }

    public void normalize() {
        if (playerPreset == null) playerPreset = "Disintegrate";
        if (mobPreset == null) mobPreset = VANILLA;
        if (mobOverrides == null) mobOverrides = new LinkedHashMap<>();
        if (custom == null) custom = new ArrayList<>();
        custom.removeIf(p -> p == null);
        List<String> builtInNames = builtIns().stream().map(p -> p.name).toList();
        for (KillPreset preset : custom) {
            preset.normalize();
            preset.builtIn = false;
            if (builtInNames.contains(preset.name)) preset.name = preset.name + " (custom)";
        }
        Map<String, String> clean = new LinkedHashMap<>();
        mobOverrides.forEach((id, name) -> {
            String key = normalizeMobId(id);
            if (!key.isEmpty() && name != null) clean.put(key, name);
        });
        mobOverrides = clean;
    }

    public static KillLabSettings load(Path file) {
        if (!Files.exists(file)) return new KillLabSettings();
        try {
            KillLabSettings settings = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), KillLabSettings.class);
            if (settings == null) throw new JsonParseException("empty");
            settings.normalize();
            return settings;
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not read Kill Lab settings; using defaults: " + file, error);
            return new KillLabSettings();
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
            LOGGER.log(Level.WARNING, "Could not save Kill Lab settings: " + file, error);
        }
    }
}
