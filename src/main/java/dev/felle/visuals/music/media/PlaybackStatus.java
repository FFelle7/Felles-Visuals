package dev.felle.visuals.music.media;

/** Platform-neutral playback state; mirrors the Windows GSMTC states. */
public enum PlaybackStatus {
    CLOSED, OPENED, CHANGING, STOPPED, PLAYING, PAUSED;

    public static PlaybackStatus fromWindows(int value) {
        PlaybackStatus[] values = values();
        return value >= 0 && value < values.length ? values[value] : CLOSED;
    }

    public boolean isPlaying() { return this == PLAYING; }
    /** A session that still holds a track the user may resume. */
    public boolean isActive() { return this == PLAYING || this == PAUSED || this == CHANGING; }
}
