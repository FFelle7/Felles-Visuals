package dev.felle.visuals.cosmetics;

/** Tiny float[3] helpers for the cosmetic meshes; allocation is per vertex batch, not per frame of world data. */
final class Vec {
    private Vec() {}

    static float[] of(float x, float y, float z) { return new float[] {x, y, z}; }
    static float[] add(float[] a, float[] b) { return of(a[0] + b[0], a[1] + b[1], a[2] + b[2]); }
    static float[] sub(float[] a, float[] b) { return of(a[0] - b[0], a[1] - b[1], a[2] - b[2]); }
    static float[] scale(float[] a, float s) { return of(a[0] * s, a[1] * s, a[2] * s); }
    static float[] lerp(float[] a, float[] b, float t) { return of(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t); }
    static float[] addScaled(float[] a, float[] b, float s) { return of(a[0] + b[0] * s, a[1] + b[1] * s, a[2] + b[2] * s); }
    static float dot(float[] a, float[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    static float length(float[] a) { return (float) Math.sqrt(dot(a, a)); }
    static float[] cross(float[] a, float[] b) {
        return of(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]);
    }
    static float[] normalize(float[] a) {
        float length = length(a);
        return length < 1e-7f ? of(0, 0, 1) : scale(a, 1f / length);
    }
    static float[] normal(float[] a, float[] b, float[] c) { return normalize(cross(sub(b, a), sub(c, a))); }
    static float[] mirror(float[] a, int side) { return of(a[0] * side, a[1], a[2]); }
    /** Quadratic Bézier through a and c with control point b. */
    static float[] bezier(float[] a, float[] b, float[] c, float t) {
        float u = 1f - t;
        return of(u * u * a[0] + 2 * u * t * b[0] + t * t * c[0], u * u * a[1] + 2 * u * t * b[1] + t * t * c[1],
            u * u * a[2] + 2 * u * t * b[2] + t * t * c[2]);
    }
}
