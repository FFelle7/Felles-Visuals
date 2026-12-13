package dev.felle.visuals.cosmetics.hat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** The hat you wear, its colour and where each hat sits; saved to config/fellesvisuals/hats.json. */
public final class HatSettings {
    public static final String CROWN = "builtin:crown", HALO = "builtin:halo", STRAW = "builtin:straw";
    public static final String SILVER_HORNS = "builtin:horns_silver", GOLD_HORNS = "builtin:horns_gold";
    public static final String SERAPH_HALO = "builtin:seraph_halo";
    public static final String CUSTOM_PREFIX = "custom:";
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<String, Integer> DEFAULT_COLORS = Map.of(CROWN, 0xD8263B, HALO, 0xFFD27A, STRAW, 0xF2F2F2, SERAPH_HALO, 0xB08CFF);

    public boolean enabled = false;
    public String selected = STRAW;
    public boolean hideUnderHelmet = true;
    public Map<String, Integer> colors = new LinkedHashMap<>();
    public Map<String, HatTransform> transforms = new LinkedHashMap<>();

    public static boolean builtIn(String id) {
        return STRAW.equals(id) || SILVER_HORNS.equals(id) || GOLD_HORNS.equals(id);
    }

    /** Built-in hats with a colour choice; the horns' metal is their look. */
    public static boolean recolourable(String id) { return STRAW.equals(id); }

    public int color(String id) {
        Integer chosen = colors.get(id);
        return (chosen != null ? chosen : DEFAULT_COLORS.getOrDefault(id, 0xFFFFFF)) & 0xFFFFFF;
    }

    public HatTransform transform(String id) { return transforms.getOrDefault(id, HatTransform.DEFAULT); }

    public void setTransform(String id, HatTransform transform) {
        Map<String, HatTransform> next = new LinkedHashMap<>(transforms);
        next.put(id, transform.sanitized());
        transforms = next;
    }

    public void setColor(String id, int rgb) {
        Map<String, Integer> next = new LinkedHashMap<>(colors);
        next.put(id, rgb & 0xFFFFFF);
        colors = next;
    }

    /** Forgets everything about a hat, e.g. after its model is removed. */
    public void forget(String id) {
        Map<String, HatTransform> t = new LinkedHashMap<>(transforms);
        Map<String, Integer> c = new LinkedHashMap<>(colors);
        t.remove(id);
        c.remove(id);
        transforms = t;
        colors = c;
        if (id.equals(selected)) { selected = STRAW; enabled = false; }
    }

    void normalize() {
        if (selected == null || dev.felle.visuals.cosmetics.CosmeticCatalog.retiredHat(selected)
                || !(builtIn(selected) || selected.startsWith(CUSTOM_PREFIX))) { selected = STRAW; enabled = false; }
        Map<String, HatTransform> cleanTransforms = new LinkedHashMap<>();
        if (transforms != null) transforms.forEach((id, t) -> { if (id != null && t != null) cleanTransforms.put(id, t.sanitized()); });
        transforms = cleanTransforms;
        Map<String, Integer> cleanColors = new LinkedHashMap<>();
        if (colors != null) colors.forEach((id, c) -> { if (id != null && c != null) cleanColors.put(id, c & 0xFFFFFF); });
        colors = cleanColors;
    }

    public static HatSettings load(Path file) {
        if (!Files.exists(file)) return new HatSettings();
        try {
            HatSettings settings = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), HatSettings.class);
            if (settings == null) throw new JsonParseException("empty");
            settings.normalize();
            return settings;
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not read hat settings; using defaults: " + file, error);
            return new HatSettings();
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
            LOGGER.log(Level.WARNING, "Could not save hat settings: " + file, error);
        }
    }
}
