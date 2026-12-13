package dev.felle.visuals.cosmetics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The cape library on disk: images in the capes folder, favourites, renaming, and a recoverable trash
 * ({@code .trash}, emptied automatically after 30 days). Pure file logic, testable without Minecraft.
 */
public final class CapeLibrary {
    public static final long TRASH_DAYS = 30;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path folder, trash, stateFile;
    private State state = new State();

    private static final class State {
        Set<String> favorites = new LinkedHashSet<>();
        Map<String, Long> deleted = new LinkedHashMap<>(); // file in trash -> deleted at (ms)
    }

    public CapeLibrary(Path folder) {
        this.folder = folder;
        this.trash = folder.resolve(".trash");
        this.stateFile = folder.resolve("library.json");
        load();
    }

    private void load() {
        try {
            if (Files.exists(stateFile)) {
                State loaded = GSON.fromJson(Files.readString(stateFile, StandardCharsets.UTF_8), State.class);
                if (loaded != null) state = loaded;
            }
        } catch (IOException | RuntimeException ignored) { state = new State(); }
        if (state.favorites == null) state.favorites = new LinkedHashSet<>();
        if (state.deleted == null) state.deleted = new LinkedHashMap<>();
    }

    private void save() {
        try {
            Files.createDirectories(folder);
            Files.writeString(stateFile, GSON.toJson(state), StandardCharsets.UTF_8);
        } catch (IOException ignored) {}
    }

    /** Cape images (not in the trash), sorted: favourites first, then by name. Filtered by {@code search} (case-insensitive). */
    public List<String> capes(String search, boolean favoritesOnly) {
        List<String> names = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            files.filter(Files::isRegularFile).map(p -> p.getFileName().toString()).filter(CapeImages::supported)
                    .filter(name -> !CosmeticCatalog.retiredCapeFile(name)).forEach(names::add);
        } catch (IOException ignored) {}
        String needle = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        names.removeIf(n -> (!needle.isEmpty() && !n.toLowerCase(Locale.ROOT).contains(needle)) || (favoritesOnly && !isFavorite(n)));
        names.sort((a, b) -> isFavorite(a) != isFavorite(b) ? (isFavorite(a) ? -1 : 1) : String.CASE_INSENSITIVE_ORDER.compare(a, b));
        return names;
    }

    /** Files in the trash, most recently deleted first. */
    public List<String> trashed() {
        List<String> names = new ArrayList<>(state.deleted.keySet());
        names.removeIf(n -> !Files.exists(trash.resolve(n)));
        names.sort((a, b) -> Long.compare(state.deleted.getOrDefault(b, 0L), state.deleted.getOrDefault(a, 0L)));
        return names;
    }

    public long deletedAt(String name) { return state.deleted.getOrDefault(name, 0L); }
    public boolean isFavorite(String name) { return state.favorites.contains(name); }
    public Path file(String name) { return folder.resolve(name); }
    public Path trashedFile(String name) { return trash.resolve(name); }

    public void setFavorite(String name, boolean favorite) {
        if (favorite) state.favorites.add(name); else state.favorites.remove(name);
        save();
    }

    /** Renames a cape, keeping its extension. Returns the new file name, or an error message starting with "!". */
    public String rename(String name, String newBase) {
        String base = newBase == null ? "" : newBase.trim().replaceAll("[^A-Za-z0-9._ -]", "_");
        if (base.isEmpty()) return "!Type a name";
        if (base.length() > 48) base = base.substring(0, 48);
        int dot = name.lastIndexOf('.');
        String target = base + (dot >= 0 ? name.substring(dot) : "");
        if (target.equals(name)) return name;
        if (Files.exists(folder.resolve(target))) return "!A cape with that name already exists";
        try {
            Files.move(folder.resolve(name), folder.resolve(target));
        } catch (IOException e) { return "!Could not rename the file"; }
        if (state.favorites.remove(name)) state.favorites.add(target);
        save();
        return target;
    }

    /** Moves a cape to the trash (recoverable). */
    public boolean delete(String name) {
        try {
            Files.createDirectories(trash);
            String target = name;
            for (int i = 2; Files.exists(trash.resolve(target)); i++) target = suffix(name, i);
            Files.move(folder.resolve(name), trash.resolve(target), StandardCopyOption.REPLACE_EXISTING);
            state.deleted.put(target, System.currentTimeMillis());
            state.favorites.remove(name);
            save();
            return true;
        } catch (IOException e) { return false; }
    }

    /** Restores a trashed cape (renamed if its old name is taken). Returns the restored name, or null. */
    public String restore(String name) {
        try {
            String target = name;
            for (int i = 2; Files.exists(folder.resolve(target)); i++) target = suffix(name, i);
            Files.move(trash.resolve(name), folder.resolve(target));
            state.deleted.remove(name);
            save();
            return target;
        } catch (IOException e) { return null; }
    }

    /** Permanently removes a trashed cape. */
    public void purge(String name) {
        try { Files.deleteIfExists(trash.resolve(name)); } catch (IOException ignored) {}
        state.deleted.remove(name);
        save();
    }

    public void emptyTrash() { for (String name : trashed()) purge(name); }

    /** Trash older than {@link #TRASH_DAYS} days is removed for good. */
    public void purgeExpired(long now) {
        for (String name : trashed())
            if (now - deletedAt(name) > TRASH_DAYS * 24L * 3600_000L) purge(name);
    }

    private static String suffix(String name, int i) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name + " (" + i + ")" : name.substring(0, dot) + " (" + i + ")" + name.substring(dot);
    }
}
