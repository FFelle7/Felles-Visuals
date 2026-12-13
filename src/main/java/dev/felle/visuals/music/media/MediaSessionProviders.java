package dev.felle.visuals.music.media;

import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Chooses the provider for the running OS. The Windows implementation is loaded reflectively so its
 * JNA/WinRT bindings are never linked on other platforms.
 */
public final class MediaSessionProviders {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    static final String WINDOWS_PROVIDER = "dev.felle.visuals.music.media.windows.WindowsMediaSessionProvider";

    private MediaSessionProviders() {}

    public static MediaSessionProvider create() { return create(System.getProperty("os.name", "")); }

    static MediaSessionProvider create(String osName) {
        String os = osName.toLowerCase(Locale.ROOT);
        if (!os.startsWith("windows"))
            return new UnsupportedMediaSessionProvider("Music detection currently supports Windows 10/11 only");
        try {
            return (MediaSessionProvider) Class.forName(WINDOWS_PROVIDER).getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError error) {
            LOGGER.log(Level.WARNING, "FellesVisuals could not load Windows media session support", error);
            return new UnsupportedMediaSessionProvider("Windows media sessions unavailable: " + error.getClass().getSimpleName());
        }
    }
}
