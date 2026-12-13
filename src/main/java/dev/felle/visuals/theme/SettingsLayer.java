package dev.felle.visuals.theme;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.List;

/**
 * Makes a preset reversible. Capture the fields a preset owns before and after applying it; when the preset is
 * taken off, each field returns to its earlier value, except a field the user has changed in the meantime.
 */
public final class SettingsLayer {
    private static final Gson GSON = new Gson();

    private SettingsLayer() {}

    /** Every public, saved field of {@code target}. */
    public static List<String> allFields(Object target) {
        return java.util.Arrays.stream(target.getClass().getFields())
            .filter(f -> !Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers()) && !Modifier.isTransient(f.getModifiers()))
            .map(Field::getName).toList();
    }

    public static JsonObject capture(Object target, Collection<String> fields) {
        JsonObject out = new JsonObject();
        for (String name : fields) {
            try {
                Field field = target.getClass().getField(name);
                out.add(name, GSON.toJsonTree(field.get(target), field.getGenericType()));
            } catch (ReflectiveOperationException e) {
                throw new IllegalArgumentException("Unknown setting: " + name, e);
            }
        }
        return out;
    }

    /** Puts {@code before} back, leaving alone any field that no longer holds the value in {@code applied}. */
    public static void restore(Object target, JsonObject before, JsonObject applied) {
        if (before == null || applied == null) return;
        for (var entry : before.entrySet()) {
            String name = entry.getKey();
            try {
                Field field = target.getClass().getField(name);
                JsonElement current = GSON.toJsonTree(field.get(target), field.getGenericType());
                if (!current.equals(applied.get(name))) continue;
                field.set(target, GSON.fromJson(entry.getValue(), field.getGenericType()));
            } catch (ReflectiveOperationException e) {
                // A setting removed in a later version has nothing to restore.
            }
        }
    }
}
