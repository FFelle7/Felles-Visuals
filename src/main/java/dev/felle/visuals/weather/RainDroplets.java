package dev.felle.visuals.weather;

import java.util.SplittableRandom;

/**
 * The small drops thrown up where rain lands: on the ground and on the heads and shoulders of entities. A fixed ring of
 * drops (the oldest is replaced when it is full), each with its own floor: it falls, bounces once with a weaker hop and
 * is gone the second time it lands, or when its short life ends. Pure arithmetic; no game types.
 */
public final class RainDroplets {
    /** Blocks per second squared; a little softer than the game's own so tiny hops read as water. */
    public static final float GRAVITY = 16f;
    private static final float BOUNCE = 0.32f, FRICTION = 0.6f, FADE_PART = 0.35f, MAX_STEP = 0.1f;

    private final double[] x, y, z;
    private final float[] vx, vy, vz, floor, age, life, size;
    private final int[] color;
    private final byte[] landings;
    private int next;
    private boolean pending;
    public boolean hasWork() { return pending; }

    public RainDroplets(int capacity) {
        x = new double[capacity]; y = new double[capacity]; z = new double[capacity];
        vx = new float[capacity]; vy = new float[capacity]; vz = new float[capacity];
        floor = new float[capacity]; age = new float[capacity]; life = new float[capacity]; size = new float[capacity];
        color = new int[capacity];
        landings = new byte[capacity];
        java.util.Arrays.fill(life, 0f);
        java.util.Arrays.fill(age, 1f);
    }

    public int capacity() { return x.length; }

    /** Drops alive right now. */
    public int count() {
        int alive = 0;
        for (int i = 0; i < x.length; i++) if (alive(i)) alive++;
        return alive;
    }

    public void add(double px, double py, double pz, float dx, float dy, float dz, float floorY, float lifeSeconds, float diameter, int argb) {
        pending = true;
        int i = next;
        next = (next + 1) % x.length;
        x[i] = px; y[i] = py; z[i] = pz;
        vx[i] = dx; vy[i] = dy; vz[i] = dz;
        floor[i] = floorY;
        age[i] = 0f; life[i] = lifeSeconds; size[i] = diameter; color[i] = argb;
        landings[i] = 0;
    }

    public boolean alive(int i) { return age[i] < life[i]; }

    /** Every drop gone, for a new world. */
    public void clear() {
        if (!pending) return;
        pending = false;
        java.util.Arrays.fill(life, 0f);
        java.util.Arrays.fill(age, 1f);
    }

    public double x(int i) { return x[i]; }
    public double y(int i) { return y[i]; }
    public double z(int i) { return z[i]; }
    public float vx(int i) { return vx[i]; }
    public float vy(int i) { return vy[i]; }
    public float vz(int i) { return vz[i]; }
    public float size(int i) { return size[i]; }
    public int color(int i) { return color[i]; }

    /** 1 for most of its life, then fading to 0; 0 once it is gone. */
    public float alpha(int i) {
        if (!alive(i)) return 0f;
        float t = age[i] / life[i];
        return t < 1f - FADE_PART ? 1f : Math.max(0f, (1f - t) / FADE_PART);
    }

    /** Moves every drop on by {@code seconds}; a long frame counts as at most a tenth of a second. */
    public void step(float seconds) {
        if (!pending) return;
        pending = false;
        float dt = Math.min(seconds, MAX_STEP);
        for (int i = 0; i < x.length; i++) {
            if (!alive(i)) continue;
            age[i] += dt;
            vy[i] -= GRAVITY * dt;
            x[i] += vx[i] * dt;
            y[i] += vy[i] * dt;
            z[i] += vz[i] * dt;
            if (y[i] < floor[i] && vy[i] < 0) {
                y[i] = floor[i];
                if (landings[i]++ == 0) {
                    vy[i] = -vy[i] * BOUNCE;
                    vx[i] *= FRICTION;
                    vz[i] *= FRICTION;
                } else {
                    age[i] = life[i];
                }
            }
            if (alive(i)) pending = true;
        }
    }

    /** A burst of {@code n} drops flung up and outward from an impact at (x, y, z); the floor is the impact height. */
    public static void crown(RainDroplets pool, SplittableRandom random, double x, double y, double z, int n, int argb) {
        for (int k = 0; k < n; k++) {
            double angle = random.nextDouble() * Math.PI * 2;
            float out = 0.15f + random.nextFloat() * 0.5f;
            pool.add(x + Math.cos(angle) * 0.02, y, z + Math.sin(angle) * 0.02,
                    (float) Math.cos(angle) * out, 1.2f + random.nextFloat() * 1.3f, (float) Math.sin(angle) * out,
                    (float) y, 0.5f, 0.04f + random.nextFloat() * 0.04f, argb);
        }
    }
}
