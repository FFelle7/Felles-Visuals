package dev.felle.visuals.music.config;

/** How present the world lyrics are: Ambient stays small and out of the way, Cinematic is the full 3D stage. */
public enum LyricsMode {
    AMBIENT("Ambient", "Small, faint lyrics high above the crosshair"),
    CINEMATIC("Cinematic", "Full 3D lyric stage with depth and expressive fades"),
    STUDIO("Studio", "Camera-facing phrases sized for a vertical crop");

    public final String label, description;
    LyricsMode(String label, String description) { this.label = label; this.description = description; }
    public LyricsMode next() { return values()[(ordinal() + 1) % values().length]; }
}
