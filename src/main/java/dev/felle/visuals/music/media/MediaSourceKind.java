package dev.felle.visuals.music.media;

import java.util.Locale;

/** Coarse classification of a media session by the app that owns it. */
public enum MediaSourceKind {
    SPOTIFY("Spotify"),
    /** Web players (YouTube Music, SoundCloud, ...) and their installed web-app shells. */
    BROWSER("Web player"),
    OTHER("Other app");

    public final String label;
    MediaSourceKind(String label) { this.label = label; }

    /** Classifies a Windows AppUserModelID such as {@code Spotify.exe} or {@code MSEdge}. */
    public static MediaSourceKind fromAppId(String appId) {
        String id = appId == null ? "" : appId.toLowerCase(Locale.ROOT);
        if (id.contains("spotify")) return SPOTIFY;
        if (id.contains("chrome") || id.contains("msedge") || id.contains("edge") || id.contains("firefox")
                || id.equals("308046b0af4a39cb") || id.contains("brave") || id.contains("opera")
                || id.contains("vivaldi") || id.contains("_crx_") || id.contains("youtube-music")
                || id.contains("youtubemusic") || id.contains("soundcloud"))
            return BROWSER;
        return OTHER;
    }

    /** Human readable app name for status lines. */
    public static String appLabel(String appId) {
        String id = appId == null ? "" : appId.toLowerCase(Locale.ROOT);
        if (id.contains("spotify")) return "Spotify";
        if (id.contains("_crx_cinhimbnkkaeohfgghhklpknlkffjgod") || id.contains("youtube-music") || id.contains("youtubemusic"))
            return "YouTube Music app";
        if (id.contains("msedge") || id.contains("edge")) return "Microsoft Edge";
        if (id.contains("chrome")) return "Google Chrome";
        if (id.contains("firefox") || id.equals("308046b0af4a39cb")) return "Firefox";
        if (id.contains("brave")) return "Brave";
        if (id.contains("opera")) return "Opera";
        if (id.contains("vivaldi")) return "Vivaldi";
        if (appId == null || appId.isBlank()) return "Unknown app";
        if (appId.contains("!")) {
            // Packaged apps: "Publisher.Name_hash!Entry" -> "Name".
            String family = appId.substring(0, appId.indexOf('!'));
            if (family.contains("_")) family = family.substring(0, family.indexOf('_'));
            return family.contains(".") ? family.substring(family.lastIndexOf('.') + 1) : family;
        }
        return appId.endsWith(".exe") ? appId.substring(0, appId.length() - 4) : appId;
    }
}
