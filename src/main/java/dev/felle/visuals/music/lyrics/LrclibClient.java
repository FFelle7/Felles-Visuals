package dev.felle.visuals.music.lyrics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Synchronous LRCLIB API calls (https://lrclib.net); always invoked from the lyrics worker thread. */
public final class LrclibClient {
    static final String BASE = "https://lrclib.net/api/";
    private static final int MAX_BODY_CHARS = 2_000_000;
    private static final int MAX_BODY_BYTES = 2_000_000;
    private static final int MAX_SEARCH_RESULTS = 20;
    private static final ScheduledExecutorService BODY_TIMEOUTS = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "FellesVisuals-Lyrics-Timeout");
        thread.setDaemon(true);
        return thread;
    });

    /** Minimal HTTP abstraction so lookups can be tested offline. */
    public interface Transport {
        Response get(URI uri) throws IOException, InterruptedException;
    }

    public record Response(int status, String body, long retryAfterSeconds) {}

    public static final class RateLimitedException extends IOException {
        public final long retryAfterMs;
        RateLimitedException(long retryAfterMs) {
            super("LRCLIB rate limit reached");
            this.retryAfterMs = retryAfterMs;
        }
    }

    private final Transport transport;

    public LrclibClient(Transport transport) { this.transport = transport; }

    /** Exact lookup; LRCLIB matches names case-insensitively and duration within ±2 s. Empty on 404. */
    public Optional<LrclibRecord> get(TrackQuery query) throws IOException, InterruptedException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("track_name", query.title());
        params.put("artist_name", query.artist());
        if (!query.album().isEmpty()) params.put("album_name", query.album());
        if (query.durationMs() > 0) params.put("duration", Long.toString(Math.round(query.durationMs() / 1000.0)));
        Response response = request("get", params);
        if (response.status() == 404) return Optional.empty();
        JsonElement json = JsonParser.parseString(response.body());
        if (!json.isJsonObject()) throw new IOException("Unexpected LRCLIB response");
        return Optional.of(LrclibRecord.fromJson(json.getAsJsonObject()));
    }

    public List<LrclibRecord> search(String trackName, String artistName) throws IOException, InterruptedException {
        Map<String, String> params = new LinkedHashMap<>();
        if (artistName.isEmpty()) params.put("q", trackName);
        else { params.put("track_name", trackName); params.put("artist_name", artistName); }
        Response response = request("search", params);
        if (response.status() == 404) return List.of();
        JsonElement json = JsonParser.parseString(response.body());
        if (!json.isJsonArray()) throw new IOException("Unexpected LRCLIB search response");
        JsonArray array = json.getAsJsonArray();
        List<LrclibRecord> records = new ArrayList<>(Math.min(array.size(), MAX_SEARCH_RESULTS));
        for (int i = 0; i < array.size() && i < MAX_SEARCH_RESULTS; i++)
            if (array.get(i).isJsonObject()) records.add(LrclibRecord.fromJson(array.get(i).getAsJsonObject()));
        return records;
    }

    private Response request(String endpoint, Map<String, String> params) throws IOException, InterruptedException {
        StringJoiner query = new StringJoiner("&");
        params.forEach((key, value) -> query.add(key + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8)));
        Response response = transport.get(URI.create(BASE + endpoint + "?" + query));
        if (response.status() == 429) throw new RateLimitedException(Math.max(30, response.retryAfterSeconds()) * 1000L);
        if (response.status() == 404) return response;
        if (response.status() < 200 || response.status() >= 300) throw new IOException("LRCLIB HTTP " + response.status());
        if (response.body() == null || response.body().length() > MAX_BODY_CHARS) throw new IOException("LRCLIB response too large");
        return response;
    }

    /** Production transport on the JDK HTTP client, identifying the mod as LRCLIB asks clients to. */
    public static Transport jdkTransport(String userAgent) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        return uri -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            String body = readBoundedBody(response.body());
            long retryAfter = response.headers().firstValue("retry-after").map(value -> {
                try { return Long.parseLong(value.strip()); }
                catch (NumberFormatException ignored) { return 0L; }
            }).orElse(0L);
            return new Response(response.statusCode(), body, retryAfter);
        };
    }

    private static String readBoundedBody(InputStream body) throws IOException {
        // ofInputStream finishes the HTTP request at the headers; keep a deadline for body reads too.
        var timeout = BODY_TIMEOUTS.schedule(() -> {
            try { body.close(); }
            catch (IOException ignored) { /* the reader reports the failure */ }
        }, 10, TimeUnit.SECONDS);
        try (body) {
            byte[] bytes = body.readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length > MAX_BODY_BYTES) throw new IOException("LRCLIB response too large");
            return new String(bytes, StandardCharsets.UTF_8);
        } finally {
            timeout.cancel(false);
        }
    }
}
