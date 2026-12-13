package dev.felle.visuals.music.lyrics;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A lyrics lookup for one track, plus the metadata clean-up needed for web players whose titles look
 * like {@code "Artist - Song (Official Video)"} and whose artist is a channel such as {@code "Artist - Topic"}.
 *
 * @param durationMs 0 when the player does not report a duration
 */
public record TrackQuery(String title, String artist, String album, long durationMs) {
    private static final Pattern NOISE_BRACKETS = Pattern.compile(
            "\\s*[(\\[{【][^)\\]}】]*\\b(official|video|audio|lyrics?|visuali[sz]er|hd|hq|4k|mv|m/v|color coded|explicit|clean|"
                    + "music video|performance video|lyric video|full song|audio only|prod|free download|free dl|out now|"
                    + "ncs release|premiere|uncensored|with lyrics|letra)\\b[^)\\]}】]*[)\\]}】]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FEATURE_BRACKETS = Pattern.compile("\\s*[(\\[]\\s*(feat\\.?|ft\\.?|featuring|with)\\s[^)\\]]*[)\\]]", Pattern.CASE_INSENSITIVE);
    private static final Pattern FEATURE_TAIL = Pattern.compile("\\s+(feat\\.?|ft\\.?|featuring)\\s.*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PIPE_TAIL = Pattern.compile("\\s+[|｜]\\s.*$");
    /** Trailing hashtags on uploads: "Song #shorts #fyp". */
    private static final Pattern HASHTAG_TAIL = Pattern.compile("(\\s+#[\\p{L}\\p{N}_]+)+\\s*$");
    /**
     * Channel-style artists on YouTube and SoundCloud ("TheWeekndVEVO", "Artist - Topic", "NoCopyrightSounds",
     * "X Records"): with such an uploader, an "Artist - Song" title is the real metadata.
     */
    private static final Pattern UPLOADER = Pattern.compile(
            "(vevo|\\b(topic|official|records|recordings|music|sounds|tv|channel|entertainment|label|lyrics))\\s*$", Pattern.CASE_INSENSITIVE);
    /**
     * Spotify (and Apple Music) name versions after a dash or in brackets: "Song - Remastered 2011", "Song - Live",
     * "Song - Radio Edit", "Song (2015 Remaster)", "Song - From \"Film\"". LRCLIB usually has the plain title.
     */
    private static final Pattern VERSION_TAIL = Pattern.compile(
            "\\s+[-–—]\\s+(\\d{4}\\s+)?(remaster(ed)?|re-?recorded|live|radio edit|single version|album version|edit|mono|stereo|"
                    + "acoustic|demo|bonus track|explicit|clean|extended|original mix|from|sped up|slowed)\\b.*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VERSION_BRACKETS = Pattern.compile(
            "\\s*[(\\[]\\s*(\\d{4}\\s+)?(remaster(ed)?|re-?recorded|radio edit|single version|album version|mono|stereo|bonus track|"
                    + "deluxe|from)\\b[^)\\]]*[)\\]]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ARTIST_NOISE = Pattern.compile("(\\s*-\\s*topic|\\s*vevo|\\s+official)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARTIST_SPLIT = Pattern.compile("\\s*(,|&|\\bx\\b|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\band\\b|/|;)\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern DASH_SPLIT = Pattern.compile("\\s+[-–—]\\s+");
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{N}]+");

    public TrackQuery {
        title = title == null ? "" : title.strip();
        artist = artist == null ? "" : artist.strip();
        album = album == null ? "" : album.strip();
        durationMs = Math.max(0, durationMs);
    }

    /** Cache identity: normalized primary artist and title. Duration is validated separately. */
    public String cacheKey() { return compareForm(primaryArtist(cleanArtist(artist))) + "|" + compareForm(cleanTitle(title)); }

    /** Ordered, de-duplicated metadata variants to try against the exact-match endpoint. */
    public List<TrackQuery> variants() {
        Map<String, TrackQuery> ordered = new LinkedHashMap<>();
        String cleanTitle = cleanTitle(title), cleanArtist = cleanArtist(artist);
        List<TrackQuery> split = new ArrayList<>();
        String[] parts = DASH_SPLIT.split(title, 2);
        if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
            // "Artist - Song" titles from web players (artist is then often an uploader/channel). Tried last;
            // results still have to pass LyricsMatcher against the reported duration.
            split.add(new TrackQuery(cleanTitle(parts[1]), parts[0].strip(), "", durationMs));
        }
        // Web uploads: when the uploader is a channel or the title starts with the artist, the split comes first.
        boolean uploaded = !split.isEmpty() && (UPLOADER.matcher(artist.strip()).find()
                || artistsOverlap(split.getFirst().artist(), artist));
        if (artist.isEmpty() || uploaded) split.forEach(query -> ordered.putIfAbsent(query.signature(), query));
        if (!artist.isEmpty()) {
            add(ordered, new TrackQuery(title, artist, album, durationMs));
            add(ordered, new TrackQuery(cleanTitle, cleanArtist, "", durationMs));
            add(ordered, new TrackQuery(cleanTitle, primaryArtist(cleanArtist), "", durationMs));
        }
        split.forEach(query -> add(ordered, query));
        return List.copyOf(ordered.values());
    }

    private static void add(Map<String, TrackQuery> ordered, TrackQuery query) {
        if (!query.title.isEmpty() && !query.artist.isEmpty()) ordered.putIfAbsent(query.signature(), query);
    }

    private String signature() { return title.toLowerCase(Locale.ROOT) + "\u0000" + artist.toLowerCase(Locale.ROOT) + "\u0000" + album.toLowerCase(Locale.ROOT); }

    public static String cleanTitle(String title) {
        String result = NOISE_BRACKETS.matcher(title).replaceAll("");
        result = FEATURE_BRACKETS.matcher(result).replaceAll("");
        result = FEATURE_TAIL.matcher(result).replaceAll("");
        result = PIPE_TAIL.matcher(result).replaceAll("");
        result = HASHTAG_TAIL.matcher(result).replaceAll("");
        result = VERSION_BRACKETS.matcher(result).replaceAll("");
        result = VERSION_TAIL.matcher(result).replaceAll("");
        result = result.replaceAll("\\s+", " ").strip();
        return result.isEmpty() ? title.strip() : result;
    }

    public static String cleanArtist(String artist) {
        String result = ARTIST_NOISE.matcher(artist.strip()).replaceAll("").strip();
        return result.isEmpty() ? artist.strip() : result;
    }

    public static String primaryArtist(String artist) {
        String[] parts = ARTIST_SPLIT.split(artist, 2);
        return parts.length > 0 && !parts[0].isBlank() ? parts[0].strip() : artist.strip();
    }

    /** Lowercase, accent-free, punctuation-free form for comparisons. */
    public static String compareForm(String text) {
        String decomposed = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKD);
        String plain = DIACRITICS.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT).replace("&", " and ");
        return NON_ALNUM.matcher(plain).replaceAll(" ").strip();
    }

    static boolean artistsOverlap(String a, String b) {
        String left = compareForm(primaryArtist(a)), right = compareForm(primaryArtist(b));
        return !left.isEmpty() && !right.isEmpty() && (left.contains(right) || right.contains(left));
    }
}
