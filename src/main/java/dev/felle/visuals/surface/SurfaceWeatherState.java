package dev.felle.visuals.surface;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded local weather history. Only observed exposed ground receives precipitation; old cells dry lazily. */
public final class SurfaceWeatherState {
    private static final float OBSERVATION_SECONDS = 0.05f;
    private static final class Cell {
        float height, wet, drySpeed = 1, duration = 1;
        double last;
        Cell(float height, double last, float wet) {
            this.height = height; this.last = last; this.wet = wet;
        }
    }
    private final int capacity;
    private final Map<Long, Cell> cells = new LinkedHashMap<>(256, 0.75f, true);
    private double time;
    private float forcedWet;

    public SurfaceWeatherState(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("Surface history must have positive capacity");
        this.capacity = capacity;
    }

    public void advance(float seconds) {
        if (Float.isFinite(seconds) && seconds > 0) time += seconds;
    }

    public void observe(int x, float height, int z, boolean exposed, float rain,
                        float fillSpeed, float drySpeed, float duration) {
        long key = key(x, z);
        Cell cell = cells.get(key);
        if (cell == null || Math.abs(cell.height - height) > 0.01f) {
            boolean replacement = cell != null;
            if (cell == null && cells.size() >= capacity) cells.remove(cells.keySet().iterator().next());
            cell = new Cell(height, time - OBSERVATION_SECONDS, replacement ? 0 : forcedWet);
            cells.put(key, cell);
        }
        double elapsed = Math.max(0, time - cell.last);
        float dt = (float) Math.min(OBSERVATION_SECONDS, elapsed);
        dry(cell, (float) Math.max(0, elapsed - dt));
        cell.drySpeed = bounded(drySpeed, 0.1f, 4f, 1);
        cell.duration = bounded(duration, 0.5f, 3f, 1);
        float fill = bounded(fillSpeed, 0.1f, 4f, 1);
        float r = exposed ? bounded(rain, 0, 1, 0) : 0;
        if (r > 0.01f) cell.wet = Math.min(1, cell.wet + dt * r * fill / 40f);
        else cell.wet = Math.max(0, cell.wet - dt * cell.drySpeed / (150f * cell.duration));
        cell.last = time;
    }

    public float wetness(int x, float height, int z) {
        Cell cell = cells.get(key(x, z));
        return cell == null || Math.abs(cell.height - height) > 0.01f ? 0 : cell.wet;
    }

    public int size() { return cells.size(); }
    public void invalidate(int x, int z) { cells.remove(key(x, z)); }
    public void clear() { cells.clear(); time = 0; forcedWet = 0; }

    /** Diagnostic preconditioning, used by the development screenshot harness. */
    public void force(float wet) {
        forcedWet = bounded(wet, 0, 1, 0);
        for (Cell cell : cells.values()) { cell.wet = forcedWet; cell.last = time; }
    }

    private static void dry(Cell cell, float dt) {
        cell.wet = Math.max(0, cell.wet - dt * cell.drySpeed / (150f * cell.duration));
    }

    private static long key(int x, int z) { return (long) x << 32 | z & 0xFFFFFFFFL; }
    private static float bounded(float value, float min, float max, float fallback) {
        return Float.isFinite(value) ? Math.clamp(value, min, max) : fallback;
    }

    /** Continuous world-space variation for local retention; it never moves with the camera. */
    public static float patch(double x, double z) {
        return noise(x * 0.19, z * 0.19) * 0.76f + noise(x * 0.47 + 19.3, z * 0.47 - 7.1) * 0.24f;
    }

    private static float noise(double x, double z) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        float fx = (float) (x - ix), fz = (float) (z - iz);
        fx *= fx * (3 - 2 * fx); fz *= fz * (3 - 2 * fz);
        float a = hash(ix, iz), b = hash(ix + 1, iz), c = hash(ix, iz + 1), d = hash(ix + 1, iz + 1);
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fz;
    }

    private static float hash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFFFF) / (float) 0x1000000;
    }
}
