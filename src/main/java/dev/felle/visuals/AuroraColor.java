package dev.felle.visuals;

/** Aurora palettes; the shader selects by ordinal. {@code swatch} is the body colour shown in the settings. */
public enum AuroraColor {
    GREEN("Green", 0x2EE88A),
    VIOLET("Violet", 0x8C5CFF),
    TEAL("Teal", 0x24D6E6),
    ROSE("Rose", 0xFF5CA8),
    ARCTIC("Arctic", 0xA8C8FF);

    public final String label;
    public final int swatch;
    AuroraColor(String label, int swatch) { this.label = label; this.swatch = swatch; }
}
