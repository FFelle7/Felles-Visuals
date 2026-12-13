package dev.felle.visuals.music.config;

public enum LyricsFontStyle {
    SCRIPT("Handwritten neon"), REGULAR("Regular"), BOLD("Bold"), UPPERCASE("Bold caps");

    public final String label;
    LyricsFontStyle(String label) { this.label = label; }
    public LyricsFontStyle next() { return values()[(ordinal() + 1) % values().length]; }
}
