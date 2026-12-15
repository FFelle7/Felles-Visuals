package dev.felle.visuals.killlab;

import java.util.random.RandomGenerator;

/**
 * Fixed-size particle simulation for death effects. Pure math (no Minecraft types), so the world renderer
 * and the Kill Lab preview run the exact same effects. When full, the oldest particles are reused.
 */
public final class KillParticles {
    /** The ring's local coordinates must stay within the shader's shape encoding, so it starts at this radius. */
    static final float GROUND_RING_START = 0.55f;
    public static final int DOT = 0, SHARD = 1, WISP = 2, RING = 3, BOLT = 4, SQUARE = 5, SPARK = 6, SMOKE = 7;

    final int capacity;
    final double[] x, y, z;
    final float[] vx, vy, vz, ex, ey, ez, age, life, size, grow, gravity, drag, spin, floorY;
    final int[] color, shape;
    final boolean[] flat, cooling, thin;
    /** Drawn over whatever is in front: a flash that a body would otherwise cut in half. */
    final boolean[] onTop;
    /** Ground under a ripple; null for a ring that keeps its own plane. */
    final GroundPatch[] ground;
    private GroundPatch nextGround;
    final float[] axisX, axisY, axisZ;
    private int next;
    // The next update must include delayed particles and emitters that have not produced a particle yet.
    private boolean pending;
    public boolean hasWork() { return pending; }

    // Continuous emitters (wisps, embers, glitch) run for a while after the death.
    private static final int EMITTERS = 48;
    private final DeathEffect[] emitEffect = new DeathEffect[EMITTERS];
    private final double[] emitX = new double[EMITTERS], emitY = new double[EMITTERS], emitZ = new double[EMITTERS];
    private final float[] emitW = new float[EMITTERS], emitH = new float[EMITTERS], emitLeft = new float[EMITTERS], emitCarry = new float[EMITTERS];
    private final KillPreset[] emitPreset = new KillPreset[EMITTERS];
    private int emitNext;
    private final RandomGenerator random;

    public KillParticles(int capacity, RandomGenerator random) {
        this.capacity = capacity;
        this.random = random;
        x = new double[capacity]; y = new double[capacity]; z = new double[capacity];
        vx = new float[capacity]; vy = new float[capacity]; vz = new float[capacity];
        ex = new float[capacity]; ey = new float[capacity]; ez = new float[capacity];
        age = new float[capacity]; life = new float[capacity]; size = new float[capacity]; grow = new float[capacity];
        gravity = new float[capacity]; drag = new float[capacity]; spin = new float[capacity]; floorY = new float[capacity];
        color = new int[capacity]; shape = new int[capacity]; flat = new boolean[capacity];
        cooling = new boolean[capacity]; thin = new boolean[capacity];
        onTop = new boolean[capacity]; ground = new GroundPatch[capacity];
        axisX = new float[capacity]; axisY = new float[capacity]; axisZ = new float[capacity];
        clear();
    }

    public void clear() {
        pending = false;
        nextGround = null;
        java.util.Arrays.fill(ground, null);
        java.util.Arrays.fill(emitPreset, null);
        java.util.Arrays.fill(life, 0f);
        java.util.Arrays.fill(age, 1f);
        java.util.Arrays.fill(emitLeft, 0f);
    }

    public int alive() {
        int n = 0;
        for (int i = 0; i < capacity; i++) if (age[i] < life[i]) n++;
        return n;
    }

    /** The ground the next shockwave should lie on; null keeps it a flat ring (the Lab's preview has no world). */
    void nextGround(GroundPatch patch) { nextGround = patch; }

    /** Plays a preset's effects for a body standing at (x, y, z) with the given width and height. */
    public void play(KillPreset preset, double px, double py, double pz, float width, float height) {
        start(preset.effectA, preset, px, py, pz, width, height);
        if (preset.effectB != preset.effectA) start(preset.effectB, preset, px, py, pz, width, height);
        nextGround = null;
    }

    private void start(DeathEffect effect, KillPreset p, double px, double py, double pz, float w, float h) {
        float amount = p.amount, speed = p.speed;
        switch (effect) {
            case NONE -> {}
            case SOUL_WISPS, EMBERS, GLITCH -> {
                pending = true;
                int e = emitNext;
                emitNext = (emitNext + 1) % EMITTERS;
                emitEffect[e] = effect; emitPreset[e] = p;
                emitX[e] = px; emitY[e] = py; emitZ[e] = pz; emitW[e] = w; emitH[e] = h;
                emitLeft[e] = (effect == DeathEffect.SOUL_WISPS ? 1.6f : effect == DeathEffect.EMBERS ? 1.1f : 0.9f) / speed;
                emitCarry[e] = 0f;
            }
            case SHATTER -> {
                int count = Math.round(70 * amount);
                for (int i = 0; i < count; i++) {
                    double ax = px + (r() - 0.5) * w, ay = py + r() * h, az = pz + (r() - 0.5) * w;
                    float out = (2f + 3f * r()) * speed, angle = (float) (r() * Math.PI * 2);
                    int k = add(SHARD, ax, ay, az, (float) Math.cos(angle) * out, (1.5f + 3f * r()) * speed, (float) Math.sin(angle) * out,
                            0.07f + 0.09f * r(), (1.6f + 0.8f * r()) / speed, mix(p.colorA, p.colorB, r()) | 0xFF000000);
                    gravity[k] = 9.8f; drag[k] = 0.4f; spin[k] = (r() - 0.5f) * 14f; floorY[k] = (float) py;
                }
            }
            case DUST -> {
                int count = Math.round(26 * amount);
                for (int i = 0; i < count; i++) {
                    float angle = (float) (r() * Math.PI * 2), out = (0.7f + 0.9f * r()) * speed;
                    int k = add(SMOKE, px + (r() - 0.5) * w, py + 0.1 + r() * h * 0.4, pz + (r() - 0.5) * w,
                            (float) Math.cos(angle) * out, 0.25f * r() * speed, (float) Math.sin(angle) * out,
                            0.28f + 0.22f * r(), (1.2f + 0.6f * r()) / speed, (mix(0x8A8580, p.colorA, 0.25f) & 0xFFFFFF) | 0x8C000000);
                    drag[k] = 2.2f; grow[k] = 0.9f;
                }
            }
            case LIGHTNING -> {
                double top = py + 14, bx = px + (r() - 0.5) * 3, bz = pz + (r() - 0.5) * 3;
                double cx = bx, cy = top, cz = bz;
                int segments = 12;
                for (int s = 1; s <= segments; s++) {
                    double t = s / (double) segments;
                    double nx = bx + (px - bx) * t + (s < segments ? (r() - 0.5) * 1.2 : 0), ny = top + (py + h * 0.6 - top) * t,
                            nz = bz + (pz - bz) * t + (s < segments ? (r() - 0.5) * 1.2 : 0);
                    int k = add(BOLT, cx, cy, cz, 0, 0, 0, 0.09f, 0.4f, p.colorA | 0xFF000000);
                    ex[k] = (float) (nx - cx); ey[k] = (float) (ny - cy); ez[k] = (float) (nz - cz);
                    cx = nx; cy = ny; cz = nz;
                }
                // Forks branch off the main channel and fizzle out.
                for (int fork = 0; fork < 3; fork++) {
                    double fx = bx + (px - bx) * (0.25 + 0.2 * fork), fy = top + (py + h * 0.6 - top) * (0.25 + 0.2 * fork), fz = bz + (pz - bz) * (0.25 + 0.2 * fork);
                    double dirX = (r() - 0.5) * 2.4, dirZ = (r() - 0.5) * 2.4;
                    for (int s2 = 0; s2 < 4; s2++) {
                        double nx = fx + dirX * 0.6 + (r() - 0.5) * 0.5, ny = fy - 0.9 - r() * 0.6, nz = fz + dirZ * 0.6 + (r() - 0.5) * 0.5;
                        int k = add(BOLT, fx, fy, fz, 0, 0, 0, 0.05f, 0.3f, p.colorA | 0xC0000000);
                        ex[k] = (float) (nx - fx); ey[k] = (float) (ny - fy); ez[k] = (float) (nz - fz);
                        fx = nx; fy = ny; fz = nz;
                    }
                }
                add(DOT, px, py + h * 0.6, pz, 0, 0, 0, 2.6f, 0.28f, 0xFFFFFFFF);
                for (int i = 0; i < Math.round(30 * amount); i++) {
                    float angle = (float) (r() * Math.PI * 2), out = 2f + 4f * r();
                    int k = add(SPARK, px, py + h * 0.5, pz, (float) Math.cos(angle) * out, 2f + 3f * r(), (float) Math.sin(angle) * out,
                            0.035f, 0.5f + 0.4f * r(), p.colorB | 0xFF000000);
                    gravity[k] = 8f; floorY[k] = (float) py; cooling[k] = true;
                }
            }
            case SHOCKWAVE -> {
                for (int ring = 0; ring < 2; ring++) {
                    int k = add(RING, px, py + 0.05, pz, 0, 0, 0, 0.3f, (0.8f + ring * 0.25f) / speed, (ring == 0 ? p.colorA : p.colorB) | 0xE6000000);
                    flat[k] = true; grow[k] = (3.4f + ring) * speed * amount; age[k] = -ring * 0.12f;
                    ground[k] = nextGround;
                }
            }
            case TOTEM_RINGS -> {
                for (int ring = 0; ring < 4; ring++) {
                    int k = add(RING, px, py + 0.1, pz, 0, h * 1.1f * speed, 0, w * 0.9f + 0.35f, 1.0f / speed, (ring % 2 == 0 ? p.colorA : p.colorB) | 0xE6000000);
                    flat[k] = true; age[k] = -ring * 0.18f / speed; grow[k] = 0.3f;
                }
            }
            case CONFETTI -> {
                int count = Math.round(90 * amount);
                for (int i = 0; i < count; i++) {
                    float angle = (float) (r() * Math.PI * 2), out = (0.6f + 1.8f * r()) * speed;
                    int hue = hsv(r(), 0.75f, 1f);
                    int k = add(SHARD, px, py + h * 0.8, pz, (float) Math.cos(angle) * out, (3f + 2.5f * r()) * speed, (float) Math.sin(angle) * out,
                            0.05f + 0.04f * r(), 2.4f / speed, mix(hue, r() < 0.5f ? p.colorA : p.colorB, 0.35f) | 0xFF000000);
                    gravity[k] = 5f; drag[k] = 1.3f; spin[k] = (r() - 0.5f) * 20f; floorY[k] = (float) py; thin[k] = true;
                }
            }
        }
    }

    /**
     * A blow landing: a flash and sparks at the point of contact (thrown away from the attacker), short arcs and
     * ripples spreading along the ground under the target. (dirX, dirZ) points toward the attacker.
     */
    void impact(ImpactSettings s, double px, double pz, GroundPatch patch, double groundY, boolean visible, float w, double hx, double hy, double hz, float dirX, float dirZ) {
        float power = s.strength;
        int color = s.color;
        if (visible) {
            onTop[add(DOT, hx, hy, hz, 0, 0, 0, 0.1f + 0.1f * power, 0.08f, 0xFFFFFFFF)] = true;
            onTop[add(DOT, hx, hy, hz, 0, 0, 0, 0.36f + 0.26f * power, 0.16f, color | 0x90000000)] = true;
            int ring = add(RING, hx, hy, hz, 0, 0, 0, 0.1f, 0.22f, color | 0xC0000000);
            grow[ring] = 3.6f * power;
            onTop[ring] = true;
        }
        if (s.sparks) {
            int count = Math.round(20 * power);
            for (int i = 0; i < count; i++) {
                float angle = (float) (r() * Math.PI * 2), out = (5f + 9f * r()) * power, lift = -0.5f + 1.6f * r();
                float vx = (float) Math.cos(angle) - dirX * 1.3f, vz = (float) Math.sin(angle) - dirZ * 1.3f;
                int k = add(SPARK, hx, hy, hz, vx * out, lift * out * 0.5f, vz * out, 0.02f + 0.02f * r(), 0.14f + 0.26f * r(), color | 0xFF000000);
                gravity[k] = 9f; drag[k] = 2.6f; floorY[k] = (float) groundY; cooling[k] = true;
            }
        }
        if (s.arcs) {
            int arcs = 3 + Math.round(2 * power);
            for (int a = 0; a < arcs; a++) {
                double cx = hx, cy = hy, cz = hz;
                double dx = (r() - 0.5) * 2.0 - dirX, dy = (r() - 0.5) * 1.2, dz = (r() - 0.5) * 2.0 - dirZ;
                double length = Math.max(0.2, Math.sqrt(dx * dx + dy * dy + dz * dz));
                int segments = 4 + (int) (r() * 3);
                float step = (0.2f + 0.18f * r()) * Math.min(1.4f, power);
                for (int i = 0; i < segments && visible; i++) {
                    double nx = cx + dx / length * step + (r() - 0.5) * 0.14, ny = cy + dy / length * step + (r() - 0.5) * 0.14, nz = cz + dz / length * step + (r() - 0.5) * 0.14;
                    int k = add(BOLT, cx, cy, cz, 0, 0, 0, 0.018f, 0.1f + 0.08f * r(), color | 0xFF000000);
                    ex[k] = (float) (nx - cx); ey[k] = (float) (ny - cy); ez[k] = (float) (nz - cz);
                    onTop[k] = true;
                    cx = nx; cy = ny; cz = nz;
                }
            }
        }
        // No ground close below (a jump, a knock-up): no ripple, rather than a disc floating through people.
        if (s.groundRipple && patch != null) {
            for (int wave = 0; wave < 3; wave++) {
                int k = add(RING, px, groundY, pz, 0, 0, 0, Math.max(GROUND_RING_START, w * 0.5f), 0.46f + wave * 0.08f, color | (wave == 0 ? 0xB0000000 : 0x70000000));
                flat[k] = true; grow[k] = (5.5f + wave * 0.5f) * Math.min(1.5f, power); age[k] = -wave * 0.07f;
                ground[k] = patch;
            }
        }
    }

    public void update(float dt) {
        if (!pending) return;
        pending = false;
        for (int e = 0; e < EMITTERS; e++) {
            if (emitLeft[e] <= 0f) continue;
            emitLeft[e] -= dt;
            if (emitLeft[e] > 0f) pending = true;
            KillPreset p = emitPreset[e];
            float rate = (emitEffect[e] == DeathEffect.SOUL_WISPS ? 38f : emitEffect[e] == DeathEffect.EMBERS ? 95f : 120f) * p.amount * p.speed;
            emitCarry[e] += rate * dt;
            while (emitCarry[e] >= 1f) {
                emitCarry[e] -= 1f;
                emit(e, p);
            }
            if (emitLeft[e] <= 0f) emitPreset[e] = null;
        }
        for (int i = 0; i < capacity; i++) {
            if (age[i] >= life[i]) continue;
            age[i] += dt;
            if (age[i] >= life[i]) {
                ground[i] = null;
                continue;
            }
            pending = true;
            if (age[i] < 0f) continue;
            float damping = (float) Math.exp(-drag[i] * dt);
            vx[i] *= damping; vy[i] = vy[i] * damping - gravity[i] * dt; vz[i] *= damping;
            x[i] += vx[i] * dt; y[i] += vy[i] * dt; z[i] += vz[i] * dt;
            if (gravity[i] > 0f && y[i] < floorY[i] + 0.02) {
                // Shards and confetti settle on the ground with a small bounce.
                y[i] = floorY[i] + 0.02;
                vy[i] = Math.abs(vy[i]) * 0.3f;
                vx[i] *= 0.6f; vz[i] *= 0.6f;
            }
            size[i] = Math.max(0f, size[i] + grow[i] * dt);
        }
    }

    private void emit(int e, KillPreset p) {
        float w = emitW[e], h = emitH[e];
        double ax = emitX[e] + (r() - 0.5) * w, ay = emitY[e] + r() * h, az = emitZ[e] + (r() - 0.5) * w;
        switch (emitEffect[e]) {
            case SOUL_WISPS -> {
                float angle = (float) (r() * Math.PI * 2);
                int k = add(WISP, ax, ay, az, (float) Math.cos(angle) * 0.25f, (0.7f + 0.8f * r()) * p.speed, (float) Math.sin(angle) * 0.25f,
                        0.12f + 0.1f * r(), (1.5f + 0.8f * r()) / p.speed, mix(p.colorA, p.colorB, r()) | 0xD0000000);
                drag[k] = 0.5f; gravity[k] = -0.25f;
            }
            case EMBERS -> {
                int k = add(SPARK, ax, ay, az, (r() - 0.5f) * 0.5f, (0.4f + 0.8f * r()) * p.speed, (r() - 0.5f) * 0.5f,
                        0.03f + 0.03f * r(), (1f + 0.8f * r()) / p.speed, mix(p.colorA, p.colorB, r()) | 0xFF000000);
                gravity[k] = -0.6f; drag[k] = 0.9f; cooling[k] = true;
            }
            case GLITCH -> {
                int pick = (int) (r() * 3);
                int c = pick == 0 ? p.colorA : pick == 1 ? p.colorB : 0xFFFFFF;
                add(SQUARE, ax, ay, az, 0, 0, 0, 0.05f + 0.22f * r() * r(), 0.07f + 0.13f * r(), c | 0xFF000000);
            }
            default -> {}
        }
    }

    private int add(int kind, double px, double py, double pz, float velX, float velY, float velZ, float s, float l, int argb) {
        pending = true;
        int i = next;
        next = (next + 1) % capacity;
        shape[i] = kind; x[i] = px; y[i] = py; z[i] = pz; vx[i] = velX; vy[i] = velY; vz[i] = velZ;
        ex[i] = ey[i] = ez[i] = 0f; age[i] = 0f; life[i] = l; size[i] = s; grow[i] = 0f; gravity[i] = 0f; drag[i] = 0f;
        spin[i] = 0f; floorY[i] = -1e9f; color[i] = argb; flat[i] = false; cooling[i] = false; thin[i] = false;
        onTop[i] = false; ground[i] = null;
        // A random tumble axis for solid pieces.
        float axX = r() - 0.5f, axY = r() - 0.5f, axZ = r() - 0.5f, len = (float) Math.sqrt(axX * axX + axY * axY + axZ * axZ) + 1e-4f;
        axisX[i] = axX / len; axisY[i] = axY / len; axisZ[i] = axZ / len;
        return i;
    }

    /** Opacity over the particle's life: quick fade-in, fade-out over the last half (glitch squares flicker). */
    public float alpha(int i) {
        if (age[i] < 0f || age[i] >= life[i]) return 0f;
        float t = age[i] / life[i];
        if (shape[i] == SQUARE) return random.nextFloat() < 0.75f ? 1f : 0f;
        float in = Math.min(1f, age[i] / 0.06f);
        return in * (t < 0.5f ? 1f : 1f - (t - 0.5f) / 0.5f);
    }

    private float r() { return random.nextFloat(); }

    static int hsv(float h, float sat, float v) {
        float f = (h - (float) Math.floor(h)) * 6f;
        int sector = (int) f;
        float frac = f - sector, p = v * (1 - sat), q = v * (1 - sat * frac), t = v * (1 - sat * (1 - frac));
        float r, g, b;
        switch (sector) {
            case 0 -> { r = v; g = t; b = p; }
            case 1 -> { r = q; g = v; b = p; }
            case 2 -> { r = p; g = v; b = t; }
            case 3 -> { r = p; g = q; b = v; }
            case 4 -> { r = t; g = p; b = v; }
            default -> { r = v; g = p; b = q; }
        }
        return Math.round(r * 255) << 16 | Math.round(g * 255) << 8 | Math.round(b * 255);
    }

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return r << 16 | g << 8 | bl;
    }

    // Accessors for renderers.
    public int capacity() { return capacity; }
    public double x(int i) { return x[i]; }
    public double y(int i) { return y[i]; }
    public double z(int i) { return z[i]; }
    public float size(int i) { return size[i]; }
    public int color(int i) { return color[i]; }
    public int shape(int i) { return shape[i]; }
    public boolean flat(int i) { return flat[i]; }
    boolean onTop(int i) { return onTop[i]; }
    GroundPatch ground(int i) { return ground[i]; }
    public float spinAngle(int i) { return spin[i] * Math.max(0f, age[i]); }
    public float lifeRatio(int i) { return life[i] <= 0f ? 1f : Math.clamp(age[i] / life[i], 0f, 1f); }
    public boolean cooling(int i) { return cooling[i]; }
    public boolean thin(int i) { return thin[i]; }
    public float vx(int i) { return vx[i]; }
    public float vy(int i) { return vy[i]; }
    public float vz(int i) { return vz[i]; }
    public float axisX(int i) { return axisX[i]; }
    public float axisY(int i) { return axisY[i]; }
    public float axisZ(int i) { return axisZ[i]; }

    /** Hot sparks cool from white through yellow and orange to a dull red as they age. */
    public static int cooled(int rgb, float t) {
        int hot = t < 0.25f ? mix(0xFFFFFF, 0xFFE08A, t / 0.25f) : t < 0.6f ? mix(0xFFE08A, 0xFF8A2A, (t - 0.25f) / 0.35f) : mix(0xFF8A2A, 0x8A1C0A, (t - 0.6f) / 0.4f);
        return mix(hot, rgb, 0.35f);
    }
    public float endX(int i) { return ex[i]; }
    public float endY(int i) { return ey[i]; }
    public float endZ(int i) { return ez[i]; }
}
