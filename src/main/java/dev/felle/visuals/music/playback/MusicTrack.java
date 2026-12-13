package dev.felle.visuals.music.playback;

import dev.felle.visuals.music.media.MediaSession;
import dev.felle.visuals.music.media.MediaSourceKind;

/** The song currently selected for display. Identity ignores duration, which some players publish late. */
public record MusicTrack(String sessionId, MediaSourceKind kind, String appLabel, String title, String artist, String album, long durationMs) {
    public static MusicTrack of(MediaSession session) {
        return new MusicTrack(session.id(), session.kind(), session.appLabel(), session.title(), session.artist(), session.album(), session.durationMs());
    }

    public String identity() { return sessionId + '\u0000' + title + '\u0000' + artist + '\u0000' + album; }
}
