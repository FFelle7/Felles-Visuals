package dev.felle.visuals.music.config;

/** Presentation modes for lyrics in the world and on screen. */
public enum LyricsMode {
    AMBIENT("Ambient", "Small, faint lyrics high above the crosshair"),
    CINEMATIC("Cinematic", "Full 3D lyric stage with depth and expressive fades"),
    STUDIO("Studio", "Scatter words in the world, curve them into lines or pin them to the screen");

    public final String label, description;
    LyricsMode(String label, String description) { this.label = label; this.description = description; }
    public LyricsMode next() { return values()[(ordinal() + 1) % values().length]; }
}
