package dev.felle.visuals.music.config;

/** Motion presets for the 3D lyrics. Every preset fades and settles gently; none spins, bounces or flies at the camera. */
public enum LyricsAnimationStyle {
    FLOAT("Float", "Words drift in softly and settle"),
    KINETIC("Kinetic", "Each word lifts gently as it is sung"),
    CINEMATIC("Slow fade", "Long fades out of deeper space");

    public final String label, description;
    LyricsAnimationStyle(String label, String description) { this.label = label; this.description = description; }
    public LyricsAnimationStyle next() { return values()[(ordinal() + 1) % values().length]; }
}
