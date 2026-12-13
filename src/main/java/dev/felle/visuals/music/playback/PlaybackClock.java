package dev.felle.visuals.music.playback;

import dev.felle.visuals.music.media.MediaSession;

/**
 * Turns sparse timeline reports into a smooth position. Small disagreements are blended in to avoid
 * visible jitter; large jumps are treated as seeks. Confined to the polling thread; readers use
 * {@link PlaybackSnapshot}.
 */
public final class PlaybackClock {
    static final long SEEK_THRESHOLD_MS = 1200;
    static final long JITTER_MS = 30;
    static final double BLEND = 0.3;
    /** A playing timeline last updated longer ago than the track itself is not being maintained. */
    static final long STALE_SLACK_MS = 10_000;

    private long anchorPositionMs;
    private long anchorNanos;
    private boolean playing;
    private double rate = 1;
    private TimingSource timing = TimingSource.NONE;
    private boolean sawTrackStart;
    private long seekGeneration;

    public void reset() {
        anchorPositionMs = 0;
        playing = false;
        timing = TimingSource.NONE;
        sawTrackStart = false;
    }

    /**
     * @param trackChanged    the selected song differs from the previous poll
     * @param observedStart   the change was observed live (not at start-up), so a local clock can start at 0
     */
    public void update(MediaSession session, boolean trackChanged, boolean observedStart, long nowEpochMs, long nowNanos) {
        boolean nowPlaying = session.status().isPlaying();
        long predicted = positionAt(nowNanos);
        if (trackChanged) sawTrackStart = observedStart;

        if (session.timelineAvailable() && !stale(session, nowPlaying, nowEpochMs)) {
            long reported = session.positionMs();
            if (nowPlaying && session.positionUpdatedEpochMs() > 0)
                reported += (long) (Math.max(0, nowEpochMs - session.positionUpdatedEpochMs()) * session.playbackRate());
            reported = clamp(reported, session.durationMs());
            if (trackChanged || timing != TimingSource.REPORTED || nowPlaying != playing) {
                anchorPositionMs = reported;
            } else {
                long error = reported - predicted;
                if (Math.abs(error) > SEEK_THRESHOLD_MS) { anchorPositionMs = reported; seekGeneration++; }
                else anchorPositionMs = Math.abs(error) > JITTER_MS ? predicted + Math.round(error * BLEND) : predicted;
            }
            timing = TimingSource.REPORTED;
        } else if (sawTrackStart) {
            anchorPositionMs = trackChanged ? 0 : predicted;
            timing = TimingSource.ESTIMATED;
        } else {
            anchorPositionMs = 0;
            timing = TimingSource.NONE;
        }
        anchorNanos = nowNanos;
        playing = nowPlaying;
        rate = session.playbackRate();
    }

    private static boolean stale(MediaSession session, boolean playing, long nowEpochMs) {
        return playing && session.positionUpdatedEpochMs() > 0 && session.durationMs() > 0
                && nowEpochMs - session.positionUpdatedEpochMs() > session.durationMs() + STALE_SLACK_MS;
    }

    private static long clamp(long position, long duration) {
        return Math.max(0, duration > 0 ? Math.min(position, duration) : position);
    }

    public long positionAt(long nanos) {
        return playing ? anchorPositionMs + (long) ((nanos - anchorNanos) / 1_000_000.0 * rate) : anchorPositionMs;
    }

    public long anchorPositionMs() { return anchorPositionMs; }
    public long anchorNanos() { return anchorNanos; }
    public boolean playing() { return playing; }
    public double rate() { return rate; }
    public TimingSource timing() { return timing; }
    public long seekGeneration() { return seekGeneration; }
}
