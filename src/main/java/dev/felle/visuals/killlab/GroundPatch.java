package dev.felle.visuals.killlab;

/**
 * The real height of the ground around an impact, one value per block column, so a ripple can lie on steps and slopes
 * instead of being a flat disc that cuts through hills and people. Pure data: {@link HitImpacts} samples the world.
 */
final class GroundPatch {
    static final int RADIUS = 5;
    private static final int SIDE = RADIUS * 2 + 1;
    final int centerX, centerZ;
    private final float[] tops = new float[SIDE * SIDE];

    GroundPatch(int centerX, int centerZ) {
        this.centerX = centerX;
        this.centerZ = centerZ;
        java.util.Arrays.fill(tops, Float.NaN);
    }

    void set(int dx, int dz, float top) { tops[index(dx, dz)] = top; }

    /** Surface height of a column, or NaN where there is none. */
    float top(int dx, int dz) { return Math.abs(dx) > RADIUS || Math.abs(dz) > RADIUS ? Float.NaN : tops[index(dx, dz)]; }

    private static int index(int dx, int dz) { return (dz + RADIUS) * SIDE + dx + RADIUS; }
}
