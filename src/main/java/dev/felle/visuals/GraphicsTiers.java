package dev.felle.visuals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.felle.visuals.theme.SettingsLayer;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Applies a {@link GraphicsTier} to the settings, reversibly: the first choice saves what was there (and what the
 * preset wrote), and Undo puts each setting back unless the player has changed it since. FellesOptimizations'
 * matching rung is called too when it is installed, so one click sets everything.
 */
public final class GraphicsTiers {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");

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
    public static void apply(SkySettings s, GraphicsTier tier, Path undoFile) throws IOException {
        apply(s, tier, undoFile, null);
    }

    // The standalone API edits a supplied settings object. In game, also commit the profile before publishing it.
    static synchronized void apply(SkySettings s, GraphicsTier tier, Path undoFile, Path profile) throws IOException {
        Snapshot saved = read(undoFile);
        SkySettings staged = s.copyForPreset();
        var keys = tier.settings().keySet();
        JsonObject before = SettingsLayer.capture(s, keys);
        // Older versions may have owned fewer fields. Keep the first values for all settings they covered.
        if (saved != null) saved.before().entrySet().forEach(e -> before.add(e.getKey(), e.getValue()));
        applyTo(staged, tier);
        JsonObject record = new JsonObject();
        record.add("before", before);
        record.add("applied", SettingsLayer.capture(staged, keys));
        String text = record.toString();
        try {
            validate(JsonParser.parseString(text).getAsJsonObject().getAsJsonObject("before"));
        } catch (RuntimeException error) {
            throw new IOException("Cannot safely undo this preset. Visuals settings unchanged.", error);
        }
        Path backup = null;
        try {
            if (saved != null && profile != null) {
                backup = Files.createTempFile(undoFile.toAbsolutePath().getParent(), undoFile.getFileName() + ".", ".rollback");
                Files.writeString(backup, saved.text());
            }
            if (saved != null) requireSame(undoFile, saved.text());
            else if (!Files.notExists(undoFile, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Undo file appeared");
            SettingsFiles.write(undoFile, text);
        } catch (IOException | RuntimeException error) {
            discard(backup);
            throw new IOException("Could not save the Visuals undo file. Settings unchanged.", error);
        }
        try {
            if (profile != null) staged.saveChecked(profile);
        } catch (IOException | RuntimeException error) {
            try {
                requireSame(undoFile, text);
                if (backup == null) Files.delete(undoFile);
                else Files.move(backup, undoFile, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException rollback) {
                error.addSuppressed(rollback);
                String recovery = backup == null ? "Check the undo file." : "Previous undo saved as " + backup.getFileName();
                throw new IOException("Visuals settings unchanged. " + recovery, error);
            }
            throw new IOException("Could not save Visuals settings. No changes made.", error);
        }
        applyTo(s, tier);
        discard(backup);
    }

    public static boolean canUndo(Path undoFile) { return Files.isRegularFile(undoFile); }

    /** Puts back what was there before the first choice, except what has been changed since. */
    public static void undo(SkySettings s, Path undoFile) throws IOException {
        undo(s, undoFile, null);
    }

    static synchronized boolean undo(SkySettings s, Path undoFile, Path profile) throws IOException {
        Snapshot saved = read(undoFile);
        if (saved == null) return false;
        if (profile != null) {
            SkySettings staged = s.copyForPreset();
            SettingsLayer.restore(staged, saved.before(), saved.applied());
            try {
                staged.saveChecked(profile);
            } catch (IOException | RuntimeException error) {
                throw new IOException("Could not save Visuals settings. Undo is still available.", error);
            }
        }
        SettingsLayer.restore(s, saved.before(), saved.applied());
        try {
            requireSame(undoFile, saved.text());
            Files.delete(undoFile);
        } catch (IOException | RuntimeException error) {
            throw new IOException("Visuals settings restored. Could not remove the undo file.", error);
        }
        return true;
    }

    private record Snapshot(String text, JsonObject before, JsonObject applied) {}

    private static Snapshot read(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Expected a regular file");
            String text = Files.readString(file);
            JsonObject record = JsonParser.parseString(text).getAsJsonObject();
            JsonObject before = record.getAsJsonObject("before");
            JsonObject applied = record.getAsJsonObject("applied");
            if (record.size() != 2 || before == null || applied == null || before.size() == 0 || !before.keySet().equals(applied.keySet())
                    || !GraphicsTier.LOW.settings().keySet().containsAll(before.keySet()))
                throw new IllegalArgumentException("Invalid preset fields");
            validate(before);
            validate(applied);
            return new Snapshot(text, before, applied);
        } catch (IOException | RuntimeException error) {
            throw new IOException("Could not read the Visuals undo file. Settings unchanged.", error);
        }
    }

    private static void validate(JsonObject values) {
        // Round-trip with the actual field types and bounds before allowing a restore on the live object.
        SkySettings test = new SkySettings();
        values.entrySet().forEach(e -> set(test, e.getKey(), e.getValue().getAsJsonPrimitive().getAsString()));
        test.normalize();
        // Compare the JSON representation so a saved decimal such as 12.1f survives float conversion.
        String normalized = SettingsLayer.capture(test, values.keySet()).toString();
        if (!JsonParser.parseString(normalized).equals(values))
            throw new IllegalArgumentException("Invalid preset value");
    }

    private static void requireSame(Path file, String text) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !Files.readString(file).equals(text))
            throw new IOException("The undo file changed during the operation");
    }

    private static void discard(Path backup) {
        if (backup == null) return;
        try {
            Files.deleteIfExists(backup);
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not remove temporary Visuals undo copy", error);
        }
    }

    // ------------------------------------------------------------------ in the game

    private static Path undoFile() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals-graphics-undo.json");
    }

    /** One click: this mod's settings, then FellesOptimizations' (Minecraft, Sodium and its features) when installed. */
    public static String choose(GraphicsTier tier) {
        return choose(tier, true);
    }

    public static String undoChoice() {
        return undoChoice(true);
    }

    /** Only this mod's rung; FellesOptimizations calls this one so the two never call each other in a loop. */
    public static String visualsOnly(String tierName) {
        GraphicsTier tier = GraphicsTier.fromName(tierName);
        return tier == null ? null : choose(tier, false);
    }

    private static String choose(GraphicsTier tier, boolean paired) {
        try {
            apply(FellesVisualsClient.settings(), tier, undoFile(), FellesVisualsClient.CONFIG);
        } catch (IOException | RuntimeException error) {
            return failure(error);
        }
        String own = tier.label + " applied to Visuals.";
        String other = paired ? optimizations("applyTier", tier) : null;
        return other == null ? own : own + " " + other;
    }

    /** Null when there was nothing to restore. */
    public static String undoVisualsOnly() {
        return undoChoice(false);
    }

    private static String undoChoice(boolean paired) {
        try {
            if (!undo(FellesVisualsClient.settings(), undoFile(), FellesVisualsClient.CONFIG))
                return paired ? "No Visuals preset to undo." : null;
        } catch (IOException | RuntimeException error) {
            return failure(error);
        }
        String own = "Previous Visuals settings restored.";
        String other = paired ? optimizations("undoOwn", null) : null;
        return other == null ? own : own + " " + other;
    }

    private static String failure(Exception error) {
        LOGGER.log(Level.WARNING, "Could not complete the Visuals preset change", error);
        return error instanceof IOException ? error.getMessage() : "Could not complete the Visuals preset change.";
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
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not complete the paired graphics preset change", error);
            return "Check Felles Optimizations settings.";
        }
    }
}
