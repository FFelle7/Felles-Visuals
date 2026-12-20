package dev.felle.visuals.cosmetics.sync;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.cosmetics.BackGear;
import dev.felle.visuals.cosmetics.CapeManager;
import dev.felle.visuals.cosmetics.CosmeticCategory;
import dev.felle.visuals.cosmetics.CosmeticCatalog;
import dev.felle.visuals.cosmetics.CosmeticStyle;
import dev.felle.visuals.cosmetics.SkyCollection;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import dev.felle.visuals.cosmetics.hat.HatTransform;
import dev.felle.visuals.cosmetics.hat.Hats;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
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
 * Lets players with the same authenticated sync provider see each other's cosmetics. Your loadout (the cosmetic part of your settings,
 * your hat, and a custom cape image by hash) is uploaded within half a second of a change. Every second and a half
 * the players around you are asked only when they last changed (a few bytes each), and a loadout is downloaded
 * again only when that time moved. Everything runs off the client thread; results are applied on it.
 */
public final class CosmeticSync {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new Gson();
    private static final int VERSION = 1;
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
    private static int refreshCursor;
    private static long backoffUntil;
    private static int ticks;
    private static Path hashedFile;
    private static long hashedSize, hashedModified;
    private static String hashedValue;

    private CosmeticSync() {}

    public static void onDisconnect() {
        byEntity = Map.of();
        if (BY_PLAYER.size() > 128) BY_PLAYER.clear();
    }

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
            pruneDownloads();
        }
        SyncClient current = SyncClient.get();
        if (client != current) {
            client = current;
            BY_PLAYER.clear();
            DOWNLOADING.clear();
            byEntity = Map.of();
            lastSent = sending = null;
            polling = false;
            backoffUntil = 0;
            refreshCursor = 0;
        }
        if (client == null) return;
        ticks++;
        if (mc.level.players().size() == 1 && mc.level.players().getFirst() == mc.player) {
            byEntity = Map.of();
            if (ticks % UPLOAD_CHECK_TICKS == 0 && sending == null && System.currentTimeMillis() >= backoffUntil) upload(client);
            return;
        }
        UUID self = mc.player.getUUID();
        Map<Integer, Remote> visible = new java.util.HashMap<>();
        boolean canPoll = !polling && System.currentTimeMillis() >= backoffUntil;
        List<UUID> unseen = canPoll ? new ArrayList<>() : null;
        for (AbstractClientPlayer player : mc.level.players()) {
            UUID id = player.getUUID();
            if (id.equals(self)) continue;
            Entry entry = BY_PLAYER.get(id);
            if (entry != null && entry.remote != null) visible.put(player.getId(), entry.remote);
            if (canPoll && entry == null && unseen.size() < BATCH) unseen.add(id);
        }
        byEntity = visible;
        if (System.currentTimeMillis() < backoffUntil) return;
        if (ticks % UPLOAD_CHECK_TICKS == 0 && sending == null) upload(client);
        if (!canPoll) return;
        if (!unseen.isEmpty()) {
            poll(unseen);
        } else if (ticks % POLL_TICKS == 0) {
            // Rotate the starting index so the first fifty cannot starve the rest of a crowd.
            var players = mc.level.players();
            List<UUID> refresh = new ArrayList<>();
            for (int i = 0; i < players.size() && refresh.size() < BATCH; i++) {
                refreshCursor %= players.size();
                UUID id = players.get(refreshCursor++).getUUID();
                if (!id.equals(self)) refresh.add(id);
            }
            if (!refresh.isEmpty()) poll(refresh);
        }
    }

    // ---- your loadout ----

    private static void upload(SyncClient session) {
        JsonObject data;
        Path capeFile;
        try {
            capeFile = customCape();
            data = ownLoadout(capeFile);
        } catch (RuntimeException | IOException error) {
            LOGGER.warning("Cosmetics sync: could not build your loadout");
            backoffUntil = System.currentTimeMillis() + ERROR_BACKOFF_MS;
            return;
        }
        String text = data.toString();
        if (text.equals(lastSent)) return;
        sending = text;
        JsonObject cape = data.has("cape") ? data.getAsJsonObject("cape") : null;
        var step = cape == null ? java.util.concurrent.CompletableFuture.<Void>completedFuture(null)
            : storeFile(session, cape.get("hash").getAsString(), capeFile);
        step.thenCompose(done -> session.putLoadout(data)).whenComplete((ok, error) -> Minecraft.getInstance().execute(() -> {
            if (session != client || !session.isActive()) return;
            if (error == null) lastSent = text;
            else failed("upload your loadout");
            sending = null;
        }));
    }

    /** The cosmetic part of your settings, your hat, and your custom cape by hash. */
    private static JsonObject ownLoadout(Path capeFile) throws IOException {
        SkySettings own = FellesVisualsClient.settings();
        JsonObject data = wornLoadout(own, Hats.settings(), capeFile != null);
        if (capeFile != null) {
            String name = capeFile.getFileName().toString();
            JsonObject cape = new JsonObject();
            cape.addProperty("hash", hash(capeFile));
            cape.addProperty("ext", name.substring(name.lastIndexOf('.')).toLowerCase(Locale.ROOT));
            cape.addProperty("pixelation", CapeManager.pixelation(FellesVisualsClient.settings().capeName));
            data.add("cape", cape);
        }
        return data;
    }

    /** Only selected visible cosmetics, never paths, imported identifiers or saved color/transform maps. */
    static JsonObject wornLoadout(SkySettings own, HatSettings hats, boolean customCape) {
        JsonObject data = new JsonObject(), worn = new JsonObject();
        data.addProperty("v", VERSION);
        data.add("settings", worn);
        worn.addProperty("enableImperfection", own.enableImperfection);
        if (own.wingsEnabled && !SkyCollection.piece(own.wingsPattern) && !own.hideWings && CosmeticCatalog.selectableWing(own.wingsPattern)
                && !CosmeticCatalog.concealedWing(own, own.wingsPattern)) {
            worn.addProperty("wingsEnabled", true);
            worn.addProperty("wingsPattern", own.wingsPattern);
            worn.addProperty("wingsColor", own.wingsColor);
            worn.addProperty("wingsAura", own.wingsAura);
        }
        if (own.bandanaEnabled && !SkyCollection.piece(own.bandanaPattern) && !own.hideHeadbands && CosmeticCatalog.selectableHeadband(own.bandanaPattern)
                && !CosmeticCatalog.concealedSet(own, own.bandanaPattern)) {
            worn.addProperty("bandanaEnabled", true);
            worn.addProperty("bandanaPattern", own.bandanaPattern);
            worn.addProperty("bandanaColor", own.bandanaColor);
            worn.addProperty("bandanaAura", own.bandanaAura);
        }
        if (own.auraEnabled && !SkyCollection.piece(own.collectionAura) && !own.hideAuras && !dev.felle.visuals.cosmetics.FounderEffects.special(own.collectionAura)) {
            worn.addProperty("auraEnabled", true);
            worn.addProperty("auraColor", own.auraColor);
            worn.addProperty("auraColor2", own.auraColor2);
            worn.addProperty("auraSize", own.auraSize);
            worn.addProperty("auraIntensity", own.auraIntensity);
            worn.addProperty("auraFlames", own.auraFlames);
            worn.addProperty("auraLightning", own.auraLightning);
            worn.addProperty("auraPulse", own.auraPulse);
            worn.addProperty("auraEmbers", own.auraEmbers);
            worn.addProperty("auraOrbit", own.auraOrbit);
            worn.addProperty("auraGround", own.auraGround);
        }
        if (own.capeEnabled && !own.hideCapes && !CosmeticCatalog.concealedCape(own)) {
            if (!SkyCollection.piece(own.capeTheme) && CosmeticStyle.exists(own.capeTheme) && CosmeticStyle.of(own.capeTheme).hasThemedCape()) {
                worn.addProperty("capeTheme", own.capeTheme);
                worn.addProperty("capeColor", own.capeColor);
            } else if (own.capeTheme.isEmpty() && (CosmeticCatalog.bundledCapes().contains(own.capeName)
                    || CosmeticCatalog.mojangCapes().contains(own.capeName))) {
                worn.addProperty("capeName", own.capeName);
            }
            if (customCape || worn.has("capeTheme") || worn.has("capeName")) {
                worn.addProperty("capeEnabled", true);
                worn.addProperty("capeElytra", own.capeElytra);
                worn.addProperty("capeAnimate", own.capeAnimate);
                worn.addProperty("clothCape", own.clothCape);
                worn.addProperty("clothSway", own.clothSway);
                worn.addProperty("clothWeight", own.clothWeight);
                worn.addProperty("clothStiffness", own.clothStiffness);
                worn.addProperty("clothDamping", own.clothDamping);
                worn.addProperty("clothTurnResponse", own.clothTurnResponse);
                worn.addProperty("clothMovementResponse", own.clothMovementResponse);
                worn.addProperty("clothWindResponse", own.clothWindResponse);
            }
        }
        // Back gear travels in the colours you see it in: "Match sky" is resolved here, since others see another sky.
        JsonObject gearColors = new JsonObject();
        boolean founder = dev.felle.visuals.cosmetics.FounderEffects.allowed();
        if (founder && own.shieldEnabled && !own.hideShields) {
            worn.addProperty("shieldEnabled", true);
            worn.addProperty("shieldStyle", own.shieldStyle);
            worn.addProperty("shieldHideWhenHeld", own.shieldHideWhenHeld);
        }
        if (founder && own.weaponEnabled && !own.hideBackWeapons) {
            worn.addProperty("weaponEnabled", true);
            worn.addProperty("weaponStyle", own.weaponStyle);
            addColors(gearColors, BackGear.of(own.weaponStyle, CosmeticCategory.BACK_WEAPON), own);
        }
        if (gearColors.size() > 0) worn.add("gearColors", gearColors);
        if (hats.enabled && !own.hideHats && HatSettings.builtIn(hats.selected) && !CosmeticCatalog.concealedHat(own, hats.selected)) {
            JsonObject hat = new JsonObject();
            hat.addProperty("enabled", true);
            hat.addProperty("selected", hats.selected);
            hat.addProperty("hideUnderHelmet", hats.hideUnderHelmet);
            hat.addProperty("color", hats.color(hats.selected));
            hat.add("transform", GSON.toJsonTree(hats.transform(hats.selected)));
            data.add("hat", hat);
        }
        return data;
    }

    private static void addColors(JsonObject out, BackGear gear, SkySettings own) {
        out.addProperty(gear.name() + ":P", gear.color(own, false));
        out.addProperty(gear.name() + ":A", gear.color(own, true));
    }

    /** Your selected cape image when it is one of your own files (bundled capes every copy already has). */
    private static Path customCape() throws IOException {
        SkySettings own = FellesVisualsClient.settings();
        if (!own.capeEnabled || own.hideCapes || !own.capeTheme.isEmpty() || own.capeName.isEmpty()
                || CosmeticCatalog.concealedCape(own) || CosmeticCatalog.retiredCapeFile(own.capeName)
                || CapeManager.isIncluded(own.capeName) || own.capeName.matches(".*[/:\\\\].*")) return null;
        Path file = CapeManager.file(own.capeName);
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot < 0 || !CAPE_EXTENSIONS.contains(name.substring(dot)) || !Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || Files.size(file) > MAX_FILE_BYTES) return null;
        return file;
    }

    /** Uploads the file unless the server has it; asked on every change, since the server drops unused files. */
    private static java.util.concurrent.CompletableFuture<Void> storeFile(SyncClient session, String hash, Path file) {
        return session.hasFile(hash).thenCompose(present -> {
            if (present) return java.util.concurrent.CompletableFuture.<Void>completedFuture(null);
            try {
                byte[] bytes = readCape(file);
                if (!sha256(bytes).equals(hash)) throw new IOException("Selected cape changed");
                return session.putFile(hash, "cape", bytes);
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
    }

    private static byte[] readCape(Path file) throws IOException {
        try (var stream = Files.newInputStream(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = stream.readNBytes((int) MAX_FILE_BYTES + 1);
            if (bytes.length > MAX_FILE_BYTES) throw new IOException("Selected cape too large");
            return bytes;
        }
    }

    /** SHA-256 of a file, remembered while the file is unchanged. */
    private static String hash(Path file) throws IOException {
        long size = Files.size(file), modified = Files.getLastModifiedTime(file).toMillis();
        if (file.equals(hashedFile) && size == hashedSize && modified == hashedModified) return hashedValue;
        String value = sha256(readCape(file));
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

    record SyncRow(UUID id, String stamp, JsonObject data) {}
    private record PollResult(Set<UUID> present, Set<UUID> changed, JsonArray rows, boolean complete) {}

    static SyncRow readRow(JsonElement row, Collection<UUID> allowed, boolean withData) {
        if (row == null || !row.isJsonObject()) return null;
        JsonObject object = row.getAsJsonObject();
        JsonElement id = object.get("uuid"), stamp = object.get("updated_at");
        if (id == null || !id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()
            || stamp == null || !stamp.isJsonPrimitive() || !stamp.getAsJsonPrimitive().isString()
            || stamp.getAsString().isBlank()) return null;
        UUID player;
        try { player = UUID.fromString(id.getAsString()); }
        catch (IllegalArgumentException invalid) { return null; }
        if (!player.toString().equalsIgnoreCase(id.getAsString()) || !allowed.contains(player)) return null;
        if (!withData) return new SyncRow(player, stamp.getAsString(), null);
        JsonElement payload = object.get("data");
        if (payload == null || !payload.isJsonObject()) return null;
        JsonObject data = payload.getAsJsonObject();
        if (!data.has("settings") || !data.get("settings").isJsonObject()
            || data.has("hat") && !data.get("hat").isJsonObject()
            || data.has("cape") && !data.get("cape").isJsonObject()) return null;
        return new SyncRow(player, stamp.getAsString(), data);
    }

    /** Asks when each player last changed, then downloads only the loadouts that changed. */
    private static void poll(List<UUID> players) {
        SyncClient session = client;
        polling = true;
        List<UUID> asked = List.copyOf(players);
        // Marked as seen now, so a newcomer is not asked about again while this poll is out.
        for (UUID id : asked) BY_PLAYER.computeIfAbsent(id, key -> new Entry());
        session.getStamps(asked).thenCompose(stamps -> {
            Set<UUID> changed = new HashSet<>();
            Set<UUID> present = new HashSet<>();
            boolean complete = true;
            for (JsonElement row : stamps) {
                SyncRow stamp = readRow(row, asked, false);
                if (stamp == null) { complete = false; continue; }
                if (!present.add(stamp.id)) continue;
                Entry entry = BY_PLAYER.get(stamp.id);
                if (entry == null || !stamp.stamp.equals(entry.stamp)) changed.add(stamp.id);
            }
            boolean canRemoveMissing = complete;
            var rows = changed.isEmpty() ? java.util.concurrent.CompletableFuture.completedFuture(new JsonArray()) : session.getLoadouts(Set.copyOf(changed));
            return rows.thenApply(loaded -> new PollResult(present, changed, loaded, canRemoveMissing));
        }).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (session != client || !session.isActive()) return;
            polling = false;
            if (error != null || result.rows == null) {
                failed("fetch loadouts");
                return;
            }
            for (JsonElement row : result.rows) {
                try {
                    SyncRow loaded = readRow(row, result.changed, true);
                    if (loaded == null) continue;
                    Remote parsed = remote(loaded.data);
                    Entry entry = BY_PLAYER.get(loaded.id);
                    if (entry == null) continue;
                    entry.remote = parsed;
                    entry.data = loaded.data;
                    entry.stamp = loaded.stamp;
                    result.changed.remove(loaded.id);
                } catch (RuntimeException bad) {
                    LOGGER.fine("Cosmetics sync: skipped an unreadable loadout");
                }
            }
            // Players without the mod (or who took their loadout away) wear nothing synced.
            if (!result.complete) return;
            for (UUID id : asked) {
                if (result.present.contains(id)) continue;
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
        // Never accept a private collection piece from a peer, including a hand-written loadout.
        if (SkyCollection.piece(settings.wingsPattern)) settings.wingsEnabled = false;
        if (SkyCollection.piece(settings.bandanaPattern)) settings.bandanaEnabled = false;
        if (SkyCollection.piece(settings.capeTheme)) settings.capeEnabled = false;
        if (SkyCollection.piece(settings.collectionAura)) settings.auraEnabled = false;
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
        SyncClient session = client;
        session.getFile(hash).thenAccept(bytes -> {
            if (bytes == null || bytes.length > MAX_FILE_BYTES || !sha256(bytes).equals(hash)) throw new IllegalStateException("cape " + hash + " missing or damaged");
            try {
                Path target = CapeManager.folder().resolve(REMOTE_FOLDER).resolve(hash + ext);
                Files.createDirectories(target.getParent());
                Path partial = Files.createTempFile(target.getParent(), hash, ".part");
                try {
                    Files.write(partial, bytes);
                    // Serialize only publication with session rotation, never the download or file write.
                    synchronized (SyncClient.class) {
                        if (session.isActive()) Files.move(partial, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                } finally {
                    Files.deleteIfExists(partial);
                }
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        }).whenComplete((ok, error) -> Minecraft.getInstance().execute(() -> {
            if (session != client || !session.isActive()) return;
            DOWNLOADING.remove(hash);
            if (error != null) {
                failed("download a cape");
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

    private static void failed(String what) {
        LOGGER.warning("Cosmetics sync: could not " + what);
        backoffUntil = System.currentTimeMillis() + ERROR_BACKOFF_MS;
    }
}
