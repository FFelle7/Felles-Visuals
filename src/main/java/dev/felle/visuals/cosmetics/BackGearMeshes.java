package dev.felle.visuals.cosmetics;

/**
 * The shapes of the back gear: low-poly, faceted pieces built from flat quads.
 *
 * <p>Shields are centred on (0, 0), weapons on the middle of their length with y running hilt to tip. z runs away from
 * the wearer's back, and nothing reaches below z = 0, the face that rests against it. Sizes are in blocks.
 *
 * <p>The solid mesh is one draw through the cosmetic surface shader (the material kind travels in the style slot and
 * the light's strength in the vertex shade; uv.x runs along a part so light can travel down it). {@link #light} adds
 * the soft glow in a second, additive draw.
 */
final class BackGearMeshes {
    /** Material kinds of cosmetic_surface.fsh's gear(). */
    private static final int METAL = 0, GLOW = 1, CRYSTAL = 2, VOID = 3;

    // ---- tuning: overall glow ----
    /** Strength of the additive halo round emissive edges. */
    static float haloAlpha = 0.42f;
    /** Halo half width in blocks. */
    static final float HALO_WIDTH = 0.030f;

    // ---- tuning: shields ----
    static final float SINGULARITY_RADIUS = 0.230f, ACCRETION_RX = 0.345f, ACCRETION_RY = 0.105f, ACCRETION_TILT = -0.24f;
    /** The accretion band's orbits: inner edge, outer edge (0..1 across the band), brightness, whiteness. */
    static final float[][] ACCRETION_LANES = {{0.00f, 0.34f, 1.00f, 0.45f}, {0.44f, 0.76f, 0.82f, 0.10f}, {0.86f, 1.00f, 0.55f, 0.00f}};
    static final float ECLIPSE_RADIUS = 0.240f, ECLIPSE_FLARE = 0.065f;
    static final float ORBIT_RADIUS = 0.290f, ORBIT_TILT = 0.24f, ORBIT_PRECESSION = 0.35f;

    // ---- tuning: weapons ----
    static final float GREATSWORD_WIDTH = 0.074f, KATANA_WIDTH = 0.038f, KATANA_CURVE = 0.085f;
    /** Claymore half widths at (position along the blade, width): a stepped crystal edge. */
    static final float[][] CLAYMORE_PROFILE = {
        {0.00f, 0.055f}, {0.11f, 0.092f}, {0.19f, 0.062f}, {0.35f, 0.094f}, {0.43f, 0.064f},
        {0.60f, 0.084f}, {0.68f, 0.056f}, {0.85f, 0.058f}, {1.00f, 0.000f}};

    private BackGearMeshes() {}

    static void solid(BackGear gear, SurfaceWriter w, int metal, int glow, float time) {
        switch (gear) {
            case SINGULARITY_SHIELD -> singularity(w, metal, glow, time);
            case ECLIPSE_SHIELD -> eclipse(w, metal, glow, time);
            case FROST_SHIELD -> frost(w, metal, glow);
            case ORBITAL_SHIELD -> orbital(w, metal, glow, time);
            case VORTEX_GREATSWORD -> greatsword(w, metal, glow);
            case CELESTIAL_KATANA -> katana(w, metal, glow);
            case CRYSTAL_CLAYMORE -> claymore(w, metal, glow);
        }
    }

    static void light(BackGear gear, FxWriter fx, int glow, float time) {
        switch (gear) {
            case SINGULARITY_SHIELD -> {
                halo(fx, circle(0.137f, 16, 0.066f), true, HALO_WIDTH * 0.8f, glow, haloAlpha);
                halo(fx, accretion(24, 1f), true, HALO_WIDTH, glow, haloAlpha * 0.6f);
            }
            case ECLIPSE_SHIELD -> halo(fx, circle(ECLIPSE_RADIUS + 0.012f, 20, 0.050f), true,
                HALO_WIDTH * 1.5f, glow, haloAlpha * (1.15f + 0.15f * (float) Math.sin(time * 1.3f)));
            case FROST_SHIELD -> {
                halo(fx, raised(FROST_OUTLINE, 0.030f), true, HALO_WIDTH * 0.7f, glow, haloAlpha * 0.7f);
                twinkle(fx, Vec.of(0f, -0.02f, 0.135f), glow, time, 1);
                twinkle(fx, Vec.of(-0.31f, -0.33f, 0.03f), glow, time, 2);
                twinkle(fx, Vec.of(0.31f, -0.33f, 0.03f), glow, time, 3);
            }
            case ORBITAL_SHIELD -> halo(fx, orbit(32, time), true, HALO_WIDTH * 0.7f, glow, haloAlpha * 0.7f);
            case VORTEX_GREATSWORD -> {
                halo(fx, new float[][] {{0f, -0.22f, 0.05f}, {0f, 0.50f, 0.05f}}, false, HALO_WIDTH, glow,
                    haloAlpha * (0.8f + 0.2f * (float) Math.sin(time * 2.2f)));
                fx.sprite(Vec.of(0f, -0.50f, 0.05f), 0.085f, 1f, FxWriter.SPIRAL, 7, glow, haloAlpha * 1.6f);
            }
            case CELESTIAL_KATANA -> halo(fx, katanaLine(1f, 8, 0.014f), false, HALO_WIDTH * 0.6f, glow, haloAlpha * 0.9f);
            case CRYSTAL_CLAYMORE -> {
                halo(fx, new float[][] {{0f, -0.20f, 0.05f}, {0f, 0.44f, 0.05f}}, false, HALO_WIDTH, glow, haloAlpha * 0.7f);
                twinkle(fx, Vec.of(0f, -0.235f, 0.075f), glow, time, 4);
                twinkle(fx, Vec.of(0f, 0.62f, 0.03f), glow, time, 5);
            }
        }
    }

    // ------------------------------------------------------------------ shields

    /** A void core in a bevelled disc, a photon ring round it and a tilted accretion band crossing in front. */
    private static void singularity(SurfaceWriter w, int metal, int glow, float time) {
        float r = SINGULARITY_RADIUS;
        float[][] back = circle(r, 12, 0f), edge = circle(r, 12, 0.026f), lip = circle(r - 0.030f, 12, 0.048f);
        cap(w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.55f)), back, Vec.of(0, 0, 0), 0.6f);
        band(w.material(METAL, SurfaceWriter.GEAR, metal), back, edge, 0.55f);
        band(w, edge, lip, 1f);
        float[][] core = circle(0.132f, 12, 0.056f);
        band(w.material(VOID, SurfaceWriter.GEAR, shadeOf(metal, 0.30f)), lip, core, 1f);
        cap(w, core, Vec.of(0, 0, 0.062f), 1f);
        band(w.material(GLOW, SurfaceWriter.GEAR, glow), circle(0.130f, 24, 0.063f), circle(0.146f, 24, 0.063f), 1f);
        // Three orbits of gas with dark lanes between them; the side turning toward the viewer burns brighter (Doppler).
        for (float[] lane : ACCRETION_LANES) {
            float[][] inner = accretion(24, lane[0]), outer = accretion(24, lane[1]);
            for (int i = 0; i < 24; i++) {
                int j = (i + 1) % 24;
                float angle = (float) (Math.PI * 2 * i / 24);
                float doppler = 0.62f + 0.38f * Math.max(0f, -(float) Math.cos(angle)) + 0.10f * (float) Math.sin(angle * 3f - time * 2f);
                w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, lane[3]));
                float u0 = i / 4f, u1 = (i + 1) / 4f;
                w.quad(inner[i], outer[i], outer[j], inner[j], new float[] {u0, -1, u0, 1, u1, 1, u1, -1},
                    Math.min(1f, lane[2] * doppler));
            }
        }
    }

    /** The accretion band's inner (t = 0) or outer (t = 1) rim; its lower half bulges out past the disc. */
    private static float[][] accretion(int segments, float t) {
        float rx = 0.215f + (ACCRETION_RX - 0.215f) * t, ry = 0.042f + (ACCRETION_RY - 0.042f) * t;
        float cos = (float) Math.cos(ACCRETION_TILT), sin = (float) Math.sin(ACCRETION_TILT);
        float[][] out = new float[segments][];
        for (int i = 0; i < segments; i++) {
            float a = (float) (Math.PI * 2 * i / segments);
            float x = (float) Math.cos(a) * rx, y = (float) Math.sin(a) * ry;
            out[i] = Vec.of(x * cos - y * sin, x * sin + y * cos, 0.054f + 0.040f * (float) Math.sin(a));
        }
        return out;
    }

    /** A heavy dark bevelled disc with a crisp corona edge, short flames round it and a crescent across the face. */
    private static void eclipse(SurfaceWriter w, int metal, int glow, float time) {
        float r = ECLIPSE_RADIUS;
        float[][] back = circle(r, 16, 0f), edge = circle(r, 16, 0.042f), step = circle(r - 0.052f, 16, 0.074f),
            face = circle(0.105f, 16, 0.082f);
        cap(w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.45f)), back, Vec.of(0, 0, 0), 0.5f);
        band(w.material(METAL, SurfaceWriter.GEAR, metal), back, edge, 0.4f);
        band(w, edge, step, 0.95f);
        band(w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.65f)), step, face, 0.8f);
        band(w.material(VOID, SurfaceWriter.GEAR, shadeOf(metal, 0.35f)), face, circle(0.060f, 16, 0.088f), 1f);
        cap(w, circle(0.060f, 16, 0.088f), Vec.of(0, 0, 0.090f), 1f);
        band(w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, 0.45f)), circle(r - 0.004f, 32, 0.047f),
            circle(r + 0.020f, 32, 0.043f), 1f);
        w.material(GLOW, SurfaceWriter.GEAR, glow);
        for (int i = 0; i < 12; i++) {
            float a = (float) (Math.PI * 2 * i / 12) + 0.13f;
            float reach = r + 0.014f + ECLIPSE_FLARE * (0.35f + 0.65f * FxWriter.hash(i, 3, 11))
                * (0.80f + 0.20f * (float) Math.sin(time * 1.1f + i * 1.7f));
            float[] tip = polar(reach, a + 0.10f * (FxWriter.hash(i, 5, 2) - 0.5f), 0.030f);
            w.triangle(polar(r + 0.012f, a - 0.13f, 0.038f), tip, polar(r + 0.012f, a + 0.13f, 0.038f),
                new float[] {0, -1, 1, 0, 0, 1}, 0.70f);
        }
        // The crescent: a tapering arc of the corona seen across the lower face (y grows downward).
        w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, 0.2f));
        for (int i = 0; i < 12; i++) {
            float t0 = i / 12f, t1 = (i + 1) / 12f;
            float a0 = 0.45f + 2.25f * t0, a1 = 0.45f + 2.25f * t1;
            float w0 = 0.016f * (float) Math.sin(Math.PI * t0), w1 = 0.016f * (float) Math.sin(Math.PI * t1);
            w.quad(polar(0.150f - w0, a0, 0.086f), polar(0.150f + w0, a0, 0.086f), polar(0.150f + w1, a1, 0.086f),
                polar(0.150f - w1, a1, 0.086f), new float[] {t0, -1, t0, 1, t1, 1, t1, -1}, 0.85f);
        }
    }

    /** The frost kite's outline, clockwise from the top point (y grows downward). */
    private static final float[][] FROST_OUTLINE = {
        {0f, -0.31f}, {0.125f, -0.215f}, {0.245f, -0.195f}, {0.205f, 0.020f}, {0.125f, 0.225f}, {0f, 0.41f},
        {-0.125f, 0.225f}, {-0.205f, 0.020f}, {-0.245f, -0.195f}, {-0.125f, -0.215f}};

    /** An angular crystal kite: facets meeting on a raised ridge, a bright rim, a core gem and two shoulder spikes. */
    private static void frost(SurfaceWriter w, int metal, int glow) {
        int n = FROST_OUTLINE.length;
        float[][] back = raised(FROST_OUTLINE, 0f), front = raised(FROST_OUTLINE, 0.026f);
        cap(w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.6f)), back, Vec.of(0, 0.02f, 0), 0.6f);
        band(w, back, front, 0.7f);
        float[][] inner = new float[n][];
        for (int i = 0; i < n; i++) inner[i] = Vec.of(front[i][0] * 0.90f, front[i][1] * 0.90f, 0.032f);
        band(w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, 0.15f)), front, inner, 0.62f);
        float[] top = Vec.of(0f, -0.21f, 0.072f), middle = Vec.of(0f, -0.02f, 0.098f), low = Vec.of(0f, 0.25f, 0.064f);
        for (int i = 0; i < n; i++) {
            float[] a = inner[i], b = inner[(i + 1) % n];
            float mid = (a[1] + b[1]) * 0.5f;
            float[] peak = mid < -0.13f ? top : mid < 0.13f ? middle : low;
            w.material(CRYSTAL, SurfaceWriter.GEAR, i % 2 == 0 ? metal : mix(metal, 0xFFFFFF, 0.28f));
            w.triangle(a, b, peak, new float[] {0, 0, 1, 0, 0.5f, 1}, i % 2 == 0 ? 0.45f : 0.95f);
            // Close the gaps where the ridge point changes from one facet to the next.
            float[] previous = inner[(i + n - 1) % n];
            float before = (previous[1] + a[1]) * 0.5f;
            float[] other = before < -0.13f ? top : before < 0.13f ? middle : low;
            if (other != peak) w.triangle(a, peak, other, new float[] {0, 0, 1, 0, 0.5f, 1}, 0.7f);
        }
        w.material(CRYSTAL, SurfaceWriter.GEAR, mix(metal, glow, 0.5f));
        w.triangle(top, middle, low, new float[] {0, 0, 0.5f, 1, 1, 0}, 0.8f);
        octahedron(w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, 0.3f)), Vec.of(0f, -0.02f, 0.100f), 0.040f, 0.062f, 0.032f, 1f);
        for (int side = -1; side <= 1; side += 2) {
            float[] tip = Vec.of(side * 0.315f, -0.335f, 0.028f);
            float[][] root = {Vec.of(side * 0.150f, -0.205f, 0.012f), Vec.of(side * 0.205f, -0.190f, 0.055f),
                Vec.of(side * 0.240f, -0.130f, 0.012f), Vec.of(side * 0.200f, -0.170f, 0.000f)};
            for (int i = 0; i < 4; i++) {
                w.material(CRYSTAL, SurfaceWriter.GEAR, mix(metal, 0xFFFFFF, i % 2 == 0 ? 0.35f : 0.1f));
                w.triangle(root[i], root[(i + 1) % 4], tip, new float[] {0, 0, 1, 0, 0.5f, 1}, i % 2 == 0 ? 0.9f : 0.5f);
            }
        }
    }

    /** A round emblem shield inside a thin ring that floats and slowly precesses, with three beads orbiting on it. */
    private static void orbital(SurfaceWriter w, int metal, int glow, float time) {
        float[][] back = circle(0.190f, 16, 0f), edge = circle(0.190f, 16, 0.032f), lip = circle(0.156f, 16, 0.054f),
            boss = circle(0.080f, 16, 0.056f), peak = circle(0.064f, 16, 0.068f);
        cap(w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.55f)), back, Vec.of(0, 0, 0), 0.6f);
        band(w.material(METAL, SurfaceWriter.GEAR, metal), back, edge, 0.55f);
        band(w, edge, lip, 1f);
        band(w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.7f)), lip, boss, 0.85f);
        band(w.material(METAL, SurfaceWriter.GEAR, mix(metal, 0xFFFFFF, 0.25f)), boss, peak, 1f);
        cap(w, peak, Vec.of(0, 0, 0.072f), 1f);
        band(w.material(GLOW, SurfaceWriter.GEAR, glow), circle(0.112f, 24, 0.0585f), circle(0.126f, 24, 0.0585f), 0.65f);
        // The emblem: a four-pointed star.
        float[] centre = Vec.of(0, 0, 0.086f);
        float[][] star = {{0f, -0.056f, 0.074f}, {0.013f, -0.013f, 0.076f}, {0.040f, 0f, 0.074f}, {0.013f, 0.013f, 0.076f},
            {0f, 0.056f, 0.074f}, {-0.013f, 0.013f, 0.076f}, {-0.040f, 0f, 0.074f}, {-0.013f, -0.013f, 0.076f}};
        w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, 0.25f));
        for (int i = 0; i < 8; i++) w.triangle(star[i], star[(i + 1) % 8], centre, new float[] {0, 0, 1, 0, 0.5f, 1}, 0.9f);
        ring(w.material(GLOW, SurfaceWriter.GEAR, glow), orbit(32, time), 0.0095f, 0.70f);
        w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, 0.4f));
        for (int i = 0; i < 3; i++)
            octahedron(w, orbitPoint((float) (time * 0.9f + Math.PI * 2 * i / 3), time), 0.024f, 0.024f, 0.022f, 1f);
    }

    private static float[] orbitPoint(float angle, float time) {
        float x = (float) Math.cos(angle) * ORBIT_RADIUS, y = (float) Math.sin(angle) * ORBIT_RADIUS;
        float flat = y * (float) Math.cos(ORBIT_TILT), lift = y * (float) Math.sin(ORBIT_TILT);
        float turn = time * ORBIT_PRECESSION;
        float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
        return Vec.of(x * cos - flat * sin, x * sin + flat * cos, 0.090f + lift);
    }

    private static float[][] orbit(int segments, float time) {
        float[][] out = new float[segments][];
        for (int i = 0; i < segments; i++) out[i] = orbitPoint((float) (Math.PI * 2 * i / segments), time);
        return out;
    }

    // ------------------------------------------------------------------ weapons

    /** A heavy blade with a light travelling down its core, rune studs, a swept guard and a vortex pommel. */
    private static void greatsword(SurfaceWriter w, int metal, int glow) {
        int steel = mix(metal, 0xAAB8D0, 0.35f);
        float[][] profile = {{-0.235f, GREATSWORD_WIDTH * 0.80f}, {-0.15f, GREATSWORD_WIDTH}, {0.06f, GREATSWORD_WIDTH * 0.88f},
            {0.30f, GREATSWORD_WIDTH}, {0.47f, GREATSWORD_WIDTH * 0.92f}, {0.625f, 0f}};
        blade(w, METAL, steel, shadeOf(steel, 0.72f), profile, 0.022f);
        w.material(GLOW, SurfaceWriter.GEAR, glow);
        strip(w, 0f, -0.22f, 0f, 0.50f, 0.0085f, 0.047f, 0.95f);
        for (int i = 0; i < 5; i++) {
            float y = -0.13f + i * 0.125f;
            for (int side = -1; side <= 1; side += 2)
                diamond(w, side * 0.029f, y + (side > 0 ? 0.035f : 0f), 0.010f, 0.020f, 0.0455f, 0.62f);
        }
        box(w.material(METAL, SurfaceWriter.GEAR, metal), -0.130f, -0.280f, 0.004f, 0.130f, -0.232f, 0.058f);
        for (int side = -1; side <= 1; side += 2) {
            float[] tip = Vec.of(side * 0.185f, -0.175f, 0.028f);
            float[][] root = {Vec.of(side * 0.125f, -0.280f, 0.006f), Vec.of(side * 0.125f, -0.280f, 0.056f),
                Vec.of(side * 0.095f, -0.232f, 0.056f), Vec.of(side * 0.095f, -0.232f, 0.006f)};
            for (int i = 0; i < 4; i++) w.triangle(root[i], root[(i + 1) % 4], tip, new float[] {0, 0, 1, 0, 0.5f, 1}, 0.9f);
        }
        octahedron(w.material(GLOW, SurfaceWriter.GEAR, glow), Vec.of(0f, -0.256f, 0.064f), 0.028f, 0.028f, 0.012f, 1f);
        box(w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.55f)), -0.022f, -0.460f, 0.008f, 0.022f, -0.280f, 0.050f);
        w.material(METAL, SurfaceWriter.GEAR, mix(metal, 0xFFFFFF, 0.2f));
        for (int i = 0; i < 3; i++) box(w, -0.027f, -0.440f + i * 0.058f, 0.004f, 0.027f, -0.424f + i * 0.058f, 0.054f);
        octahedron(w.material(GLOW, SurfaceWriter.GEAR, glow), Vec.of(0f, -0.500f, 0.030f), 0.044f, 0.050f, 0.030f, 0.9f);
    }

    /** The katana's centre line: {@code s} 0 at the guard, 1 at the tip, curving toward the back of the blade. */
    private static float katanaX(float s) { return -KATANA_CURVE * s * s; }

    private static float katanaY(float s) { return -0.215f + 0.885f * s; }

    private static float[][] katanaLine(float upTo, int points, float offset) {
        float[][] out = new float[points + 1][];
        for (int i = 0; i <= points; i++) {
            float s = upTo * i / points;
            out[i] = Vec.of(katanaX(s) + offset * (1f - 0.8f * s * s * s), katanaY(s), 0.030f);
        }
        return out;
    }

    /** A slim curved blade: pale steel, a dark spine and a burning cutting edge, round guard, wrapped grip. */
    private static void katana(SurfaceWriter w, int metal, int glow) {
        int steel = mix(metal, 0xEEF2FC, 0.78f);
        int segments = 12;
        for (int i = 0; i < segments; i++) {
            float s0 = i / (float) segments, s1 = (i + 1) / (float) segments;
            float w0 = KATANA_WIDTH * (s0 > 0.9f ? (1f - s0) / 0.1f : 1f - 0.18f * s0);
            float w1 = KATANA_WIDTH * (s1 > 0.9f ? (1f - s1) / 0.1f : 1f - 0.18f * s1);
            float x0 = katanaX(s0), x1 = katanaX(s1), y0 = katanaY(s0), y1 = katanaY(s1);
            float[] spine0 = Vec.of(x0 - w0, y0, 0.020f), spine1 = Vec.of(x1 - w1, y1, 0.020f);
            float[] ridge0 = Vec.of(x0 - w0 * 0.25f, y0, 0.036f), ridge1 = Vec.of(x1 - w1 * 0.25f, y1, 0.036f);
            float[] hamon0 = Vec.of(x0 + w0 * 0.38f, y0, 0.030f), hamon1 = Vec.of(x1 + w1 * 0.38f, y1, 0.030f);
            float[] edge0 = Vec.of(x0 + w0, y0, 0.020f), edge1 = Vec.of(x1 + w1, y1, 0.020f);
            float[] back0 = Vec.of(x0, y0, 0.006f), back1 = Vec.of(x1, y1, 0.006f);
            float[] uv = {s0, -1, s0, 1, s1, 1, s1, -1};
            w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.9f)).quad(spine0, ridge0, ridge1, spine1, uv, 0.7f);
            w.material(GLOW, SurfaceWriter.GEAR, steel).quad(ridge0, hamon0, hamon1, ridge1, uv, 0.46f);
            w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, 0.2f)).quad(hamon0, edge0, edge1, hamon1, uv, 0.98f);
            w.material(METAL, SurfaceWriter.GEAR, shadeOf(steel, 0.6f));
            w.quad(spine0, back0, back1, spine1, uv, 0.7f);
            w.quad(back0, edge0, edge1, back1, uv, 0.7f);
        }
        box(w.material(METAL, SurfaceWriter.GEAR, 0xC9A45A), -0.030f, -0.232f, 0.008f, 0.034f, -0.205f, 0.038f);
        float[][] guardBack = shifted(circle(0.062f, 8, 0.004f), 0f, -0.242f), guardFront = shifted(circle(0.062f, 8, 0.048f), 0f, -0.242f);
        band(w.material(METAL, SurfaceWriter.GEAR, mix(metal, glow, 0.30f)), guardBack, guardFront, 0.6f);
        cap(w, guardBack, Vec.of(0, -0.242f, 0.004f), 0.6f);
        cap(w, guardFront, Vec.of(0, -0.242f, 0.048f), 1f);
        box(w.material(METAL, SurfaceWriter.GEAR, metal), -0.021f, -0.480f, 0.008f, 0.023f, -0.252f, 0.046f);
        w.material(GLOW, SurfaceWriter.GEAR, glow);
        for (int i = 0; i < 4; i++) diamond(w, 0.001f, -0.448f + i * 0.053f, 0.015f, 0.021f, 0.0475f, 0.50f);
        box(w.material(METAL, SurfaceWriter.GEAR, 0xC9A45A), -0.025f, -0.505f, 0.005f, 0.027f, -0.478f, 0.049f);
    }

    /** A broad crystal blade with a stepped edge, facets in two tones, a winged shard guard and a gem pommel. */
    private static void claymore(SurfaceWriter w, int metal, int glow) {
        float[][] profile = new float[CLAYMORE_PROFILE.length][];
        for (int i = 0; i < profile.length; i++)
            profile[i] = new float[] {-0.215f + CLAYMORE_PROFILE[i][0] * 0.875f, CLAYMORE_PROFILE[i][1]};
        blade(w, CRYSTAL, metal, mix(metal, 0xFFFFFF, 0.34f), profile, 0.024f);
        w.material(GLOW, SurfaceWriter.GEAR, mix(glow, 0xFFFFFF, 0.2f));
        strip(w, 0f, -0.21f, 0f, 0.44f, 0.0075f, 0.0505f, 0.85f);
        for (int side = -1; side <= 1; side += 2) {
            float[] tip = Vec.of(side * 0.200f, -0.330f, 0.030f);
            float[][] root = {Vec.of(side * 0.010f, -0.262f, 0.004f), Vec.of(side * 0.035f, -0.235f, 0.066f),
                Vec.of(side * 0.075f, -0.200f, 0.022f), Vec.of(side * 0.030f, -0.205f, 0.002f)};
            for (int i = 0; i < 4; i++) {
                w.material(CRYSTAL, SurfaceWriter.GEAR, mix(metal, 0xFFFFFF, i % 2 == 0 ? 0.40f : 0.12f));
                w.triangle(root[i], root[(i + 1) % 4], tip, new float[] {0, 0, 1, 0, 0.5f, 1}, i % 2 == 0 ? 0.95f : 0.5f);
            }
        }
        octahedron(w.material(GLOW, SurfaceWriter.GEAR, glow), Vec.of(0f, -0.235f, 0.052f), 0.034f, 0.040f, 0.030f, 1f);
        box(w.material(METAL, SurfaceWriter.GEAR, shadeOf(metal, 0.45f)), -0.021f, -0.455f, 0.008f, 0.021f, -0.252f, 0.048f);
        w.material(METAL, SurfaceWriter.GEAR, mix(metal, 0xFFFFFF, 0.3f));
        for (int i = 0; i < 3; i++) box(w, -0.026f, -0.425f + i * 0.060f, 0.004f, 0.026f, -0.411f + i * 0.060f, 0.052f);
        octahedron(w.material(CRYSTAL, SurfaceWriter.GEAR, mix(metal, glow, 0.6f)), Vec.of(0f, -0.500f, 0.030f), 0.040f, 0.058f, 0.028f, 1f);
    }

    // ------------------------------------------------------------------ parts

    /** A blade along y from (y, half width) stations: a ridged front of two tones, a flat back, sharp edges. */
    private static void blade(SurfaceWriter w, int kind, int left, int right, float[][] profile, float thick) {
        for (int i = 0; i + 1 < profile.length; i++) {
            float y0 = profile[i][0], y1 = profile[i + 1][0], w0 = profile[i][1], w1 = profile[i + 1][1];
            float s0 = (float) i / (profile.length - 1), s1 = (float) (i + 1) / (profile.length - 1);
            float[] l0 = Vec.of(-w0, y0, thick), l1 = Vec.of(-w1, y1, thick), r0 = Vec.of(w0, y0, thick), r1 = Vec.of(w1, y1, thick);
            float[] f0 = Vec.of(0, y0, thick * 2), f1 = Vec.of(0, y1, thick * 2), b0 = Vec.of(0, y0, 0), b1 = Vec.of(0, y1, 0);
            float[] uv = {s0, -1, s0, 1, s1, 1, s1, -1};
            float facet = i % 2 == 0 ? 1f : 0.62f;
            w.material(kind, SurfaceWriter.GEAR, left).quad(l0, f0, f1, l1, uv, facet);
            w.material(kind, SurfaceWriter.GEAR, right).quad(f0, r0, r1, f1, uv, 1.62f - facet);
            w.material(METAL, SurfaceWriter.GEAR, shadeOf(left, 0.55f));
            w.quad(l0, b0, b1, l1, uv, 0.7f);
            w.quad(b0, r0, r1, b1, uv, 0.7f);
        }
    }

    private static float[] polar(float radius, float angle, float z) {
        return Vec.of((float) Math.cos(angle) * radius, (float) Math.sin(angle) * radius, z);
    }

    private static float[][] circle(float radius, int sides, float z) {
        float[][] out = new float[sides][];
        for (int i = 0; i < sides; i++) out[i] = polar(radius, (float) (Math.PI * 2 * i / sides - Math.PI / 2), z);
        return out;
    }

    private static float[][] raised(float[][] outline, float z) {
        float[][] out = new float[outline.length][];
        for (int i = 0; i < outline.length; i++) out[i] = Vec.of(outline[i][0], outline[i][1], z);
        return out;
    }

    private static float[][] shifted(float[][] points, float x, float y) {
        for (float[] p : points) { p[0] += x; p[1] += y; }
        return points;
    }

    /** Quads between two closed loops with the same number of points. */
    private static void band(SurfaceWriter w, float[][] a, float[][] b, float shade) {
        int n = a.length;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float u0 = i * 6f / n, u1 = (i + 1) * 6f / n;
            w.quad(a[i], b[i], b[j], a[j], new float[] {u0, -1, u0, 1, u1, 1, u1, -1}, shade);
        }
    }

    /** A fan closing a loop onto a centre point. */
    private static void cap(SurfaceWriter w, float[][] loop, float[] centre, float shade) {
        int n = loop.length;
        for (int i = 0; i < n; i++) w.triangle(centre, loop[i], loop[(i + 1) % n], new float[] {0.5f, 0, 0, 1, 1, 1}, shade);
    }

    /** A closed loop of square-section wire. */
    private static void ring(SurfaceWriter w, float[][] loop, float half, float shade) {
        int n = loop.length;
        float[][][] section = new float[n][][];
        for (int i = 0; i < n; i++) {
            float[] p = loop[i], tangent = Vec.normalize(Vec.sub(loop[(i + 1) % n], loop[(i + n - 1) % n]));
            float[] side = Vec.normalize(Vec.cross(tangent, Vec.of(0, 0, 1))), up = Vec.normalize(Vec.cross(side, tangent));
            section[i] = new float[][] {Vec.addScaled(p, side, half), Vec.addScaled(p, up, half),
                Vec.addScaled(p, side, -half), Vec.addScaled(p, up, -half)};
        }
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float u0 = i * 6f / n, u1 = (i + 1) * 6f / n;
            for (int f = 0; f < 4; f++) {
                int g = (f + 1) % 4;
                w.quad(section[i][f], section[j][f], section[j][g], section[i][g], new float[] {u0, -1, u1, -1, u1, 1, u0, 1}, shade);
            }
        }
    }

    private static void octahedron(SurfaceWriter w, float[] c, float rx, float ry, float rz, float shade) {
        float[][] around = {Vec.of(c[0], c[1] - ry, c[2]), Vec.of(c[0] + rx, c[1], c[2]),
            Vec.of(c[0], c[1] + ry, c[2]), Vec.of(c[0] - rx, c[1], c[2])};
        float[] front = Vec.of(c[0], c[1], c[2] + rz), back = Vec.of(c[0], c[1], c[2] - rz);
        for (int i = 0; i < 4; i++) {
            float[] a = around[i], b = around[(i + 1) % 4];
            float facet = i % 2 == 0 ? shade : shade * 0.72f;
            w.triangle(a, b, front, new float[] {0, 0, 1, 0, 0.5f, 1}, facet);
            w.triangle(b, a, back, new float[] {0, 0, 1, 0, 0.5f, 1}, facet * 0.6f);
        }
    }

    private static void box(SurfaceWriter w, float x0, float y0, float z0, float x1, float y1, float z1) {
        float[] a = {x0, y0, z1}, b = {x1, y0, z1}, c = {x1, y1, z1}, d = {x0, y1, z1};
        float[] e = {x0, y0, z0}, f = {x1, y0, z0}, g = {x1, y1, z0}, h = {x0, y1, z0};
        float[] uv = {0, 0, 1, 0, 1, 1, 0, 1};
        w.quad(a, b, c, d, uv, 1f);
        w.quad(f, e, h, g, uv, 0.55f);
        w.quad(e, a, d, h, uv, 0.75f);
        w.quad(b, f, g, c, uv, 0.75f);
        w.quad(e, f, b, a, uv, 0.9f);
        w.quad(d, c, g, h, uv, 0.65f);
    }

    /** A flat glowing strip on a face; uv.x runs along it, so light travels down it. */
    private static void strip(SurfaceWriter w, float x0, float y0, float x1, float y1, float half, float z, float shade) {
        int segments = 8;
        for (int i = 0; i < segments; i++) {
            float a = i / (float) segments, b = (i + 1) / (float) segments;
            float xa = x0 + (x1 - x0) * a, ya = y0 + (y1 - y0) * a, xb = x0 + (x1 - x0) * b, yb = y0 + (y1 - y0) * b;
            w.quad(Vec.of(xa - half, ya, z), Vec.of(xa + half, ya, z), Vec.of(xb + half, yb, z), Vec.of(xb - half, yb, z),
                new float[] {a, -1, a, 1, b, 1, b, -1}, shade);
        }
    }

    private static void diamond(SurfaceWriter w, float x, float y, float rx, float ry, float z, float shade) {
        w.quad(Vec.of(x, y - ry, z), Vec.of(x + rx, y, z), Vec.of(x, y + ry, z), Vec.of(x - rx, y, z),
            new float[] {0, 0, 1, 0, 1, 1, 0, 1}, shade);
    }

    private static void halo(FxWriter fx, float[][] points, boolean closed, float width, int rgb, float alpha) {
        float[] toViewer = {0f, 0f, 1f};
        int segments = closed ? points.length : points.length - 1;
        for (int i = 0; i < segments; i++)
            fx.strip(points[i], points[(i + 1) % points.length], width, width, toViewer, FxWriter.LINE, i, rgb, Math.min(1f, alpha));
    }

    private static void twinkle(FxWriter fx, float[] at, int rgb, float time, int seed) {
        float pulse = Math.max(0f, (float) Math.sin(time * 1.7f + seed * 2.3f));
        fx.sprite(at, 0.030f + 0.030f * pulse, 1f, FxWriter.STAR, seed, rgb, 0.25f + 0.65f * pulse * pulse);
    }

    private static int shadeOf(int rgb, float factor) {
        int r = Math.min(255, Math.round((rgb >> 16 & 255) * factor));
        int g = Math.min(255, Math.round((rgb >> 8 & 255) * factor));
        int b = Math.min(255, Math.round((rgb & 255) * factor));
        return r << 16 | g << 8 | b;
    }

    private static int mix(int from, int to, float t) { return dev.felle.visuals.SkyPalette.mix(from, to, t); }
}
