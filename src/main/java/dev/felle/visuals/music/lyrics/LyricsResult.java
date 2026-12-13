package dev.felle.visuals.music.lyrics;

import java.util.logging.Level;
import java.util.logging.Logger;

/** Outcome of a lyrics lookup; {@code lyrics} is non-null only for {@link Status#SYNCED}. */
public record LyricsResult(Status status, Lyrics lyrics, String detail) {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");

    public enum Status {
        SEARCHING, SYNCED, UNSYNCED_ONLY, INSTRUMENTAL, NOT_FOUND, ERROR, CANCELLED, DISABLED;
        public boolean isFinal() { return this != SEARCHING && this != CANCELLED; }
    }

    public static LyricsResult of(Status status, String detail) { return new LyricsResult(status, null, detail); }

    public boolean hasLyrics() { return status == Status.SYNCED && lyrics != null; }

    /** Picks the best timed representation of a record; never derives timing from plain lyrics. */
    public static LyricsResult fromRecord(LrclibRecord record) {
        if (record.instrumental()) return of(Status.INSTRUMENTAL, "Instrumental track");
        if (record.hasWordSync() && !record.lyricsfile().isBlank()) {
            try {
                Lyrics lyrics = LyricsfileParser.parse(record.lyricsfile());
                if (!lyrics.isEmpty() && lyrics.wordTimed()) return new LyricsResult(Status.SYNCED, lyrics, "Word-synced lyrics · " + record.source());
            } catch (IllegalArgumentException error) {
                LOGGER.log(Level.FINE, "Unreadable Lyricsfile for LRCLIB record " + record.id() + "; using LRC", error);
            }
        }
        if (record.hasSyncedLyrics()) {
            Lyrics lyrics = LrcParser.parse(record.syncedLyrics());
            if (!lyrics.isEmpty())
                return new LyricsResult(Status.SYNCED, lyrics, (lyrics.wordTimed() ? "Word-synced lyrics · " : "Synced lyrics · ") + record.source());
        }
        if (record.hasPlainLyrics()) return of(Status.UNSYNCED_ONLY, "Only unsynced lyrics exist for this song");
        return of(Status.NOT_FOUND, "No synced lyrics found");
    }
}
