package dev.felle.visuals.music.lyrics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NetEase Cloud Music's public endpoints (music.163.com, no key): song search plus line- and word-synced
 * lyrics. A fallback for songs LRCLIB has no synced lyrics for. Results come back as LRCLIB-shaped records
 * with a negative id (see {@link LrclibRecord#source()}); word timing is carried as enhanced LRC.
 * Always invoked from the lyrics worker thread.
 */
public final class NeteaseClient {
    static final String BASE = "https://music.163.com/api/";
    private static final int SEARCH_LIMIT = 10;
    private static final Pattern YRC_LINE = Pattern.compile("^\\[(\\d+),(\\d+)](.*)$");
    private static final Pattern YRC_WORD = Pattern.compile("\\((\\d+),(\\d+),\\d+\\)([^(]*)");
    private static final Pattern LRC_TEXT = Pattern.compile("^((?:\\[\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?])+)(.*)$");
    /** Credit labels NetEase puts on the first and last lines ("作词 : …", "Producer: …"). */
    private static final Set<String> CREDIT_LABELS = Set.of(
            "作词", "作曲", "编曲", "制作人", "制作", "监制", "混音", "混音师", "母带", "母带处理", "录音", "录音师", "和声", "和音",
            "吉他", "贝斯", "鼓", "弦乐", "键盘", "钢琴", "出品", "发行", "企划", "统筹", "词", "曲", "演唱", "原唱", "人声",
            "配唱", "配唱制作人", "op", "sp", "lyrics", "lyricist", "lyrics by", "composer", "composed by", "written by",
            "producer", "produced by", "arranger", "arranged by", "mixing", "mixed by", "mixing engineer", "mastering",
            "mastered by", "mastering engineer", "recording", "recorded by", "vocals", "vocal", "guitar", "bass", "drums",
            "keyboard", "strings", "publisher", "label", "music", "words", "words by", "music by");
    private static final Pattern INSTRUMENTAL_TEXT = Pattern.compile("纯音乐，请欣赏|纯音乐,请欣赏|此歌曲为没有填词的纯音乐");

    private final LrclibClient.Transport transport;

    public NeteaseClient(LrclibClient.Transport transport) { this.transport = transport; }

    /** Candidate songs, as records without lyrics, for {@link LyricsMatcher}. */
    public List<LrclibRecord> search(String title, String artist) throws IOException, InterruptedException {
        String terms = artist.isEmpty() ? title : title + " " + artist;
        JsonObject json = request("search/get", "s", terms, "type", "1", "limit", Integer.toString(SEARCH_LIMIT));
        JsonObject result = json.has("result") && json.get("result").isJsonObject() ? json.getAsJsonObject("result") : null;
        if (result == null || !result.has("songs") || !result.get("songs").isJsonArray()) return List.of();
        List<LrclibRecord> songs = new ArrayList<>();
        for (JsonElement element : result.getAsJsonArray("songs")) {
            if (!element.isJsonObject()) continue;
            JsonObject song = element.getAsJsonObject();
            long id = number(song, "id");
            if (id <= 0) continue;
            StringJoiner artists = new StringJoiner(", ");
            if (song.has("artists") && song.get("artists").isJsonArray())
                for (JsonElement a : song.getAsJsonArray("artists"))
                    if (a.isJsonObject()) artists.add(string(a.getAsJsonObject(), "name"));
            String album = song.has("album") && song.get("album").isJsonObject() ? string(song.getAsJsonObject("album"), "name") : "";
            songs.add(new LrclibRecord(-id, string(song, "name"), artists.toString(), album, number(song, "duration") / 1000.0,
                    false, false, "", "", ""));
        }
        return songs;
    }

    /** Lyrics for a song from {@link #search}: word-synced when NetEase has them, otherwise line-synced. */
    public Optional<LrclibRecord> lyrics(LrclibRecord song) throws IOException, InterruptedException {
        JsonObject json = request("song/lyric/v1", "id", Long.toString(-song.id()), "lv", "1", "yv", "1", "tv", "-1");
        if (bool(json, "uncollected")) return Optional.empty();
        String lrc = nested(json, "lrc"), yrc = nested(json, "yrc");
        boolean instrumental = bool(json, "nolyric") || bool(json, "pureMusic") || INSTRUMENTAL_TEXT.matcher(lrc).find();
        if (instrumental)
            return Optional.of(new LrclibRecord(song.id(), song.trackName(), song.artistName(), song.albumName(), song.duration(),
                    true, false, "", "", ""));
        String words = yrcToLrc(yrc);
        String synced = words.lines().count() >= 3 ? words : stripCredits(lrc);
        if (synced.isBlank()) return Optional.empty();
        return Optional.of(new LrclibRecord(song.id(), song.trackName(), song.artistName(), song.albumName(), song.duration(),
                false, false, "", synced, ""));
    }

    /** NetEase word timing ({@code [lineMs,durMs](wordMs,durMs,0)word…}) as enhanced LRC with word start and end tags. */
    static String yrcToLrc(String yrc) {
        if (yrc == null || yrc.isBlank()) return "";
        StringBuilder out = new StringBuilder();
        for (String raw : yrc.split("\\r?\\n")) {
            Matcher line = YRC_LINE.matcher(raw.strip());
            if (!line.matches()) continue; // JSON credit lines and blanks
            StringBuilder body = new StringBuilder();
            StringBuilder text = new StringBuilder();
            Matcher word = YRC_WORD.matcher(line.group(3));
            while (word.find()) {
                long start = Long.parseLong(word.group(1)), end = start + Long.parseLong(word.group(2));
                String token = word.group(3);
                if (token.isEmpty()) continue;
                // The word keeps its trailing space inside its segment (that is how LRC separates words); the end tag follows.
                body.append('<').append(stamp(start)).append('>').append(token).append('<').append(stamp(end)).append('>');
                text.append(token);
            }
            if (text.isEmpty() || isCredit(text.toString())) continue;
            out.append('[').append(stamp(Long.parseLong(line.group(1)))).append(']').append(body.toString().stripTrailing()).append('\n');
        }
        return out.toString();
    }

    /** Line-synced LRC without NetEase's producer/lyricist/composer lines. */
    static String stripCredits(String lrc) {
        if (lrc == null || lrc.isBlank()) return "";
        StringBuilder out = new StringBuilder();
        for (String raw : lrc.split("\\r?\\n")) {
            Matcher line = LRC_TEXT.matcher(raw.strip());
            if (line.matches() && isCredit(line.group(2))) continue;
            out.append(raw.strip()).append('\n');
        }
        return out.toString();
    }

    static boolean isCredit(String text) {
        String line = text.strip();
        int colon = -1;
        for (int i = 0; i < line.length() && i <= 24; i++)
            if (line.charAt(i) == ':' || line.charAt(i) == '：') { colon = i; break; }
        if (colon <= 0) return false;
        return CREDIT_LABELS.contains(line.substring(0, colon).strip().toLowerCase(Locale.ROOT));
    }

    private static String stamp(long ms) {
        return String.format(Locale.ROOT, "%02d:%02d.%03d", ms / 60_000, ms / 1000 % 60, ms % 1000);
    }

    private JsonObject request(String endpoint, String... params) throws IOException, InterruptedException {
        StringJoiner query = new StringJoiner("&");
        for (int i = 0; i + 1 < params.length; i += 2)
            query.add(params[i] + "=" + URLEncoder.encode(params[i + 1], StandardCharsets.UTF_8));
        LrclibClient.Response response = transport.get(URI.create(BASE + endpoint + "?" + query));
        if (response.status() < 200 || response.status() >= 300) throw new IOException("NetEase HTTP " + response.status());
        JsonElement json = JsonParser.parseString(response.body() == null ? "" : response.body());
        if (!json.isJsonObject()) throw new IOException("Unexpected NetEase response");
        JsonObject object = json.getAsJsonObject();
        // NetEase reports refusals (rate limits, anti-abuse) in the body with HTTP 200.
        if (object.has("code") && number(object, "code") != 200) throw new IOException("NetEase code " + number(object, "code"));
        return object;
    }

    private static String nested(JsonObject json, String key) {
        return json.has(key) && json.get(key).isJsonObject() ? string(json.getAsJsonObject(key), "lyric") : "";
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() || !value.isJsonPrimitive() ? "" : value.getAsString();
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
