package dev.felle.visuals.music.media;

import java.util.List;
import java.util.Optional;

/**
 * Reads the OS media sessions. Implementations are thread-confined: every method is called
 * from the single music polling thread, never from the render thread.
 */
public interface MediaSessionProvider extends AutoCloseable {
    /** False when the platform cannot provide sessions; {@link #poll()} then always returns an empty list. */
    boolean isSupported();

    /** Short human readable state for the settings screen. */
    String status();

    /** Blocking read of all current sessions. */
    List<MediaSession> poll() throws MediaProviderException;

    /** Encoded (PNG/JPEG) album art of the given session, if the app publishes one. */
    default Optional<byte[]> readArtwork(String sessionId) { return Optional.empty(); }

    @Override void close();
}
