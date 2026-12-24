package dev.felle.visuals.ui;

import dev.felle.visuals.SettingsFiles;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/** Which settings groups the hub keeps folded away. Remembered between sessions, so a quiet menu stays quiet. */
final class HubUiState {
    private static final Gson GSON = new Gson();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("hub-folded.json");
    private static final Set<String> FOLDED = load();

    private HubUiState() {}

    static boolean folded(String page, String section) { return FOLDED.contains(page + "/" + section); }

    static void toggle(String page, String section) {
        String key = page + "/" + section;
        if (!FOLDED.remove(key)) FOLDED.add(key);
        save();
    }

    /** Pages whose settings the player changed; the grid marks them without preparing any settings itself. */
    static boolean configured(String page) { return FOLDED.contains("changed:" + page); }

    static void configured(String page, boolean changed) {
        if (changed ? FOLDED.add("changed:" + page) : FOLDED.remove("changed:" + page)) save();
    }

    private static Set<String> load() {
        try {
            if (Files.isRegularFile(FILE)) {
                Set<String> read = SettingsFiles.read(FILE, text -> GSON.<Set<String>>fromJson(text, new TypeToken<HashSet<String>>() {}.getType()));
                if (read != null) return read;
            }
        } catch (Exception ignored) { /* a bad file just means nothing is folded */ }
        return new HashSet<>();
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            SettingsFiles.write(FILE, GSON.toJson(FOLDED));
        } catch (Exception ignored) { /* the menu still works without remembering */ }
    }
}
