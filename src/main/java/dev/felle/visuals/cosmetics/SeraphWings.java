package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * White feathered wings in rows, like a bird's: long flight feathers, overlapping coverts and short feathers along
 * the arm. The mesh is built once in wing space (x outward from the spine, y down from the shoulder line, z away
 * from the back) and only the slow wing beat is applied each frame. Barbs and tip shapes come from the shader.
 */
final class SeraphWings {
    private static final int STRIDE = 9;
    private static final float[] U = {0f, 0.2f, 0.42f, 0.64f, 0.84f, 1f};
    private static final float[] MESH = build();
    private static final int[] SIDES = {1, -1};
    private static final int LILAC = 0xB08CFF, PALE = 0xEBDFFF;
    private static final float TAU = (float) (Math.PI * 2);

    private SeraphWings() {}

    static void submit(PoseStack pose, SubmitNodeCollector collector, int light, boolean aura) {
        float seconds = FxWriter.seconds();
        double phase = seconds * Math.PI;
        collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> {
            for (int side : SIDES) wing(p, out, light, side, phase);
        });
        collector.submitCustomGeometry(pose, CosmeticPipelines.FX, (p, out) -> light(new FxWriter(p, out), seconds, phase, aura));
    }

    private static void wing(PoseStack.Pose pose, VertexConsumer out, int light, int side, double phase) {
        float[] q = new float[3], n = new float[3];
        int material = CosmeticStyle.SERAPH.id;
        for (int o = 0; o < MESH.length; o += STRIDE) {
            place(MESH[o], MESH[o + 1], MESH[o + 2], phase, q);
            turn(MESH[o], MESH[o + 3], MESH[o + 4], MESH[o + 5], phase, n);
            int shade = Math.round(MESH[o + 8] * 255f);
            out.addVertex(pose, q[0] * side, q[1], q[2]).setColor(shade << 24 | 0xFFFFFF).setUv(MESH[o + 6], MESH[o + 7])
                .setUv1(material, SurfaceWriter.FEATHER).setLight(light).setNormal(pose, n[0] * side, n[1], n[2]);
        }
    }

    /** The beat travels outward, so the tips trail the shoulder and the feathers ripple. */
    private static void place(float x, float y, float z, double phase, float[] out) {
        float reach = Math.max(0f, x - 0.08f);
        double local = phase - reach * 0.48;
        float lift = lift(local);
        float sweep = (float) (0.32 - Math.cos(local - 0.6) * 0.19);
        float cosLift = (float) Math.cos(lift), sinLift = (float) Math.sin(lift);
        float x1 = reach * cosLift + y * sinLift;
        float y1 = -reach * sinLift + y * cosLift;
        float cosSweep = (float) Math.cos(sweep), sinSweep = (float) Math.sin(sweep);
        out[0] = (x - reach) + x1 * cosSweep - z * sinSweep;
        out[1] = y1;
        out[2] = x1 * sinSweep + z * cosSweep;
    }

    private static float lift(double local) {
        return (float) (.10 - .21 * Math.cos(local - .14 * Math.sin(local)));
    }

    private static void turn(float x, float nx, float ny, float nz, double phase, float[] out) {
        double local = phase - Math.max(0f, x - 0.08f) * 0.48;
        float sweep = (float) (0.32 - Math.cos(local - 0.6) * 0.19);
        float c = (float) Math.cos(sweep), s = (float) Math.sin(sweep);
        float angle = lift(local);
        float x1 = (float) (nx * Math.cos(angle) + ny * Math.sin(angle));
        out[0] = x1 * c - nz * s;
        out[1] = (float) (ny * Math.cos(angle) - nx * Math.sin(angle));
        out[2] = x1 * s + nz * c;
    }

    // ------------------------------------------------------------------ mesh

    private static float[] build() {
        List<float[]> vertices = new ArrayList<>();
        // Arm feathers under everything, hanging toward the waist.
        row(vertices, 9, 0.02f, 0.24f, s -> 0.86f - s * 0.1f, s -> -10f + s * 14f, 0.078f, -0.018f, 0.9f, 0.09f);
        row(vertices, 18, 0.1f, 1f, SeraphWings::flightLength, s -> -6f + (float) Math.pow(s, 1.25) * 80f, 0.082f, 0f, 0.94f, 0.11f);
        row(vertices, 20, 0.06f, 0.97f, s -> flightLength(s) * 0.56f, s -> -3f + (float) Math.pow(s, 1.25) * 76f, 0.07f, 0.02f, 1f, 0.08f);
        row(vertices, 22, 0.03f, 1f, s -> 0.26f + 0.08f * (1f - s), s -> 2f + (float) Math.pow(s, 1.2) * 66f, 0.052f, 0.038f, 1f, 0.05f);
        float[] mesh = new float[vertices.size() * STRIDE];
        for (int i = 0; i < vertices.size(); i++) System.arraycopy(vertices.get(i), 0, mesh, i * STRIDE, STRIDE);
        return mesh;
    }

    private static float flightLength(float s) {
        return s < 0.68f ? 0.74f + (s / 0.68f) * 0.27f : 1.01f - ((s - 0.68f) / 0.32f) * 0.45f;
    }

    private interface Curve { float at(float s); }

    private static void row(List<float[]> out, int count, float from, float to, Curve length, Curve degrees, float width, float z, float shade, float bend) {
        for (int k = 0; k < count; k++) {
            float s = from + (to - from) * k / (count - 1f);
            float[] base = arm(s);
            feather(out, base, length.at(s), (float) Math.toRadians(degrees.at(s)), width, z + (k & 1) * 0.006f, shade * (0.94f + 0.06f * (k * 37 % 11) / 10f), bend);
        }
    }

    /** The wing's upper edge: from the back, up over the shoulder and out to the tip. */
    private static float[] arm(float s) {
        float[] a = {0.05f, 0.09f, -0.02f}, b = {0.30f, -0.72f, 0.02f}, c = {1.06f, -0.20f, 0.13f};
        return Vec.bezier(a, b, c, s);
    }

    private static void feather(List<float[]> out, float[] base, float length, float angle, float width, float z, float shade, float bend) {
        float dx = (float) Math.sin(angle), dy = (float) Math.cos(angle);
        // Across the feather, rolled a little so the row overlaps like shingles and catches the light.
        float ax = dy * 0.97f, ay = -dx * 0.97f, az = 0.24f;
        float[][] left = new float[U.length][], right = new float[U.length][], normal = new float[U.length][];
        for (int i = 0; i < U.length; i++) {
            float u = U[i];
            float half = width * (0.42f + 0.58f * smooth(u / 0.3f));
            float curve = -bend * length * u * u;
            float cx = base[0] + dx * length * u + dy * curve, cy = base[1] + dy * length * u - dx * curve;
            float cz = base[2] + z + 0.05f * length * u * u;
            left[i] = new float[] {cx - ax * half, cy - ay * half, cz - az * half};
            right[i] = new float[] {cx + ax * half, cy + ay * half, cz + az * half};
            normal[i] = Vec.normalize(Vec.of(-az * dy, az * dx, ax * dy - ay * dx));
            if (normal[i][2] < 0) normal[i] = Vec.scale(normal[i], -1f);
        }
        for (int i = 0; i + 1 < U.length; i++) {
            vertex(out, left[i], normal[i], U[i], -1f, shade);
            vertex(out, right[i], normal[i], U[i], 1f, shade);
            vertex(out, right[i + 1], normal[i + 1], U[i + 1], 1f, shade);
            vertex(out, left[i + 1], normal[i + 1], U[i + 1], -1f, shade);
        }
    }

    private static void vertex(List<float[]> out, float[] p, float[] n, float u, float v, float shade) {
        out.add(new float[] {p[0], p[1], p[2], n[0], n[1], n[2], u, v, shade});
    }

    // ------------------------------------------------------------------ light

    /** Orbs of light drifting around the wings and thin violet strands along them; the aura switch turns the glow off. */
    private static void light(FxWriter fx, float t, double phase, boolean aura) {
        if (!aura) return;
        float[] scratch = new float[3];
        for (int side : SIDES) {
            place(0.55f, 0.15f, 0.03f, phase, scratch);
            fx.sprite(new float[] {scratch[0] * side, scratch[1], scratch[2]}, 0.95f, 1.15f, FxWriter.GLOW, 3, LILAC, 0.1f);
            for (int orb = 0; orb < 7; orb++) {
                float seed = FxWriter.hash(orb, side, 12);
                float a = seed * TAU + t * (0.2f + 0.15f * seed);
                float x = 0.2f + 0.95f * FxWriter.hash(orb, side, 3), y = -0.45f + 1.25f * FxWriter.hash(orb, side, 8);
                place(x + (float) Math.cos(a) * 0.08f, y + (float) Math.sin(a * 1.3f) * 0.06f, 0.1f + 0.14f * seed, phase, scratch);
                float[] at = {scratch[0] * side, scratch[1], scratch[2]};
                float glimmer = 0.6f + 0.4f * (float) Math.sin(t * 1.7f + orb * 2.1f);
                fx.sprite(at, 0.09f, 1f, FxWriter.GLOW, orb, LILAC, 0.5f * glimmer);
                fx.sprite(at, 0.028f, 1f, FxWriter.GLOW, orb + 20, 0xFFFFFF, 0.9f * glimmer);
            }
            for (int strand = 0; strand < 2; strand++) strand(fx, t, phase, side, strand, scratch);
        }
    }

    private static final float[] FACING = {0, 0, 1};

    private static void strand(FxWriter fx, float t, double phase, int side, int index, float[] scratch) {
        float[][] points = new float[15][];
        for (int i = 0; i < points.length; i++) {
            float k = i / (points.length - 1f);
            float[] a = arm(k);
            float wave = (float) Math.sin(k * 9f + t * 1.4f + index * 2.2f) * 0.07f * (0.3f + k);
            place(a[0], a[1] - 0.07f - index * 0.1f + wave, a[2] + 0.08f, phase, scratch);
            points[i] = new float[] {scratch[0] * side, scratch[1], scratch[2]};
        }
        fx.polyline(points, 0.014f, FACING, FxWriter.BOLT, index, index == 0 ? LILAC : PALE, 0.38f);
    }

    private static float smooth(float x) { x = Math.clamp(x, 0f, 1f); return x * x * (3f - 2f * x); }
}
