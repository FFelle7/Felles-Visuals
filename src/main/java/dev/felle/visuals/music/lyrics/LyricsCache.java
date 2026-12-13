package dev.felle.visuals.music.lyrics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Bounded two-level cache of LRCLIB lookups: an access-ordered in-memory map and one JSON file per track
 * under the config directory (oldest files are pruned). "Not found" results expire so new uploads are seen.
 */
public final class LyricsCache {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    static final long DURATION_TOLERANCE_MS = 4000;
    /** 2: NetEase joined as a fallback source, so songs cached as missing under 1 get another try. */
    private static final int FORMAT_VERSION = 2;

    /** @param record null for a cached "not found" */
    public record Entry(LrclibRecord record, long durationMs, long storedAtMs) {}

    private final Path directory;
    private final int diskCapacity;
    private final long missingTtlMs;
    private final LongSupplier clock;
    private final Map<String, Entry> memory;
    private boolean diskFailed;
    private int writesSincePrune;

    public LyricsCache(Path directory, int memoryCapacity, int diskCapacity, long missingTtlMs, LongSupplier clock) {
        this.directory = directory;
        this.diskCapacity = diskCapacity;
        this.missingTtlMs = missingTtlMs;
        this.clock = clock;
        this.memory = new LinkedHashMap<>(16, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) { return size() > memoryCapacity; }
        };
    }

    public synchronized Optional<Entry> get(String key, long durationMs) {
        Entry entry = memory.get(key);
        if (entry == null) {
            entry = readDisk(key);
            if (entry != null) memory.put(key, entry);
        }
        if (entry == null || !usable(entry, durationMs)) return Optional.empty();
        return Optional.of(entry);
    }

    public synchronized void putFound(String key, long durationMs, LrclibRecord record) { put(key, new Entry(record, durationMs, clock.getAsLong())); }
    public synchronized void putMissing(String key, long durationMs) { put(key, new Entry(null, durationMs, clock.getAsLong())); }

    private boolean usable(Entry entry, long durationMs) {
        // Misses and plain-only results expire: synced lyrics may be contributed later.
        boolean expires = entry.record() == null || (!entry.record().hasSyncedLyrics() && !entry.record().instrumental());
        if (expires && clock.getAsLong() - entry.storedAtMs() > missingTtlMs) return false;
        long cachedDuration = entry.record() != null && entry.record().duration() > 0 ? Math.round(entry.record().duration() * 1000) : entry.durationMs();
        return durationMs <= 0 || cachedDuration <= 0 || Math.abs(cachedDuration - durationMs) <= DURATION_TOLERANCE_MS;
    }

    private void put(String key, Entry entry) {
        memory.put(key, entry);
        if (diskFailed) return;
        JsonObject json = new JsonObject();
        json.addProperty("version", FORMAT_VERSION);
        json.addProperty("key", key);
        json.addProperty("durationMs", entry.durationMs());
        json.addProperty("storedAtMs", entry.storedAtMs());
        if (entry.record() != null) json.add("record", entry.record().toJson());
        Path file = file(key);
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(directory);
            Files.writeString(temporary, json.toString(), StandardCharsets.UTF_8);
            try { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException ignored) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
            if (++writesSincePrune >= 16) { writesSincePrune = 0; prune(); }
        } catch (IOException error) {
            diskFailed = true;
            LOGGER.log(Level.WARNING, "FellesVisuals lyrics cache is memory-only; could not write " + directory, error);
        }
    }

    private Entry readDisk(String key) {
        Path file = file(key);
        if (diskFailed || !Files.isRegularFile(file)) return null;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) return null;
            JsonObject json = root.getAsJsonObject();
            if (json.get("version").getAsInt() != FORMAT_VERSION || !key.equals(json.get("key").getAsString())) return null;
            LrclibRecord record = json.has("record") && json.get("record").isJsonObject() ? LrclibRecord.fromJson(json.getAsJsonObject("record")) : null;
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
            return new Entry(record, json.get("durationMs").getAsLong(), json.get("storedAtMs").getAsLong());
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.FINE, "Ignoring unreadable lyrics cache file " + file, error);
            try { Files.deleteIfExists(file); } catch (IOException ignored) { /* best effort */ }
            return null;
        }
    }

    /** Deletes least-recently-used files beyond the disk capacity. */
    void prune() throws IOException {
        if (!Files.isDirectory(directory)) return;
        List<Path> files;
        try (Stream<Path> stream = Files.list(directory)) {
            files = stream.filter(path -> path.getFileName().toString().endsWith(".json")).toList();
        }
        if (files.size() <= diskCapacity) return;
        List<Path> oldestFirst = files.stream().sorted(Comparator.comparingLong(LyricsCache::modified)).toList();
        for (int i = 0; i < oldestFirst.size() - diskCapacity; i++) Files.deleteIfExists(oldestFirst.get(i));
    }

    private static long modified(Path path) {
        try { return Files.getLastModifiedTime(path).toMillis(); }
        catch (IOException error) { return 0; }
    }

    private Path file(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return directory.resolve(HexFormat.of().formatHex(hash, 0, 16) + ".json");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
