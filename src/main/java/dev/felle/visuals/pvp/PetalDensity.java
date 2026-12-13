package dev.felle.visuals.pvp;

/** Keep the existing sparse midpoint while allowing a much denser blossom shower at full strength. */
public final class PetalDensity {
    public static final int MAX_PETALS = 4096;
    private PetalDensity() {}
    public static int count(float amount) {
        float density = Float.isFinite(amount) ? Math.clamp(amount, 0f, 1f) : 0.5f;
        if (density <= 0) return 0;
        float upper = Math.max(0f, density * 2f - 1f);
        return Math.round(16f + 112f * density + 3968f * upper * upper * upper);
    }
}
