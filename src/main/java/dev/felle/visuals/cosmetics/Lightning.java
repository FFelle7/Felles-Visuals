package dev.felle.visuals.cosmetics;

/**
 * Fractal lightning in 2D: a channel between two points refined by midpoint displacement, so it is jagged
 * at every scale like a real discharge. Deterministic per seed, so a bolt keeps its shape for its lifetime.
 */
final class Lightning {
    private Lightning() {}

    /** A channel of 2^depth segments from (x0, y0) to (x1, y1); roughness scales sideways kinks to segment length. */
    static float[][] channel(float x0, float y0, float x1, float y1, int depth, float roughness, int seed) {
        int n = 1 << depth;
        float[][] points = new float[n + 1][];
        points[0] = new float[] {x0, y0};
        points[n] = new float[] {x1, y1};
        for (int step = n; step > 1; step >>= 1) {
            for (int i = 0; i < n; i += step) {
                float[] a = points[i], b = points[i + step];
                float dx = b[0] - a[0], dy = b[1] - a[1], length = (float) Math.hypot(dx, dy);
                float offset = (FxWriter.hash(seed, i + step / 2, step) - 0.5f) * roughness * length;
                float nx = length < 1e-6f ? 0f : -dy / length, ny = length < 1e-6f ? 0f : dx / length;
                points[i + step / 2] = new float[] {(a[0] + b[0]) * 0.5f + nx * offset, (a[1] + b[1]) * 0.5f + ny * offset};
            }
        }
        return points;
    }

    /** A channel starting at a point and heading at an angle for a length. */
    static float[][] strike(float x, float y, float angle, float length, int depth, float roughness, int seed) {
        return channel(x, y, x + (float) Math.cos(angle) * length, y + (float) Math.sin(angle) * length, depth, roughness, seed);
    }
}
