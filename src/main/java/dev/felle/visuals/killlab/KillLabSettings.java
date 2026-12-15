package dev.felle.visuals.killlab;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.felle.visuals.SettingsFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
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
        normalizeSettings();
    }

    /** Return true if resolving invalid names or duplicate IDs would lose the original spelling or assignment. */
    private boolean normalizeSettings() {
        if (playerPreset == null) playerPreset = "Disintegrate";
        if (mobPreset == null) mobPreset = VANILLA;
        if (mobOverrides == null) mobOverrides = new LinkedHashMap<>();
        // The editor replaces and removes by name. A damaged entry must never take a working preset's name.
        var builtInNames = builtIns().stream().map(p -> p.name).toList();
        var reserved = new HashSet<>(builtInNames);
        if (custom == null) custom = new ArrayList<>();
        for (KillPreset p : custom) if (p != null && p.name != null && !p.name.isBlank()) reserved.add(p.name);
        var assigned = new HashSet<>(builtInNames);
        List<KillPreset> cleanPresets = new ArrayList<>();
        int nextId = 1;
        boolean repaired = false;
        for (KillPreset preset : custom) {
            if (preset == null) continue;
            if (preset.builtIn()) preset = preset.copy(preset.name);
            String original = preset.name;
            preset.normalize();
            if (original != null && original.length() > preset.name.length()
                    && Character.isHighSurrogate(preset.name.charAt(preset.name.length() - 1)))
                preset.name = preset.name.substring(0, preset.name.length() - 1);
            if (builtInNames.contains(preset.name)) preset.name = preset.name + " (custom)";
            if (assigned.contains(preset.name) || (!preset.name.equals(original) && reserved.contains(preset.name))) {
                do { preset.name = "Custom " + nextId++; }
                while (reserved.contains(preset.name) || assigned.contains(preset.name));
            }
            repaired |= !preset.name.equals(original);
            assigned.add(preset.name);
            cleanPresets.add(preset);
        }
        custom = cleanPresets;
        Map<String, String> clean = new LinkedHashMap<>();
        mobOverrides.forEach((id, name) -> {
            String key = normalizeMobId(id);
            if (!key.isEmpty() && name != null) clean.put(key, name);
        });
        repaired |= clean.size() != mobOverrides.size();
        mobOverrides = clean;
        return repaired;
    }

    static boolean flag(JsonElement value) {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
    }

    static boolean finite(JsonElement value) {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() && Float.isFinite(value.getAsFloat());
    }

    static boolean color(JsonElement value) {
        if (!finite(value)) return false;
        try {
            value.getAsBigDecimal().intValueExact();
            return true;
        } catch (ArithmeticException | NumberFormatException invalid) {
            return false;
        }
    }

    private static boolean name(JsonElement value) {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && !value.getAsString().isBlank();
    }

    private static <T extends Enum<T>> boolean choice(JsonElement value, Class<T> type) {
        if (!name(value)) return false;
        try {
            Enum.valueOf(type, value.getAsString());
            return true;
        } catch (IllegalArgumentException unknown) {
            return false;
        }
    }

    private static boolean validPresetField(String field, JsonElement value) {
        return switch (field) {
            case "motion" -> choice(value, DeathMotion.class);
            case "effectA", "effectB" -> choice(value, DeathEffect.class);
            case "sound" -> choice(value, DeathSound.class);
            case "colorA", "colorB" -> color(value);
            case "amount", "speed" -> finite(value);
            case "hideVanillaPoof" -> flag(value);
            default -> true;
        };
    }

    // Signal a partial read to SettingsFiles so it keeps the original on the next save. Its ordinary
    // per-field recovery would otherwise drop the entire custom array for a single bad preset.
    private static final class Recovered extends IllegalArgumentException {
        final KillLabSettings settings;
        Recovered(KillLabSettings settings) { this.settings = settings; }
    }

    private static KillLabSettings decode(String text) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        boolean damaged = root.entrySet().removeIf(e -> switch (e.getKey()) {
            case "enabled" -> !flag(e.getValue());
            case "playerPreset", "mobPreset" -> !name(e.getValue());
            case "mobOverrides" -> !e.getValue().isJsonObject();
            case "custom" -> !e.getValue().isJsonArray();
            default -> false;
        });
        if (root.has("mobOverrides")) {
            damaged |= root.getAsJsonObject("mobOverrides").entrySet().removeIf(e ->
                    normalizeMobId(e.getKey()).isEmpty() || !name(e.getValue()));
        }
        if (root.has("custom")) {
            var entries = root.getAsJsonArray("custom").iterator();
            while (entries.hasNext()) {
                var entry = entries.next();
                if (!entry.isJsonObject()) {
                    entries.remove();
                    damaged = true;
                    continue;
                }
                JsonObject preset = entry.getAsJsonObject();
                if (!preset.has("name") || !name(preset.get("name"))) {
                    preset.add("name", com.google.gson.JsonNull.INSTANCE);
                    damaged = true;
                }
                damaged |= preset.entrySet().removeIf(e -> !validPresetField(e.getKey(), e.getValue()));
            }
        }
        KillLabSettings settings = GSON.fromJson(root, KillLabSettings.class);
        if (settings.normalizeSettings() || damaged) throw new Recovered(settings);
        return settings;
    }

    public static KillLabSettings load(Path file) {
        try {
            KillLabSettings settings = SettingsFiles.read(file, KillLabSettings::decode);
            return settings != null ? settings : new KillLabSettings();
        } catch (Recovered recovered) {
            LOGGER.warning("Recovered readable Kill Lab presets and settings from " + file.getFileName());
            return recovered.settings;
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not read Kill Lab settings; using defaults: " + file, error);
            return new KillLabSettings();
        }
    }

    public void save(Path file) {
        try {
            normalize();
            SettingsFiles.write(file, GSON.toJson(this) + System.lineSeparator());
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not save Kill Lab settings: " + file, error);
        }
    }
}
