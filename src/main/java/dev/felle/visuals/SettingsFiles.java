package dev.felle.visuals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;

/** UTF-8 settings files. Reading never changes the profile, even when recovery is needed. */
public final class SettingsFiles {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Set<Path> unreadable = new HashSet<>();

    private SettingsFiles() {}

    /** For settings that already validate each field separately. */
    public static JsonObject readObject(Path file) throws IOException {
        return read(file, text -> JsonParser.parseString(text).getAsJsonObject());
    }

    /** Returns null for a missing file. The decoder must be pure, as it can be retried per field. */
    public static synchronized <T> T read(Path file, Function<String, T> decode) throws IOException {
        Path path = file.toAbsolutePath().normalize();
        if (Files.notExists(path)) {
            unreadable.remove(path);
            return null;
        }
        // Keep only the path, never a copy of the player's settings in a global cache.
        unreadable.add(path);
        String text = Files.readString(path);
        try {
            T value = Objects.requireNonNull(decode.apply(text), "Empty settings file");
            unreadable.remove(path);
            return value;
        } catch (JsonParseException | NumberFormatException invalid) {
            // A valid object with one bad value can still supply all its other preferences.
            JsonObject fields = JsonParser.parseString(text).getAsJsonObject();
            JsonObject valid = new JsonObject();
            for (var entry : fields.entrySet()) {
                JsonObject one = new JsonObject();
                one.add(entry.getKey(), entry.getValue());
                try {
                    decode.apply(one.toString());
                    valid.add(entry.getKey(), entry.getValue());
                } catch (JsonParseException | NumberFormatException ignored) {
                    // This field will use the default. Keep the original file on the next save.
                }
            }
            LOGGER.warning("Recovered readable settings from " + path.getFileName());
            return Objects.requireNonNull(decode.apply(valid.toString()));
        }
    }

    public static synchronized void write(Path file, String text) throws IOException {
        Path path = file.toAbsolutePath().normalize();
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), path.getFileName() + ".", ".tmp");
        try {
            Files.writeString(temporary, text);
            if (unreadable.contains(path) && !Files.notExists(path)) {
                if (!Files.isRegularFile(path)) throw new IOException("Expected a regular settings file");
                Path copy = path.resolveSibling(path.getFileName() + ".unreadable");
                try {
                    Files.copy(path, copy);
                } catch (FileAlreadyExistsException previous) {
                    copy = path.resolveSibling(path.getFileName() + "." + UUID.randomUUID() + ".unreadable");
                    Files.copy(path, copy);
                }
                LOGGER.warning("Kept the original settings in " + copy.getFileName());
            }
            unreadable.remove(path);
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
