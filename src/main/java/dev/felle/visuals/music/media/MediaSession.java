package dev.felle.visuals.music.media;

/**
 * Immutable snapshot of one OS media session, as last reported by the provider.
 *
 * @param id                 stable-per-run identifier (app id plus ordinal among sessions of that app)
 * @param positionMs         playback position at {@code positionUpdatedEpochMs}; only meaningful when {@code timelineAvailable}
 * @param durationMs         track length, or 0 when the app does not publish a timeline
 */
public record MediaSession(
        String id,
        String appId,
        MediaSourceKind kind,
        boolean systemCurrent,
        PlaybackStatus status,
        String title,
        String artist,
        String album,
        long durationMs,
        long positionMs,
        long positionUpdatedEpochMs,
        double playbackRate,
        boolean timelineAvailable) {

    public MediaSession {
        title = title == null ? "" : title.strip();
        artist = artist == null ? "" : artist.strip();
        album = album == null ? "" : album.strip();
        if (!Double.isFinite(playbackRate) || playbackRate <= 0) playbackRate = 1.0;
    }

    public boolean hasTrack() { return !title.isEmpty(); }
    public String appLabel() { return MediaSourceKind.appLabel(appId); }
}
