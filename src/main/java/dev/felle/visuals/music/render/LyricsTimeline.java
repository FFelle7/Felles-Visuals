package dev.felle.visuals.music.render;

import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import dev.felle.visuals.music.lyrics.Lyrics;
import dev.felle.visuals.music.playback.PlaybackSnapshot;

/**
 * Decides which line is on screen. Lines never outlive the provider's timing (the next line's start);
 * long instrumental gaps hide the previous line after a reading-time hold instead of leaving it up.
 */
public final class LyricsTimeline {
    static final long MIN_HOLD_MS = 3000, MAX_HOLD_MS = 9000, WORD_TAIL_MS = 1500, PREVIEW_LEAD_MS = 6000;

    private LyricsTimeline() {}

    /**
     * The song time lyrics follow at {@code nowNanos}. The HUD caption and the world lyrics both use this
     * with the same frame time, so they always agree on the active line.
     */
    public static long lyricTime(PlaybackSnapshot snapshot, int timingOffsetMs, long nowNanos) {
        return snapshot.positionAt(nowNanos) - timingOffsetMs;
    }

    public static long displayEnd(LyricLine line) {
        long end;
        if (line.wordTimed()) {
            LyricWord last = line.words().getLast();
            long lastEnd = last.endMs() > last.startMs() ? last.endMs() : last.startMs() + 600;
            end = Math.max(lastEnd + WORD_TAIL_MS, line.startMs() + MIN_HOLD_MS / 2);
        } else {
            end = line.startMs() + Math.clamp(1800 + 330L * line.words().size(), MIN_HOLD_MS, MAX_HOLD_MS);
        }
        return line.endMs() > line.startMs() ? Math.min(line.endMs(), end) : end;
    }

    /** Index of the line to show at {@code timeMs}, or -1 during intros, gaps and outros. */
    public static int activeLine(Lyrics lyrics, long timeMs) {
        int index = lyrics.lineIndexAt(timeMs);
        if (index < 0) return -1;
        LyricLine line = lyrics.lines().get(index);
        return line.isBreak() || timeMs >= displayEnd(line) ? -1 : index;
    }

    /** The first non-empty line starting after {@code timeMs}, if it starts within the preview lead, else -1. */
    public static int upcomingLine(Lyrics lyrics, long timeMs) {
        for (int i = lyrics.lineIndexAt(timeMs) + 1; i < lyrics.lines().size(); i++) {
            LyricLine line = lyrics.lines().get(i);
            if (line.isBreak()) continue;
            return line.startMs() - timeMs <= PREVIEW_LEAD_MS ? i : -1;
        }
        return -1;
    }
}
