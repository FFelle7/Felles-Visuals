package dev.felle.visuals.lighting;

public enum ShadowQuality {
    FAST("Fast", 1024, 24), BALANCED("Balanced", 2048, 40), HIGH("High", 4096, 64);

    public final String label;
    public final int resolution, radius;

    ShadowQuality(String label, int resolution, int radius) {
        this.label = label;
        this.resolution = resolution;
        this.radius = radius;
    }
}
