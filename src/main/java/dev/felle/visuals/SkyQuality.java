package dev.felle.visuals;

public enum SkyQuality {
    /** Fewest cloud steps, three noise octaves and a lighter aurora: for weak GPUs or the highest frame rates. */
    POOR("Poor", 12, -1),
    BALANCED("Balanced", 24, 0), HIGH("High", 48, 1), ULTRA("Ultra", 96, 2), REAL("REAL", 128, 3);
    public final String label;
    private final int cloudSteps, detailLevel;
    SkyQuality(String label, int cloudSteps, int detailLevel) {
        this.label = label;
        this.cloudSteps = cloudSteps;
        this.detailLevel = detailLevel;
    }
    public int cloudSteps() { return cloudSteps; }
    public int detailLevel() { return detailLevel; }
    public SkyQuality next() { return values()[(ordinal() + 1) % values().length]; }
}
