package dev.felle.visuals.music.lyrics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** One LRCLIB track record ({@code /api/get} or an {@code /api/search} element). */
public record LrclibRecord(long id, String trackName, String artistName, String albumName, double duration,
                           boolean instrumental, boolean hasWordSync, String plainLyrics, String syncedLyrics, String lyricsfile) {

    public boolean hasSyncedLyrics() { return syncedLyrics != null && !syncedLyrics.isBlank(); }
    public boolean hasPlainLyrics() { return plainLyrics != null && !plainLyrics.isBlank(); }

    /** Where the lyrics came from: NetEase records carry their song id negated. */
    public String source() { return id < 0 ? "NetEase" : "LRCLIB"; }

    public static LrclibRecord fromJson(JsonObject json) {
        return new LrclibRecord(
                number(json, "id"), string(json, "trackName"), string(json, "artistName"), string(json, "albumName"),
                json.has("duration") && json.get("duration").isJsonPrimitive() ? json.get("duration").getAsDouble() : 0,
                bool(json, "instrumental"), bool(json, "hasWordSync"),
                string(json, "plainLyrics"), string(json, "syncedLyrics"), string(json, "lyricsfile"));
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("trackName", trackName);
        json.addProperty("artistName", artistName);
        json.addProperty("albumName", albumName);
        json.addProperty("duration", duration);
        json.addProperty("instrumental", instrumental);
        json.addProperty("hasWordSync", hasWordSync);
        json.addProperty("plainLyrics", plainLyrics);
        json.addProperty("syncedLyrics", syncedLyrics);
        json.addProperty("lyricsfile", lyricsfile);
        return json;
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static boolean bool(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
    }

    private static long number(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsLong() : 0;
    }
}
