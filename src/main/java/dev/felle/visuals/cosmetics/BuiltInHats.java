package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * The built-in hats, modelled in code and shaded by cosmetic_surface.fsh's hat() materials. Coordinates are hat
 * space: blocks, y down (up is -y), -z toward the face, origin at the top centre of the head.
 */
final class BuiltInHats {
    /** Material kinds, mirrored by the H_ defines in cosmetic_surface.fsh. */
    static final int GOLD = 0, GEM = 1, VELVET = 2, PEARL = 3, STRAW = 4, RIBBON = 5, HALO = 6, SILVER = 7, BRIGHT_GOLD = 8;
    private static final float TAU = (float) (Math.PI * 2);

    /** One ring of a swept surface: a superellipse (exponent 2 is a circle, larger is squarer) at a height. */
    private record Ring(float half, float exponent, float y) {}

    private BuiltInHats() {}

    static void submit(String id, PoseStack pose, SubmitNodeCollector collector, int light, int color) {
        if (CosmeticCatalog.retiredHat(id)) return;
        float t = FxWriter.seconds();
        switch (id) {
            case HatSettings.CROWN -> {
                collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> crown(new SurfaceWriter(p, out, light), color));
                collector.submitCustomGeometry(pose, CosmeticPipelines.FX, (p, out) -> crownSparkles(new FxWriter(p, out), color, t));
            }
            case HatSettings.HALO -> {
                float bob = (float) Math.sin(t * 1.7f) * 0.012f;
                collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> halo(new SurfaceWriter(p, out, light), color, bob, t));
                collector.submitCustomGeometry(pose, CosmeticPipelines.FX, (p, out) -> haloLight(new FxWriter(p, out), color, bob, t));
            }
            case HatSettings.SERAPH_HALO -> {
                float bob = (float) Math.sin(t * 1.3f) * 0.014f;
                collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> seraphHalo(new SurfaceWriter(p, out, light), bob));
                collector.submitCustomGeometry(pose, CosmeticPipelines.FX, (p, out) -> seraphHaloLight(new FxWriter(p, out), color, bob, t));
            }
            case HatSettings.STRAW -> collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> straw(new SurfaceWriter(p, out, light), color));
            case HatSettings.SILVER_HORNS -> collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> horns(new SurfaceWriter(p, out, light), SILVER));
            case HatSettings.GOLD_HORNS -> collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> horns(new SurfaceWriter(p, out, light), BRIGHT_GOLD));
            default -> { }
        }
    }

    // ------------------------------------------------------------------ crown

    private static final float CROWN_R = 0.215f, BAND_TOP = -0.075f, BAND_BOTTOM = 0.01f, WALL = 0.018f;
    private static final int CROWN_POINTS = 8;

    /** A gold circlet resting on the head: railed band, eight pointed arches with pearls, four cut gems, a velvet cap. */
    private static void crown(SurfaceWriter w, int color) {
        w.material(GOLD, SurfaceWriter.HAT, 0xFFFFFF);
        sweep(w, new Ring[] {new Ring(CROWN_R, 2, BAND_BOTTOM), new Ring(CROWN_R + 0.006f, 2, BAND_TOP)}, 40, null, 1f);
        sweep(w, new Ring[] {new Ring(CROWN_R - WALL, 2, BAND_BOTTOM), new Ring(CROWN_R - WALL + 0.004f, 2, BAND_TOP)}, 40, null, 0.55f);
        sweep(w, new Ring[] {new Ring(CROWN_R - WALL + 0.004f, 2, BAND_TOP), new Ring(CROWN_R + 0.006f, 2, BAND_TOP)}, 40, null, 0.8f);
        sweep(w, new Ring[] {new Ring(CROWN_R - WALL, 2, BAND_BOTTOM), new Ring(CROWN_R, 2, BAND_BOTTOM)}, 40, null, 0.6f);
        torus(w, CROWN_R + 0.006f, BAND_TOP + 0.004f, 0.0075f, 40, 8);
        torus(w, CROWN_R + 0.002f, BAND_BOTTOM - 0.004f, 0.0075f, 40, 8);
        for (int j = 0; j < CROWN_POINTS; j++) point(w, j * TAU / CROWN_POINTS, j % 2 == 0 ? 0.1f : 0.062f);
        w.material(PEARL, SurfaceWriter.HAT, 0xFFFFFF);
        for (int j = 0; j < CROWN_POINTS; j += 2) {
            float a = j * TAU / CROWN_POINTS, r = CROWN_R + 0.004f + 0.014f;
            sphere(w, new float[] {r * (float) Math.sin(a), BAND_TOP - 0.1f - 0.008f, -r * (float) Math.cos(a)}, 0.012f);
        }
        for (int j = 0; j < 4; j++) gem(w, j * TAU / 4, color);
        // The velvet cap fills the crown so the head's top does not show through, in a deep shade of the gems.
        w.material(VELVET, SurfaceWriter.HAT, color);
        Ring[] cap = new Ring[7];
        for (int k = 0; k < cap.length; k++) {
            double phi = k / (double) (cap.length - 1) * Math.PI / 2;
            cap[k] = new Ring((CROWN_R - WALL) * (float) Math.cos(phi), 2, BAND_TOP + 0.012f - 0.05f * (float) Math.sin(phi));
        }
        sweep(w, cap, 32, null, 1f);
    }

    /** A pointed arch standing on the band, flaring outward a little toward its tip. */
    private static void point(SurfaceWriter w, float angle, float height) {
        float half = CROWN_R * (float) Math.sin(Math.PI / CROWN_POINTS) * 0.82f;
        float[][] outline = {{-half, 0}, {-half * 0.42f, height * 0.42f}, {-half * 0.16f, height * 0.8f}, {0, height},
            {half * 0.16f, height * 0.8f}, {half * 0.42f, height * 0.42f}, {half, 0}};
        float front = 0.006f, back = -0.008f;
        float[][] outer = new float[outline.length][], inner = new float[outline.length][];
        for (int i = 0; i < outline.length; i++) {
            outer[i] = onBand(angle, outline[i][0], outline[i][1], height, front);
            inner[i] = onBand(angle, outline[i][0], outline[i][1], height, back);
        }
        float[] baseOut = onBand(angle, 0, 0, height, front), baseIn = onBand(angle, 0, 0, height, back);
        for (int i = 0; i + 1 < outline.length; i++) {
            float[] uv = {outline[i][0], outline[i][1], outline[i + 1][0], outline[i + 1][1], 0, 0};
            w.triangle(baseOut, outer[i], outer[i + 1], uv, 1f);
            w.triangle(baseIn, inner[i + 1], inner[i], uv, 0.6f);
            // The arch's thin edge.
            w.quad(outer[i], inner[i], inner[i + 1], outer[i + 1], new float[] {0, 0, 0.02f, 0, 0.02f, 0.02f, 0, 0.02f}, 0.85f);
        }
    }

    /** A point on a point's face: s along the band, h up from the band's top, d out from the band's surface. */
    private static float[] onBand(float angle, float s, float h, float height, float d) {
        float a = angle + s / CROWN_R;
        float r = CROWN_R + 0.004f + d + 0.014f * (h / height);
        return new float[] {r * (float) Math.sin(a), BAND_TOP - h, -r * (float) Math.cos(a)};
    }

    /** A cushion-cut stone set into the band in a gold bezel, facing out. */
    private static void gem(SurfaceWriter w, float angle, int color) {
        float[] out = {(float) Math.sin(angle), 0, -(float) Math.cos(angle)};
        float[] side = {(float) Math.cos(angle), 0, (float) Math.sin(angle)};
        float[] up = {0, -1, 0};
        float r = CROWN_R + 0.006f, cy = (BAND_TOP + BAND_BOTTOM) / 2f;
        float[] centre = {out[0] * r, cy, out[2] * r};
        int sides = 8;
        float[][] bezel = new float[sides][], girdle = new float[sides][], table = new float[sides][];
        for (int i = 0; i < sides; i++) {
            double a = (i + 0.5) * TAU / sides;
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            bezel[i] = frame(centre, side, up, out, c * 0.03f, s * 0.026f, 0.003f);
            girdle[i] = frame(centre, side, up, out, c * 0.024f, s * 0.02f, 0.007f);
            table[i] = frame(centre, side, up, out, c * 0.012f, s * 0.01f, 0.016f);
        }
        w.material(GOLD, SurfaceWriter.HAT, 0xFFFFFF);
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            w.quad(bezel[i], bezel[j], girdle[j], girdle[i], new float[] {0, 0, 0.02f, 0, 0.02f, 0.01f, 0, 0.01f}, 0.9f);
        }
        w.material(GEM, SurfaceWriter.HAT, color);
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            w.quad(girdle[i], girdle[j], table[j], table[i], new float[] {0, 0, 1, 0, 1, 1, 0, 1}, i / (float) sides);
        }
        float[] top = frame(centre, side, up, out, 0, 0, 0.017f);
        for (int i = 0; i < sides; i++) w.triangle(top, table[i], table[(i + 1) % sides], new float[] {0.5f, 0.5f, 0, 0, 1, 0}, 0.95f);
    }

    private static float[] frame(float[] centre, float[] x, float[] y, float[] z, float a, float b, float c) {
        return new float[] {centre[0] + x[0] * a + y[0] * b + z[0] * c, centre[1] + x[1] * a + y[1] * b + z[1] * c,
            centre[2] + x[2] * a + y[2] * b + z[2] * c};
    }

    /** Light catching the stones now and then: a four-pointed glint over each gem. */
    private static void crownSparkles(FxWriter fx, int color, float t) {
        for (int j = 0; j < 4; j++) {
            float angle = j * TAU / 4;
            float pulse = (float) Math.pow(Math.max(0, Math.sin(t * 1.3f + j * 1.7f)), 12);
            if (pulse < 0.02f) continue;
            float r = CROWN_R + 0.03f;
            float[] at = {r * (float) Math.sin(angle), (BAND_TOP + BAND_BOTTOM) / 2f - 0.004f, -r * (float) Math.cos(angle)};
            fx.sprite(at, 0.035f * pulse + 0.01f, 1f, FxWriter.STAR, j, 0xFFFFFF, 0.8f * pulse);
            fx.sprite(at, 0.03f, 1f, FxWriter.GLOW, j, color, 0.25f * pulse);
        }
    }

    // ------------------------------------------------------------------ halo

    private static final float HALO_R = 0.2f, HALO_Y = -0.19f, HALO_TUBE = 0.017f;

    /** A ring of light hovering over the head, bobbing gently. */
    private static void halo(SurfaceWriter w, int color, float bob, float t) {
        w.material(HALO, SurfaceWriter.HAT, color);
        torus(w, HALO_R, HALO_Y + bob, HALO_TUBE, 56, 10);
    }

    /** Soft light hugging the ring and a few motes circling it. */
    private static void haloLight(FxWriter fx, int color, float bob, float t) {
        int glows = 18;
        for (int i = 0; i < glows; i++) {
            float a = i * TAU / glows + t * 0.15f;
            float[] at = {HALO_R * (float) Math.sin(a), HALO_Y + bob, -HALO_R * (float) Math.cos(a)};
            fx.sprite(at, 0.075f, 1f, FxWriter.GLOW, i, color, 0.22f);
        }
        for (int i = 0; i < 3; i++) {
            float a = -t * (0.7f + i * 0.13f) + i * TAU / 3;
            float twinkle = 0.55f + 0.45f * (float) Math.sin(t * 3.1f + i * 2.3f);
            float[] at = {(HALO_R + 0.006f) * (float) Math.sin(a), HALO_Y + bob - 0.004f, -(HALO_R + 0.006f) * (float) Math.cos(a)};
            fx.sprite(at, 0.028f, 1f, FxWriter.STAR, 40 + i, 0xFFFFFF, 0.85f * twinkle);
        }
    }

    // ------------------------------------------------------------------ seraph halo

    private static final float SERAPH_R = 0.33f, SERAPH_Y = -0.16f, SERAPH_TUBE = 0.012f;
    private static final float[] RING_NORMAL = {0, 1, 0}, FACING = {0, 0, 1};

    /** A wide, thin ring of white light high above the head. */
    private static void seraphHalo(SurfaceWriter w, float bob) {
        w.material(HALO, SurfaceWriter.HAT, 0xFFFFFF);
        torus(w, SERAPH_R, SERAPH_Y + bob, SERAPH_TUBE, 72, 8);
    }

    /** A broad bloom in the chosen colour around the white ring, and thin strands of light rising from it. */
    private static void seraphHaloLight(FxWriter fx, int color, float bob, float t) {
        int segments = 64;
        float[][] ring = new float[segments + 1][];
        for (int i = 0; i <= segments; i++) {
            float a = i * TAU / segments;
            ring[i] = new float[] {SERAPH_R * (float) Math.cos(a), SERAPH_Y + bob, SERAPH_R * (float) Math.sin(a)};
        }
        fx.polyline(ring, 0.11f, RING_NORMAL, FxWriter.LINE, 0, color, 0.75f);
        fx.polyline(ring, 0.03f, RING_NORMAL, FxWriter.LINE, 1, 0xFFFFFF, 0.9f);
        int glows = 20;
        for (int i = 0; i < glows; i++) {
            float a = i * TAU / glows + t * 0.1f;
            fx.sprite(new float[] {SERAPH_R * (float) Math.cos(a), SERAPH_Y + bob, SERAPH_R * (float) Math.sin(a)}, 0.12f, 0.7f, FxWriter.GLOW, i, color, 0.2f);
        }
        for (int strand = 0; strand < 2; strand++) {
            float[][] line = new float[16][];
            float start = t * 0.2f + strand * 2.6f;
            for (int i = 0; i < line.length; i++) {
                float k = i / (line.length - 1f), a = start + k * 2.2f;
                float rise = (float) Math.sin(k * Math.PI) * (0.1f + 0.05f * strand) + (float) Math.sin(k * 8f + t * 1.1f) * 0.016f;
                line[i] = new float[] {(SERAPH_R + 0.03f) * (float) Math.cos(a), SERAPH_Y + bob - rise, (SERAPH_R + 0.03f) * (float) Math.sin(a)};
            }
            fx.polyline(line, 0.012f, FACING, FxWriter.BOLT, strand, color, 0.5f);
        }
    }

    // ------------------------------------------------------------------ straw hat

    /**
     * A wide straw hat in the shape of a shallow square pyramid (a boxy douli), a band in the chosen colour where it
     * steps up to a smaller top tier, a knot of straw on top and a cord under the chin. It rests on the head's top.
     */
    private static void straw(SurfaceWriter w, int color) {
        w.material(STRAW, SurfaceWriter.HAT, 0xFFFFFF);
        // A faint wave in the brim, like woven straw that has been worn.
        Wave wave = (angle, s) -> 0.008f * (float) Math.sin(angle * 4 + 0.4f) * s * s;
        Ring[] top = {new Ring(0.27f, 16, -0.085f), new Ring(0.33f, 16, -0.062f), new Ring(0.47f, 16, -0.004f), new Ring(0.645f, 16, 0.062f)};
        Ring[] under = {new Ring(0f, 3, -0.072f), new Ring(0.27f, 16, -0.07f), new Ring(0.33f, 16, -0.047f), new Ring(0.47f, 16, 0.01f),
            new Ring(0.645f, 16, 0.074f)};
        sweep(w, top, 64, (angle, s) -> wave.at(angle, s * s), 1f);
        sweep(w, under, 64, (angle, s) -> wave.at(angle, s * s * s), 0.7f);
        sweep(w, new Ring[] {top[top.length - 1], under[under.length - 1]}, 64, (angle, s) -> wave.at(angle, 1f), 0.8f);
        Ring[] tier = {new Ring(0.25f, 16, -0.118f), new Ring(0.2f, 16, -0.142f), new Ring(0.13f, 14f, -0.163f), new Ring(0.06f, 12f, -0.176f),
            new Ring(0f, 3, -0.18f)};
        sweep(w, tier, 48, null, 1f);
        sphere(w, new float[] {0, -0.2f, 0}, 0.032f);
        w.material(RIBBON, SurfaceWriter.HAT, color);
        sweep(w, new Ring[] {new Ring(0.274f, 16, -0.08f), new Ring(0.256f, 16, -0.122f)}, 48, null, 1f);
        // The chin cord: down each side of the face to a knot under the chin.
        w.material(RIBBON, SurfaceWriter.HAT, 0x5A3A22);
        for (int side : new int[] {-1, 1}) {
            float[][] knots = {Vec.of(side * 0.29f, -0.05f, 0.02f), Vec.of(side * 0.293f, 0.12f, -0.03f), Vec.of(side * 0.29f, 0.32f, -0.13f),
                Vec.of(side * 0.22f, 0.48f, -0.26f), Vec.of(side * 0.1f, 0.55f, -0.3f), Vec.of(0, 0.58f, -0.31f)};
            float[][] cord = smooth(knots, 6);
            float[] radius = new float[cord.length];
            java.util.Arrays.fill(radius, 0.006f);
            tube(w, cord, radius, 6);
        }
        sphere(w, new float[] {0, 0.585f, -0.312f}, 0.014f);
    }

    // ------------------------------------------------------------------ horns

    /**
     * Kudu horns: each grows out of the side of the head, sweeps outward, then turns upward in an open corkscrew of
     * about one and a half turns, tapering to a fine point, with ringed grooves up its lower part. Mirror-polished.
     */
    private static void horns(SurfaceWriter w, int metal) {
        float[][] path = new float[HORN_STEPS + 1][];
        float[] radius = new float[HORN_STEPS + 1];
        hornPath(path, radius);
        w.material(metal, SurfaceWriter.HAT, 0xFFFFFF);
        tube(w, path, radius, 14);
        float[][] mirrored = new float[path.length][];
        for (int i = 0; i < path.length; i++) mirrored[i] = Vec.mirror(path[i], -1);
        tube(w, mirrored, radius, 14);
    }

    private static final int HORN_STEPS = 96;

    /** The built-in hats for the aura outline: the straw hat's square pyramid, or each horn as eight segments. */
    static void silhouette(AuraSilhouette out, org.joml.Matrix4f hat, String id) {
        if (HatSettings.STRAW.equals(id)) {
            float h = 0.645f, y = 0.07f;
            float[] apex = Vec.of(0f, -0.19f, 0f);
            float[][] brim = {Vec.of(-h, y, -h), Vec.of(h, y, -h), Vec.of(h, y, h), Vec.of(-h, y, h)};
            for (int i = 0; i < 4; i++) out.quad(hat, apex, brim[i], brim[(i + 1) % 4], apex, 0f);
            out.quad(hat, brim[0], brim[1], brim[2], brim[3], 0f);
        } else if (HatSettings.SILVER_HORNS.equals(id) || HatSettings.GOLD_HORNS.equals(id)) {
            float[][] path = new float[HORN_STEPS + 1][];
            float[] radius = new float[HORN_STEPS + 1];
            hornPath(path, radius);
            for (int side = -1; side <= 1; side += 2) for (int i = 0; i < HORN_STEPS; i += 12) {
                out.segment(hat, Vec.mirror(path[i], side), Vec.mirror(path[i + 12], side), radius[i + 6]);
            }
        }
    }

    private static void hornPath(float[][] path, float[] radius) {
        int steps = HORN_STEPS;
        float[] out = Vec.normalize(Vec.of(1f, -0.12f, 0.12f)), rise = Vec.normalize(Vec.of(0.42f, -1f, 0.22f));
        float[] across = Vec.normalize(Vec.cross(rise, Vec.of(0, 0, 1)));
        float[] other = Vec.cross(rise, across);
        float length = 1.02f;
        // The spine starts inside the head's side, heads outward and bends up; the corkscrew winds round it.
        float[] spine = Vec.of(0.2f, 0.13f, 0.03f);
        for (int i = 0; i <= steps; i++) {
            float s = i / (float) steps;
            if (i > 0) {
                float bend = s < 0.32f ? s / 0.32f : 1f;
                bend = bend * bend * (3 - 2 * bend);
                spine = Vec.addScaled(spine, Vec.normalize(Vec.lerp(out, rise, bend)), length / steps);
            }
            float phi = (float) (Math.PI * 2 * 1.45 * s);
            float swing = 0.12f * (float) Math.pow(Math.sin(Math.PI * Math.max(0f, s - 0.12f) / 0.88f), 0.75) * (1f - 0.3f * s);
            float[] centre = Vec.addScaled(spine, across, swing * (1f - (float) Math.cos(phi)) * 0.6f);
            path[i] = Vec.addScaled(centre, other, swing * (float) Math.sin(phi));
            radius[i] = 0.05f * (float) Math.pow(1f - s, 0.85) + 0.003f;
        }
    }

    /** Catmull-Rom points through {@code knots}, {@code per} to each span: a smooth path from a few points. */
    private static float[][] smooth(float[][] knots, int per) {
        int n = knots.length;
        float[][] out = new float[(n - 1) * per + 1][];
        for (int i = 0; i < n - 1; i++) {
            float[] p0 = knots[Math.max(0, i - 1)], p1 = knots[i], p2 = knots[i + 1], p3 = knots[Math.min(n - 1, i + 2)];
            for (int k = 0; k < per; k++) {
                float t = k / (float) per, t2 = t * t, t3 = t2 * t;
                float[] p = new float[3];
                for (int c = 0; c < 3; c++) {
                    p[c] = 0.5f * (2 * p1[c] + (-p0[c] + p2[c]) * t + (2 * p0[c] - 5 * p1[c] + 4 * p2[c] - p3[c]) * t2
                        + (-p0[c] + 3 * p1[c] - 3 * p2[c] + p3[c]) * t3);
                }
                out[i * per + k] = p;
            }
        }
        out[out.length - 1] = knots[n - 1];
        return out;
    }

    /**
     * A round tube along {@code path} with smooth normals, its frame carried along without twisting. uv: u round
     * the tube (0..1), v along it in blocks; shade is how far along it is (0 at the start, 1 at the end).
     */
    private static void tube(SurfaceWriter w, float[][] path, float[] radius, int sides) {
        int n = path.length;
        float[][] tangent = new float[n][], normal = new float[n][], binormal = new float[n][];
        float[] along = new float[n];
        for (int i = 0; i < n; i++) {
            tangent[i] = Vec.normalize(Vec.sub(path[Math.min(n - 1, i + 1)], path[Math.max(0, i - 1)]));
            if (i > 0) along[i] = along[i - 1] + Vec.length(Vec.sub(path[i], path[i - 1]));
        }
        float[] seed = Math.abs(tangent[0][1]) < 0.9f ? Vec.of(0, 1, 0) : Vec.of(1, 0, 0);
        normal[0] = Vec.normalize(Vec.cross(Vec.cross(tangent[0], seed), tangent[0]));
        for (int i = 0; i < n; i++) {
            if (i > 0) normal[i] = Vec.normalize(Vec.addScaled(normal[i - 1], tangent[i], -Vec.dot(normal[i - 1], tangent[i])));
            binormal[i] = Vec.cross(tangent[i], normal[i]);
        }
        for (int i = 0; i + 1 < n; i++) {
            for (int k = 0; k < sides; k++) {
                int[][] corners = {{i, k}, {i + 1, k}, {i + 1, k + 1}, {i, k + 1}};
                for (int[] c : corners) {
                    double a = c[1] * Math.PI * 2 / sides;
                    float[] out = Vec.add(Vec.scale(normal[c[0]], (float) Math.cos(a)), Vec.scale(binormal[c[0]], (float) Math.sin(a)));
                    w.vertex(Vec.addScaled(path[c[0]], out, radius[c[0]]), c[1] / (float) sides, along[c[0]], out, c[0] / (float) (n - 1));
                }
            }
        }
    }

    // ------------------------------------------------------------------ shapes

    /** Lifts a ring's points: angle around the y axis and s from 0 (first ring) to 1 (last ring). */
    @FunctionalInterface
    private interface Wave { float at(float angle, float s); }

    /**
     * A surface swept round the y axis through {@code rings}, with smooth normals. uv runs along each ring
     * (u, in blocks) and from ring to ring (v, in blocks), so patterns keep their size whatever the shape.
     */
    private static void sweep(SurfaceWriter w, Ring[] rings, int segments, Wave wave, float shade) {
        sweep(w, rings, segments, wave, shade, new float[3]);
    }

    /** As above, swept round a vertical axis through {@code centre}. */
    private static void sweep(SurfaceWriter w, Ring[] rings, int segments, Wave wave, float shade, float[] centre) {
        int n = rings.length;
        float[][][] grid = new float[n][segments + 1][];
        for (int k = 0; k < n; k++) {
            float s = n == 1 ? 0 : k / (float) (n - 1);
            for (int i = 0; i <= segments; i++) {
                float angle = i % segments * TAU / segments;
                float dx = (float) Math.sin(angle), dz = -(float) Math.cos(angle);
                float e = rings[k].exponent;
                float r = rings[k].half / (float) Math.pow(Math.pow(Math.abs(dx), e) + Math.pow(Math.abs(dz), e), 1.0 / e);
                float lift = wave == null ? 0 : wave.at(angle, s);
                grid[k][i] = new float[] {centre[0] + dx * r, centre[1] + rings[k].y + lift, centre[2] + dz * r};
            }
        }
        float[][] u = new float[n][segments + 1], v = new float[n][segments + 1];
        for (int k = 0; k < n; k++) for (int i = 1; i <= segments; i++) u[k][i] = u[k][i - 1] + Vec.length(Vec.sub(grid[k][i], grid[k][i - 1]));
        for (int i = 0; i <= segments; i++) for (int k = 1; k < n; k++) v[k][i] = v[k - 1][i] + Vec.length(Vec.sub(grid[k][i], grid[k - 1][i]));
        for (int k = 0; k + 1 < n; k++) {
            for (int i = 0; i < segments; i++) {
                int[][] corners = {{k, i}, {k, i + 1}, {k + 1, i + 1}, {k + 1, i}};
                for (int[] c : corners) w.vertex(grid[c[0]][c[1]], u[c[0]][c[1]], v[c[0]][c[1]], normal(grid, c[0], c[1], segments), shade);
            }
        }
    }

    /** The surface normal from neighbouring grid points; which side it faces does not matter (the shader turns it). */
    private static float[] normal(float[][][] grid, int k, int i, int segments) {
        int n = grid.length;
        float[] around = Vec.sub(grid[k][(i + 1) % segments], grid[k][(i + segments - 1) % segments]);
        float[] along = Vec.sub(grid[Math.min(n - 1, k + 1)][i], grid[Math.max(0, k - 1)][i]);
        float[] normal = Vec.cross(around, along);
        if (Vec.length(normal) < 1e-9f) return new float[] {0, -1, 0};
        return Vec.normalize(normal);
    }

    /** A ring tube of radius {@code tube} lying flat, centred {@code radius} out from the y axis at height {@code y}. */
    private static void torus(SurfaceWriter w, float radius, float y, float tube, int segments, int sides) {
        Ring[] rings = new Ring[sides + 1];
        for (int k = 0; k <= sides; k++) {
            double phi = k * Math.PI * 2 / sides;
            rings[k] = new Ring(radius + tube * (float) Math.cos(phi), 2, y + tube * (float) Math.sin(phi));
        }
        sweep(w, rings, segments, null, 1f);
    }

    private static void sphere(SurfaceWriter w, float[] centre, float radius) {
        int bands = 6, segments = 10;
        Ring[] rings = new Ring[bands + 1];
        for (int k = 0; k <= bands; k++) {
            double phi = -Math.PI / 2 + k * Math.PI / bands;
            rings[k] = new Ring(radius * (float) Math.cos(phi), 2, radius * (float) Math.sin(phi));
        }
        sweep(w, rings, segments, null, 1f, centre);
    }
}
