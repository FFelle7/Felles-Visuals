package dev.felle.visuals.music.playback;

import dev.felle.visuals.music.lyrics.LyricsResult;
import dev.felle.visuals.music.media.PlaybackStatus;

/**
 * Everything the renderers need for one frame, published atomically by the polling thread. Lyrics
 * travel in the same object so a frame can never pair one song's position with another song's lyrics.
 *
 * @param track           null when nothing is selected
 * @param trackGeneration increments on every song change (drives transitions)
 * @param seekGeneration  increments when a seek is detected
 */
public record PlaybackSnapshot(
        MusicTrack track,
        PlaybackStatus status,
        long positionMs,
        long capturedNanos,
        double rate,
        TimingSource timing,
        long trackGeneration,
        long seekGeneration,
        LyricsResult lyrics,
        String sourceStatus,
        String detectedSources) {

    /** No detection was requested, or the user turned the visualizer off. */
    public static final PlaybackSnapshot EMPTY = idle("Music visualizer is off", "");

    public static PlaybackSnapshot idle(String status, String detectedSources) {
        return new PlaybackSnapshot(null, PlaybackStatus.CLOSED, 0, System.nanoTime(), 1, TimingSource.NONE, 0, 0,
                LyricsResult.of(LyricsResult.Status.DISABLED, ""), status, detectedSources);
    }

    public boolean hasTrack() { return track != null; }
    public boolean playing() { return track != null && status.isPlaying(); }

    /** Extrapolated playback position at {@code nanoTime} (e.g. {@link System#nanoTime()} on the render thread). */
    public long positionAt(long nanoTime) {
        if (!playing()) return positionMs;
        long position = positionMs + (long) ((nanoTime - capturedNanos) / 1_000_000.0 * rate);
        return track.durationMs() > 0 ? Math.min(position, track.durationMs()) : position;
    }

    public PlaybackSnapshot withLyrics(LyricsResult result) {
        return new PlaybackSnapshot(track, status, positionMs, capturedNanos, rate, timing, trackGeneration, seekGeneration, result, sourceStatus, detectedSources);
    }
}
