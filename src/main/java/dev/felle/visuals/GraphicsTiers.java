package dev.felle.visuals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.felle.visuals.theme.SettingsLayer;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Applies a {@link GraphicsTier} to the settings, reversibly: the first choice saves what was there (and what the
 * preset wrote), and Undo puts each setting back unless the player has changed it since. FellesOptimizations'
 * matching rung is called too when it is installed, so one click sets everything.
 */
public final class GraphicsTiers {
    private GraphicsTiers() {}

    /** Sets every setting of the rung. */
    public static void applyTo(SkySettings s, GraphicsTier tier) {
        for (var entry : tier.settings().entrySet()) set(s, entry.getKey(), entry.getValue());
    }

    /** The rung these settings match exactly, or null when they are a mix. */
    public static GraphicsTier current(SkySettings s) {
        for (GraphicsTier tier : GraphicsTier.values()) {
            boolean all = true;
            for (var entry : tier.settings().entrySet()) all &= matches(get(s, entry.getKey()), entry.getValue());
            if (all) return tier;
        }
        return null;
    }

    private static boolean matches(Object actual, String expected) {
        if (actual instanceof Float f) return f == Float.parseFloat(expected);
        return String.valueOf(actual).equals(expected);
    }

    private static Object get(SkySettings s, String name) {
        try {
            return SkySettings.class.getField(name).get(s);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("Unknown setting: " + name, e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void set(SkySettings s, String name, String value) {
        try {
            Field field = SkySettings.class.getField(name);
            Class<?> type = field.getType();
            Object parsed;
            if (type == boolean.class) parsed = Boolean.parseBoolean(value);
            else if (type == int.class) parsed = Integer.parseInt(value);
            else if (type == float.class) parsed = Float.parseFloat(value);
            else if (type.isEnum()) parsed = Enum.valueOf((Class<Enum>) type, value);
            else throw new IllegalArgumentException("Cannot set a " + type.getSimpleName());
            field.set(s, parsed);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("Unknown setting: " + name, e);
        }
    }

    /** Applies the rung and keeps the first snapshot in {@code undoFile} across repeated choices. */
    public static void apply(SkySettings s, GraphicsTier tier, Path undoFile) throws java.io.IOException {
        JsonObject saved = Files.isRegularFile(undoFile) ? read(undoFile) : null;
        JsonObject before = saved != null ? saved.getAsJsonObject("before") : SettingsLayer.capture(s, tier.settings().keySet());
        applyTo(s, tier);
        JsonObject record = new JsonObject();
        record.add("before", before);
        record.add("applied", SettingsLayer.capture(s, tier.settings().keySet()));
        write(undoFile, record);
    }

    public static boolean canUndo(Path undoFile) { return Files.isRegularFile(undoFile); }

    /** Puts back what was there before the first choice, except what has been changed since. */
    public static void undo(SkySettings s, Path undoFile) throws java.io.IOException {
        if (!Files.isRegularFile(undoFile)) return;
        JsonObject saved = read(undoFile);
        SettingsLayer.restore(s, saved.getAsJsonObject("before"), saved.getAsJsonObject("applied"));
        Files.delete(undoFile);
    }

    private static JsonObject read(Path file) throws java.io.IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static void write(Path file, JsonObject record) throws java.io.IOException {
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, record.toString(), StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    // ------------------------------------------------------------------ in the game

    private static Path undoFile() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals-graphics-undo.json");
    }

    /** One click: this mod's settings, then FellesOptimizations' (Minecraft, Sodium and its features) when installed. */
    public static String choose(GraphicsTier tier) {
        String own = visualsOnly(tier.label);
        String other = optimizations("applyTier", tier);
        return other == null ? own : own + " " + other;
    }

    public static String undoChoice() {
        String own = undoVisualsOnly();
        String other = optimizations("undoOwn", null);
        return own == null ? other : other == null ? own : own + " " + other;
    }

    /** Only this mod's rung; FellesOptimizations calls this one so the two never call each other in a loop. */
    public static String visualsOnly(String tierName) {
        GraphicsTier tier = GraphicsTier.fromName(tierName);
        if (tier == null) return null;
        try {
            apply(FellesVisualsClient.settings(), tier, undoFile());
            FellesVisualsClient.saveSettings();
            return tier.label + " applied to the sky, shadows, reflections, weather and lighting.";
        } catch (java.io.IOException e) {
            return "Felles Visuals unchanged: could not save the undo snapshot (" + e.getMessage() + ").";
        }
    }

    /** Null when there was nothing to restore. */
    public static String undoVisualsOnly() {
        if (!canUndo(undoFile())) return null;
        try {
            undo(FellesVisualsClient.settings(), undoFile());
            FellesVisualsClient.saveSettings();
            return "Restored your previous sky, shadow, reflection, weather and lighting settings.";
        } catch (java.io.IOException e) {
            return "Could not restore Felles Visuals: " + e.getMessage();
        }
    }

    public static boolean canUndoChoice() { return canUndo(undoFile()); }

    /** Calls FellesOptimizations' preset code by name, so neither mod needs the other. */
    private static String optimizations(String method, GraphicsTier tier) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("fellesoptimizations")) return null;
        try {
            Class<?> preset = Class.forName("dev.felle.optimizations.diag.PerformancePreset");
            Object lines;
            if (tier == null) {
                lines = preset.getMethod(method).invoke(null);
            } else {
                Class<?> ladder = Class.forName("dev.felle.optimizations.core.GraphicsTier");
                Object rung = ladder.getMethod("fromName", String.class).invoke(null, tier.label);
                lines = preset.getMethod(method, ladder, boolean.class).invoke(null, rung, false);
            }
            return lines instanceof java.util.List<?> list ? String.join(" ", list.stream().map(String::valueOf).toList()) : null;
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }
}
