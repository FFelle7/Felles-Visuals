package dev.felle.visuals.cosmetics.sync;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.fabricmc.loader.api.FabricLoader;

/**
 * The Supabase REST calls behind cosmetics sync and chat-shared presets. Every request carries the project's publishable key and the
 * shared key that the database's row rules check, so only copies of this mod can read or write.
 */
public final class SyncClient {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final String FILE = "fellesvisuals-sync.properties";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    private final String url, publishableKey, sharedKey;

    private SyncClient(String url, String publishableKey, String sharedKey) {
        this.url = url; this.publishableKey = publishableKey; this.sharedKey = sharedKey;
    }

    private static SyncClient shared;
    private static boolean sharedLoaded;

    /** The configured client, read once; null when sync is switched off (no url). */
    public static synchronized SyncClient get() {
        if (!sharedLoaded) { sharedLoaded = true; shared = load(); }
        return shared;
    }

    /** Reads the configuration; use {@link #get()}. */
    private static SyncClient load() {
        Properties values = new Properties();
        try (InputStream bundled = SyncClient.class.getResourceAsStream("/" + FILE)) {
            if (bundled != null) values.load(bundled);
        } catch (IOException error) { LOGGER.log(Level.WARNING, "Could not read bundled sync settings", error); }
        Path override = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve(FILE);
        if (Files.isRegularFile(override)) {
            try (InputStream in = Files.newInputStream(override)) {
                Properties local = new Properties();
                local.load(in);
                values.putAll(local);
            } catch (IOException error) { LOGGER.log(Level.WARNING, "Could not read " + override, error); }
        }
        String url = values.getProperty("url", "").trim();
        String publishable = values.getProperty("publishableKey", "").trim();
        String shared = values.getProperty("sharedKey", "").trim();
        if (url.isEmpty() || publishable.isEmpty() || shared.isEmpty()) return null;
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return new SyncClient(url, publishable, shared);
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(url + "/rest/v1/" + path))
            .timeout(Duration.ofSeconds(20))
            .header("apikey", publishableKey)
            .header("x-felle-key", sharedKey)
            .header("Accept", "application/json");
    }

    private static CompletableFuture<String> send(HttpRequest request) {
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            if (response.statusCode() / 100 != 2)
                throw new IllegalStateException("HTTP " + response.statusCode() + ": " + shorten(response.body()));
            return response.body();
        });
    }

    private static String shorten(String body) { return body == null ? "" : body.length() > 200 ? body.substring(0, 200) : body; }

    /** Creates or replaces one player's loadout. */
    CompletableFuture<Void> putLoadout(UUID player, JsonObject data) {
        JsonObject row = new JsonObject();
        row.addProperty("uuid", player.toString());
        row.add("data", data);
        row.addProperty("updated_at", java.time.Instant.now().toString());
        return send(request("loadouts?on_conflict=uuid")
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .POST(HttpRequest.BodyPublishers.ofString(row.toString())).build()).thenApply(body -> null);
    }

    /** The loadouts of these players that exist, as rows of uuid, updated_at and data. */
    CompletableFuture<JsonArray> getLoadouts(Collection<UUID> players) {
        return send(request("loadouts?select=uuid,updated_at,data&uuid=in." + idList(players)).GET().build())
            .thenApply(body -> JsonParser.parseString(body).getAsJsonArray());
    }

    /** Only when each of these players last changed what they wear: rows of uuid and updated_at, a few bytes each. */
    CompletableFuture<JsonArray> getStamps(Collection<UUID> players) {
        return send(request("loadouts?select=uuid,updated_at&uuid=in." + idList(players)).GET().build())
            .thenApply(body -> JsonParser.parseString(body).getAsJsonArray());
    }

    private static String idList(Collection<UUID> players) {
        StringBuilder in = new StringBuilder();
        for (UUID id : players) in.append(in.isEmpty() ? "" : ",").append(id);
        return URLEncoder.encode("(" + in + ")", StandardCharsets.UTF_8);
    }

    /** Whether a file with this hash is already stored. */
    CompletableFuture<Boolean> hasFile(String hash) {
        return send(request("cosmetic_files?select=hash&hash=eq." + hash).GET().build())
            .thenApply(body -> !JsonParser.parseString(body).getAsJsonArray().isEmpty());
    }

    /** Stores a file under its hash; a file already there is left as it is. */
    CompletableFuture<Void> putFile(String hash, String kind, byte[] bytes) {
        JsonObject row = new JsonObject();
        row.addProperty("hash", hash);
        row.addProperty("kind", kind);
        row.addProperty("data", java.util.Base64.getEncoder().encodeToString(bytes));
        return send(request("cosmetic_files?on_conflict=hash")
            .header("Content-Type", "application/json")
            .header("Prefer", "resolution=ignore-duplicates,return=minimal")
            .POST(HttpRequest.BodyPublishers.ofString(row.toString())).build()).thenApply(body -> null);
    }

    /** Stores a shared preset under its code; fails (HTTP 409) when the code is taken. */
    public CompletableFuture<Void> putPreset(String code, String kind, String name, JsonObject data) {
        JsonObject row = new JsonObject();
        row.addProperty("code", code);
        row.addProperty("kind", kind);
        row.addProperty("name", name);
        row.add("data", data);
        return send(request("shared_presets")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .POST(HttpRequest.BodyPublishers.ofString(row.toString())).build()).thenApply(body -> null);
    }

    /** A shared preset (kind, name, data), or null when no preset has that code. */
    public CompletableFuture<JsonObject> getPreset(String code) {
        return send(request("shared_presets?select=kind,name,data&code=eq." + code).GET().build()).thenApply(body -> {
            JsonArray rows = JsonParser.parseString(body).getAsJsonArray();
            return rows.isEmpty() ? null : rows.get(0).getAsJsonObject();
        });
    }

    /** A stored file's bytes, or null when no file has that hash. */
    CompletableFuture<byte[]> getFile(String hash) {
        return send(request("cosmetic_files?select=data&hash=eq." + hash).GET().build()).thenApply(body -> {
            JsonArray rows = JsonParser.parseString(body).getAsJsonArray();
            if (rows.isEmpty()) return null;
            JsonElement data = rows.get(0).getAsJsonObject().get("data");
            return data == null || data.isJsonNull() ? null : java.util.Base64.getDecoder().decode(data.getAsString());
        });
    }
}
