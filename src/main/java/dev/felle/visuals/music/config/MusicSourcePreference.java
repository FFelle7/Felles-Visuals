package dev.felle.visuals.music.config;

import dev.felle.visuals.music.media.MediaSourceKind;

/**
 * Which player to follow. Windows reports web players by browser, not by site, so YouTube Music and
 * SoundCloud share the web player choice (the installed YouTube Music web app is grouped with them).
 */
public enum MusicSourcePreference {
    AUTOMATIC("Automatic", null),
    SPOTIFY("Spotify", MediaSourceKind.SPOTIFY),
    WEB_PLAYER("Web player (YouTube, YouTube Music, SoundCloud…)", MediaSourceKind.BROWSER),
    OTHER("Other apps", MediaSourceKind.OTHER);

    public final String label;
    private final MediaSourceKind kind;

    MusicSourcePreference(String label, MediaSourceKind kind) {
        this.label = label;
        this.kind = kind;
    }

    public boolean accepts(MediaSourceKind sessionKind) { return kind == null || kind == sessionKind; }
    public MusicSourcePreference next() { return values()[(ordinal() + 1) % values().length]; }
}
