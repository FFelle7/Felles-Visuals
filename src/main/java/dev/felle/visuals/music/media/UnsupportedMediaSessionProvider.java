package dev.felle.visuals.music.media;

import java.util.List;

/** Used on platforms without a supported media session API; keeps the feature inert. */
public final class UnsupportedMediaSessionProvider implements MediaSessionProvider {
    private final String reason;
    public UnsupportedMediaSessionProvider(String reason) { this.reason = reason; }
    @Override public boolean isSupported() { return false; }
    @Override public String status() { return reason; }
    @Override public List<MediaSession> poll() { return List.of(); }
    @Override public void close() {}
}
