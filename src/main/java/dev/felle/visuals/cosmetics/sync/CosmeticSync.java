package dev.felle.visuals.cosmetics.sync;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.cosmetics.CapeManager;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import dev.felle.visuals.cosmetics.hat.HatTransform;
import dev.felle.visuals.cosmetics.hat.Hats;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/**
 * Lets players who all have this mod see each other's cosmetics. Your loadout (the cosmetic part of your settings,
 * your hat, and a custom cape image by hash) is uploaded within half a second of a change. Every second and a half
 * the players around you are asked only when they last changed (a few bytes each), and a loadout is downloaded
 * again only when that time moved. Everything runs off the client thread; results are applied on it.
 */
public final class CosmeticSync {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new Gson();
    private static final int VERSION = 1;
    /** Settings fields that describe what you wear (the rest of your settings stay yours). */
    private static final List<String> WORN_PREFIXES = List.of("cape", "wings", "bandana", "aura", "hide", "cosmetic", "cloth", "enableImperfection");
    private static final Set<String> CAPE_EXTENSIONS = Set.of(".png", ".gif", ".jpg", ".jpeg", ".bmp");
    private static final long MAX_FILE_BYTES = 8L * 1024 * 1024;
    private static final long ERROR_BACKOFF_MS = 30_000;
    private static final int UPLOAD_CHECK_TICKS = 10, POLL_TICKS = 30, BATCH = 50;
    /** Remote players' custom capes, by hash, inside the capes folder so the cape loader finds them by name. */
    private static final String REMOTE_FOLDER = ".remote";

    /** One remote player's loadout, ready for the renderers. */
    public record Remote(SkySettings settings, HatSettings hat) {
        /** Whether the hat shows on this state: synced hats are the built-in ones. */
        public boolean hatVisible(AvatarRenderState state) {
            return hat.enabled && !settings.hideHats && !state.isInvisible && HatSettings.builtIn(hat.selected)
                && !dev.felle.visuals.cosmetics.CosmeticCatalog.concealedHat(settings, hat.selected)
                && !(hat.hideUnderHelmet && !state.headEquipment.isEmpty());
        }
    }

    private static final class Entry {
        /** The row's updated_at when it was last downloaded; null forces a download on the next poll. */
        String stamp;
        JsonObject data;
        Remote remote;
    }

    private static SyncClient client;
    private static boolean loaded;
    private static final Map<UUID, Entry> BY_PLAYER = new ConcurrentHashMap<>();
    private static volatile Map<Integer, Remote> byEntity = Map.of();
    private static final Set<String> DOWNLOADING = ConcurrentHashMap.newKeySet();
    /** Downloaded capes nobody has worn near you for this long are deleted at startup. */
    private static final long REMOTE_KEEP_MS = 30L * 24 * 60 * 60 * 1000;
    private static final Set<Path> MARKED = ConcurrentHashMap.newKeySet();
    private static String lastSent, sending;
    private static boolean polling;
    private static long backoffUntil;
    private static int ticks;
    private static Path hashedFile;
    private static long hashedSize, hashedModified;
    private static String hashedValue;

    private CosmeticSync() {}

    /** The synced loadout drawn on this state, or null (you, previews, players without the mod). */
    public static Remote forState(AvatarRenderState state) {
        return state == null ? null : byEntity.get(state.id);
    }

    /** The synced loadout of this player, or null. */
    public static Remote forPlayer(AbstractClientPlayer player) {
        var self = Minecraft.getInstance().player;
        if (player == null || player == self || self != null && player.getUUID().equals(self.getUUID())) return null;
        Entry entry = BY_PLAYER.get(player.getUUID());
        return entry == null ? null : entry.remote;
    }

    /** The cosmetic settings this state wears when it is a synced player, or null. */
    public static SkySettings settings(AvatarRenderState state) {
        Remote remote = forState(state);
        return remote == null ? null : remote.settings;
    }

    public static void tick(Minecraft mc) {
        if (!loaded) {
            loaded = true;
            client = SyncClient.get();
            pruneDownloads();
        }
        if (client == null) return;
        if (mc.level == null || mc.player == null) {
            if (!BY_PLAYER.isEmpty()) BY_PLAYER.clear();
            byEntity = Map.of();
            lastSent = null;
            return;
        }
        ticks++;
        UUID self = mc.player.getUUID();
        Map<Integer, Remote> visible = new java.util.HashMap<>();
        List<UUID> around = new ArrayList<>();
        boolean newcomer = false;
        for (AbstractClientPlayer player : mc.level.players()) {
            UUID id = player.getUUID();
            if (id.equals(self)) continue;
            Entry entry = BY_PLAYER.get(id);
            if (entry != null && entry.remote != null) visible.put(player.getId(), entry.remote);
            if (entry == null) newcomer = true;
            if (around.size() < BATCH) around.add(id);
        }
        byEntity = visible;
        if (System.currentTimeMillis() < backoffUntil) return;
        if (ticks % UPLOAD_CHECK_TICKS == 0 && sending == null) upload(self);
        // Someone who just came into view is asked about at once; everyone else on the regular beat.
        if (!polling && !around.isEmpty() && (newcomer || ticks % POLL_TICKS == 0)) poll(around);
    }

    // ---- your loadout ----

    private static void upload(UUID self) {
        JsonObject data;
        Path capeFile;
        try {
            capeFile = customCape();
            data = ownLoadout(capeFile);
        } catch (RuntimeException | IOException error) {
            LOGGER.log(Level.WARNING, "Cosmetics sync: could not build your loadout", error);
            backoffUntil = System.currentTimeMillis() + ERROR_BACKOFF_MS;
            return;
        }
        String text = data.toString();
        if (text.equals(lastSent)) return;
        sending = text;
        JsonObject cape = data.has("cape") ? data.getAsJsonObject("cape") : null;
        var step = cape == null ? java.util.concurrent.CompletableFuture.<Void>completedFuture(null)
            : storeFile(cape.get("hash").getAsString(), capeFile);
        step.thenCompose(done -> client.putLoadout(self, data)).whenComplete((ok, error) -> Minecraft.getInstance().execute(() -> {
            if (error == null) lastSent = text;
            else failed("upload your loadout", error);
            sending = null;
        }));
    }

    /** The cosmetic part of your settings, your hat, and your custom cape by hash. */
    private static JsonObject ownLoadout(Path capeFile) throws IOException {
        SkySettings own = FellesVisualsClient.settings();
        JsonObject all = GSON.toJsonTree(own).getAsJsonObject(), worn = new JsonObject();
        for (var field : all.entrySet())
            if (WORN_PREFIXES.stream().anyMatch(field.getKey()::startsWith)) worn.add(field.getKey(), field.getValue());
        JsonObject data = new JsonObject();
        data.addProperty("v", VERSION);
        if (capeFile != null) {
            String name = capeFile.getFileName().toString();
            JsonObject cape = new JsonObject();
            cape.addProperty("hash", hash(capeFile));
            cape.addProperty("ext", name.substring(name.lastIndexOf('.')).toLowerCase(Locale.ROOT));
            cape.addProperty("pixelation", CapeManager.pixelation(FellesVisualsClient.settings().capeName));
            data.add("cape", cape);
            worn.addProperty("capeName", "");
        }
        data.add("settings", worn);
        HatSettings hats = Hats.settings();
        JsonObject hat = new JsonObject();
        // Imported hat models stay on your own screen: only the built-in hats are synced.
        hat.addProperty("enabled", hats.enabled && HatSettings.builtIn(hats.selected));
        hat.addProperty("selected", hats.selected);
        hat.addProperty("hideUnderHelmet", hats.hideUnderHelmet);
        hat.addProperty("color", hats.color(hats.selected));
        hat.add("transform", GSON.toJsonTree(hats.transform(hats.selected)));
        data.add("hat", hat);
        return data;
    }

    /** Your selected cape image when it is one of your own files (bundled capes every copy already has). */
    private static Path customCape() throws IOException {
        SkySettings own = FellesVisualsClient.settings();
        if (!own.capeEnabled || !own.capeTheme.isEmpty() || own.capeName.isEmpty() || CapeManager.isIncluded(own.capeName)) return null;
        Path file = CapeManager.file(own.capeName);
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot < 0 || !CAPE_EXTENSIONS.contains(name.substring(dot)) || !Files.isRegularFile(file) || Files.size(file) > MAX_FILE_BYTES) return null;
        return file;
    }

    /** Uploads the file unless the server has it; asked on every change, since the server drops unused files. */
    private static java.util.concurrent.CompletableFuture<Void> storeFile(String hash, Path file) {
        return client.hasFile(hash).thenCompose(present -> {
            if (present) return java.util.concurrent.CompletableFuture.<Void>completedFuture(null);
            try {
                return client.putFile(hash, "cape", Files.readAllBytes(file));
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
    }

    /** SHA-256 of a file, remembered while the file is unchanged. */
    private static String hash(Path file) throws IOException {
        long size = Files.size(file), modified = Files.getLastModifiedTime(file).toMillis();
        if (file.equals(hashedFile) && size == hashedSize && modified == hashedModified) return hashedValue;
        String value = sha256(Files.readAllBytes(file));
        hashedFile = file; hashedSize = size; hashedModified = modified; hashedValue = value;
        return value;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    // ---- other players ----

    /** Asks when each player last changed, then downloads only the loadouts that changed. */
    private static void poll(List<UUID> players) {
        polling = true;
        List<UUID> asked = List.copyOf(players);
        // Marked as seen now, so a newcomer is not asked about again while this poll is out.
        for (UUID id : asked) BY_PLAYER.computeIfAbsent(id, key -> new Entry());
        client.getStamps(asked).thenCompose(stamps -> {
            List<UUID> changed = new ArrayList<>();
            Set<UUID> present = new HashSet<>();
            for (JsonElement row : stamps) {
                JsonObject object = row.getAsJsonObject();
                UUID id = UUID.fromString(object.get("uuid").getAsString());
                present.add(id);
                Entry entry = BY_PLAYER.get(id);
                String stamp = object.get("updated_at").getAsString();
                if (entry == null || !stamp.equals(entry.stamp)) changed.add(id);
            }
            var rows = changed.isEmpty() ? java.util.concurrent.CompletableFuture.completedFuture(new JsonArray()) : client.getLoadouts(changed);
            return rows.thenApply(loaded -> new Object[] {present, loaded});
        }).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            polling = false;
            if (error != null) {
                failed("fetch loadouts", error);
                return;
            }
            @SuppressWarnings("unchecked") Set<UUID> present = (Set<UUID>) result[0];
            for (JsonElement row : (JsonArray) result[1]) {
                try {
                    JsonObject object = row.getAsJsonObject();
                    UUID id = UUID.fromString(object.get("uuid").getAsString());
                    JsonObject data = object.getAsJsonObject("data");
                    Entry entry = BY_PLAYER.computeIfAbsent(id, key -> new Entry());
                    entry.stamp = object.get("updated_at").getAsString();
                    entry.data = data;
                    entry.remote = remote(data);
                } catch (RuntimeException bad) {
                    LOGGER.log(Level.FINE, "Cosmetics sync: skipped an unreadable loadout", bad);
                }
            }
            // Players without the mod (or who took their loadout away) wear nothing synced.
            for (UUID id : asked) {
                if (present.contains(id)) continue;
                Entry entry = BY_PLAYER.get(id);
                if (entry != null) { entry.stamp = null; entry.data = null; entry.remote = null; }
            }
        }));
    }

    /** A remote loadout as settings the renderers can read; a custom cape shows once its image is downloaded. */
    private static Remote remote(JsonObject data) {
        SkySettings settings = data.has("settings") ? GSON.fromJson(data.get("settings"), SkySettings.class) : null;
        if (settings == null) settings = new SkySettings();
        settings.normalize();
        settings.hatPreview = "";
        JsonObject cape = data.has("cape") && data.get("cape").isJsonObject() ? data.getAsJsonObject("cape") : null;
        String capeName = "";
        if (cape != null) {
            String hash = cape.has("hash") ? cape.get("hash").getAsString() : "";
            String ext = cape.has("ext") ? cape.get("ext").getAsString().toLowerCase(Locale.ROOT) : "";
            if (hash.matches("[0-9a-f]{64}") && CAPE_EXTENSIONS.contains(ext)) {
                String name = REMOTE_FOLDER + "/" + hash + ext;
                Path file = CapeManager.folder().resolve(name);
                if (Files.isRegularFile(file)) {
                    capeName = name;
                    markUsed(file);
                    if (cape.has("pixelation")) CapeManager.setSyncedPixelation(name, cape.get("pixelation").getAsFloat());
                } else download(hash, ext);
            }
        } else if (CapeManager.isIncluded(settings.capeName)) {
            capeName = settings.capeName;
        }
        // Set after normalize(), which refuses names with a folder in them.
        settings.capeName = capeName;
        HatSettings hat = new HatSettings();
        JsonObject h = data.has("hat") && data.get("hat").isJsonObject() ? data.getAsJsonObject("hat") : new JsonObject();
        hat.enabled = h.has("enabled") && h.get("enabled").getAsBoolean();
        hat.selected = h.has("selected") ? h.get("selected").getAsString() : HatSettings.STRAW;
        if (!HatSettings.builtIn(hat.selected)) { hat.enabled = false; hat.selected = HatSettings.STRAW; }
        hat.hideUnderHelmet = !h.has("hideUnderHelmet") || h.get("hideUnderHelmet").getAsBoolean();
        if (h.has("color")) hat.setColor(hat.selected, h.get("color").getAsInt());
        if (h.has("transform")) {
            HatTransform transform = GSON.fromJson(h.get("transform"), HatTransform.class);
            if (transform != null) hat.setTransform(hat.selected, transform);
        }
        return new Remote(settings, hat);
    }

    /** Records that a downloaded cape is still worn (its modified time, once a session), for {@link #pruneDownloads}. */
    private static void markUsed(Path file) {
        if (!MARKED.add(file)) return;
        try { Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis())); }
        catch (IOException ignored) { }
    }

    /** Deletes downloaded capes that no one near you has worn for a month, and leftovers of broken downloads. */
    private static void pruneDownloads() {
        Path folder = CapeManager.folder().resolve(REMOTE_FOLDER);
        if (!Files.isDirectory(folder)) return;
        long cutoff = System.currentTimeMillis() - REMOTE_KEEP_MS;
        int removed = 0;
        try (var files = Files.list(folder)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                try {
                    if (!Files.isRegularFile(file)) continue;
                    if (file.getFileName().toString().endsWith(".part") || Files.getLastModifiedTime(file).toMillis() < cutoff) {
                        Files.delete(file);
                        removed++;
                    }
                } catch (IOException error) { LOGGER.log(Level.FINE, "Cosmetics sync: could not remove " + file, error); }
            }
        } catch (IOException error) { LOGGER.log(Level.WARNING, "Cosmetics sync: could not tidy downloaded capes", error); }
        if (removed > 0) LOGGER.info("Cosmetics sync: removed " + removed + " downloaded capes unused for 30 days");
    }

    private static void download(String hash, String ext) {
        if (!DOWNLOADING.add(hash)) return;
        client.getFile(hash).thenAccept(bytes -> {
            if (bytes == null || bytes.length > MAX_FILE_BYTES || !sha256(bytes).equals(hash)) throw new IllegalStateException("cape " + hash + " missing or damaged");
            try {
                Path target = CapeManager.folder().resolve(REMOTE_FOLDER).resolve(hash + ext);
                Files.createDirectories(target.getParent());
                Path partial = target.resolveSibling(hash + ext + ".part");
                Files.write(partial, bytes);
                Files.move(partial, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        }).whenComplete((ok, error) -> Minecraft.getInstance().execute(() -> {
            DOWNLOADING.remove(hash);
            if (error != null) {
                failed("download a cape", error);
                // Download the loadout again on the next poll, which tries the cape again.
                for (Entry entry : BY_PLAYER.values()) if (entry.data != null && entry.data.toString().contains(hash)) entry.stamp = null;
                return;
            }
            // Rebuild the loadouts that wear this cape so they pick up the file.
            for (Entry entry : BY_PLAYER.values()) {
                if (entry.data != null && entry.data.toString().contains(hash)) entry.remote = remote(entry.data);
            }
        }));
    }

    private static void failed(String what, Throwable error) {
        Throwable cause = error instanceof java.util.concurrent.CompletionException && error.getCause() != null ? error.getCause() : error;
        LOGGER.log(Level.WARNING, "Cosmetics sync: could not " + what + ": " + cause);
        backoffUntil = System.currentTimeMillis() + ERROR_BACKOFF_MS;
    }
}
