package dev.felle.visuals.surface;

/**
 * Fixed pool of ground decals (footprints, ripples, cracks, scorch, embers). When full, the oldest decal is
 * replaced, so memory and draw cost stay bounded however much happens. Pure data; no Minecraft types.
 */
public final class DecalPool {
    public static final int FOOTPRINT = 0, PUDDLE = 1, SCORCH = 2, CRACK = 3, RIPPLE = 4, WET = 5, SNOW = 6, EMBER = 7;

    final int[] type, color;
    final double[] x, y, z;
    final float[] yaw, halfW, halfL;
    final long[] born, life;
    final boolean[] mirrored;
    private int next, count;

    public DecalPool(int capacity) {
        type = new int[capacity]; color = new int[capacity];
        x = new double[capacity]; y = new double[capacity]; z = new double[capacity];
        yaw = new float[capacity]; halfW = new float[capacity]; halfL = new float[capacity];
        born = new long[capacity]; life = new long[capacity];
        mirrored = new boolean[capacity];
    }

    public int capacity() { return type.length; }
    public int count() { return count; }

    public void add(int kind, double px, double py, double pz, float angle, float w, float l, int argb, long now, long lifeMs, boolean mirror) {
        int i = next;
        next = (next + 1) % type.length;
        if (count < type.length) count++;
        type[i] = kind; x[i] = px; y[i] = py; z[i] = pz; yaw[i] = angle; halfW[i] = w; halfL[i] = l;
        color[i] = argb; born[i] = now; life[i] = Math.max(1, lifeMs); mirrored[i] = mirror;
    }

    /** 0 before birth or after death; quick fade in, long hold, gentle fade over the last 40% of life. */
    public float alpha(int i, long now) {
        long age = now - born[i];
        if (age < 0 || age >= life[i]) return 0f;
        float t = age / (float) life[i];
        if (type[i] == RIPPLE) return 1f - t;
        if (type[i] == EMBER) return (1f - t) * (1f - t);
        float in = Math.min(1f, age / 150f);
        float out = t < 0.6f ? 1f : 1f - (t - 0.6f) / 0.4f;
        return in * out * out;
    }

    /** Ripples open outward as they fade. */
    public float scale(int i, long now) {
        if (type[i] != RIPPLE) return 1f;
        float t = Math.clamp((now - born[i]) / (float) life[i], 0f, 1f);
        return 0.25f + 0.75f * (float) Math.sqrt(t);
    }

    public void clear() { count = 0; next = 0; java.util.Arrays.fill(life, 1); java.util.Arrays.fill(born, Long.MIN_VALUE / 4); }
}
