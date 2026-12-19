package dev.felle.visuals.cosmetics;

/**
 * The shapes of the back weapons: low-poly, faceted pieces built from flat quads.
 *
 * <p>Weapons are centred on the middle of their length with y running hilt to tip. z runs away from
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

    // ---- tuning: weapons ----
    static final float GREATSWORD_WIDTH = 0.074f, KATANA_WIDTH = 0.038f, KATANA_CURVE = 0.085f;
    /** Claymore half widths at (position along the blade, width): a stepped crystal edge. */
    static final float[][] CLAYMORE_PROFILE = {
        {0.00f, 0.055f}, {0.11f, 0.092f}, {0.19f, 0.062f}, {0.35f, 0.094f}, {0.43f, 0.064f},
        {0.60f, 0.084f}, {0.68f, 0.056f}, {0.85f, 0.058f}, {1.00f, 0.000f}};

    private BackGearMeshes() {}

    static void solid(BackGear gear, SurfaceWriter w, int metal, int glow) {
        switch (gear) {
            case VORTEX_GREATSWORD -> greatsword(w, metal, glow);
            case CELESTIAL_KATANA -> katana(w, metal, glow);
            case CRYSTAL_CLAYMORE -> claymore(w, metal, glow);
            case VANGUARD_SHIELD -> { } // VanguardShield draws it
        }
    }

    static void light(BackGear gear, FxWriter fx, int glow, float time) {
        switch (gear) {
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
            case VANGUARD_SHIELD -> { } // nothing on it glows
        }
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
