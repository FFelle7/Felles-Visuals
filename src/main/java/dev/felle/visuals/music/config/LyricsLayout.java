package dev.felle.visuals.music.config;

/** A world layout captures the current viewpoint once. Fixed is the caption overlay. */
public enum LyricsLayout {
    SCATTER("Scatter", LyricsFontStyle.INTER),
    ARC("Arc", LyricsFontStyle.INTER),
    SCRIPT("Script", LyricsFontStyle.SCRIPT),
    FIXED("Fixed", LyricsFontStyle.DUET);
    public final String label;
    public final LyricsFontStyle font;
    LyricsLayout(String label, LyricsFontStyle font) {
        this.label = label;
        this.font = font;
    }
}
