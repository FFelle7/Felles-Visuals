package dev.felle.visuals.music.lyrics;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Rejects lyrics that belong to a different song: title, artist and duration all have to agree. */
public final class LyricsMatcher {
    static final long DURATION_TOLERANCE_MS = 4000;
    static final double MIN_TITLE_SIMILARITY = 0.75;
    static final double MIN_ARTIST_SIMILARITY = 0.5;

    private LyricsMatcher() {}

    /** Score in [0, 1], or a negative value when the record must not be used for this query. */
    public static double score(TrackQuery query, LrclibRecord record) {
        if (query.durationMs() > 0 && record.duration() > 0
                && Math.abs(Math.round(record.duration() * 1000) - query.durationMs()) > DURATION_TOLERANCE_MS)
            return -1;
        double title = similarity(TrackQuery.cleanTitle(query.title()), TrackQuery.cleanTitle(record.trackName()));
        if (title < MIN_TITLE_SIMILARITY) return -1;
        double artist = query.artist().isEmpty() ? 0 : Math.max(
                similarity(TrackQuery.cleanArtist(query.artist()), record.artistName()),
                TrackQuery.artistsOverlap(query.artist(), record.artistName()) ? 0.9 : 0);
        if (query.artist().isEmpty()) {
            // Without an artist only a near-exact title with a known, matching duration is trusted.
            if (query.durationMs() <= 0 || title < 0.95) return -1;
        } else if (artist < MIN_ARTIST_SIMILARITY) {
            return -1;
        }
        double durationScore = query.durationMs() > 0 && record.duration() > 0
                ? 1 - Math.abs(record.duration() * 1000 - query.durationMs()) / DURATION_TOLERANCE_MS : 0.5;
        double contentScore = record.hasSyncedLyrics() ? 1 : record.instrumental() ? 0.8 : 0.3;
        return 0.45 * title + 0.3 * artist + 0.15 * durationScore + 0.1 * contentScore;
    }

    public static Optional<LrclibRecord> best(TrackQuery query, List<LrclibRecord> records) {
        LrclibRecord best = null;
        double bestScore = 0;
        for (LrclibRecord record : records) {
            double score = score(query, record);
            if (score > bestScore) { best = record; bestScore = score; }
        }
        return Optional.ofNullable(best);
    }

    /** Dice coefficient over normalized word tokens; 1 for identical strings. */
    static double similarity(String a, String b) {
        String left = TrackQuery.compareForm(a), right = TrackQuery.compareForm(b);
        if (left.isEmpty() || right.isEmpty()) return 0;
        if (left.equals(right)) return 1;
        Set<String> leftTokens = new HashSet<>(List.of(left.split(" "))), rightTokens = new HashSet<>(List.of(right.split(" ")));
        int common = 0;
        for (String token : leftTokens) if (rightTokens.contains(token)) common++;
        double dice = 2.0 * common / (leftTokens.size() + rightTokens.size());
        String compactLeft = left.replace(" ", ""), compactRight = right.replace(" ", "");
        if (compactLeft.equals(compactRight)) return 0.98;
        return dice;
    }
}
