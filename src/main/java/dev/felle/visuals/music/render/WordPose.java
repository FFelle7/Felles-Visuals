package dev.felle.visuals.music.render;

/**
 * Mutable per-word animation output, reused every frame to avoid allocation. Offsets are in font
 * units (a line is 9 units tall); {@code z > 0} moves toward the viewer.
 */
public final class WordPose {
    public float alpha, scale, x, y, z, rotation;
    /** 0 = text colour, 1 = accent colour. */
    public float highlight;
    /** 0..1 strength of the glow layers. */
    public float glow;
    /** Cinema edge separation and solid side-wall depth, in font units. */
    public float split, extrusion;

    void reset() {
        alpha = 1; scale = 1; x = 0; y = 0; z = 0; rotation = 0; highlight = 0; glow = 0; split = 0; extrusion = 0;
    }
}
