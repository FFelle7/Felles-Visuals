package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

/**
 * The Vanguard Shield: a heavy curved steel shield with a plated, riveted rim, a raised winged star, glowing inlays and
 * the leather harness that carries it. The mesh and its pixel texture come from tools/vanguard_shield.py. The steel is
 * drawn as an ordinary lit entity, so it takes the world's light and shadows; only the inlays shine on their own.
 */
final class VanguardShield {
    static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("fellesvisuals", "textures/cosmetics/vanguard_shield.png");
    private static final String MESH = "/assets/fellesvisuals/models/vanguard_shield.mesh";
    private static final int STRIDE = 9; // x y z u v nx ny nz shade

    // ---- tuning: harness ----
    static final float STRAP_WIDTH = 0.052f, STRAP_THICKNESS = 0.011f;
    /** Where the straps cross the shoulders (x), and where they end on the chest (x, y). */
    static final float SHOULDER_X = 0.150f, CHEST_X = 0.078f, CHEST_Y = 0.330f;
    /** Block and sky light at their brightest, for the inlays. */
    private static final int FULL_BRIGHT = 0xF000F0;
    /** The atlas squares of tools/vanguard_shield.py: leather and rivet steel. */
    private static final float LEATHER_U = 0.25f, LEATHER_V = 0.5f, STEEL_U = 0.5f, STEEL_V = 0.5f;

    private static float[] mesh;

    private VanguardShield() {}

    private static float[] mesh() {
        if (mesh == null) mesh = load();
        return mesh;
    }

    private static float[] load() {
        InputStream stream = VanguardShield.class.getResourceAsStream(MESH);
        if (stream == null) throw new IllegalStateException("Missing " + MESH);
        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.US_ASCII))) {
            var values = new java.util.ArrayList<String[]>();
            for (String line; (line = reader.readLine()) != null;) if (!line.isBlank() && line.charAt(0) != '#') values.add(line.split(" "));
            float[] out = new float[values.size() * STRIDE];
            for (int i = 0; i < values.size(); i++)
                for (int k = 0; k < STRIDE; k++) out[i * STRIDE + k] = Float.parseFloat(values.get(i)[k]);
            return out;
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    /** The shield itself; z = 0 of the pose is just off the wearer's back. */
    static void emit(PoseStack.Pose pose, VertexConsumer out, int light) {
        float[] m = mesh();
        for (int i = 0; i < m.length; i += STRIDE * 3) {
            for (int corner = 0; corner < 4; corner++) {
                // Triangles go through the quad pipeline as quads with a repeated last corner.
                int v = i + Math.min(corner, 2) * STRIDE;
                // A negative shade marks a glowing inlay (see the tool).
                float shade = m[v + 8];
                vertex(pose, out, shade < 0f ? FULL_BRIGHT : light, m[v], m[v + 1], m[v + 2], m[v + 3], m[v + 4], m[v + 5],
                    m[v + 6], m[v + 7], Math.abs(shade));
            }
        }
    }

    /**
     * The harness, in torso space: from the shield's back up over each shoulder and down the chest to a buckled cross
     * strap. {@code back} is the torso's back (and front) surface, {@code collar} its top.
     */
    static void straps(PoseStack.Pose pose, VertexConsumer out, int light, float back, float collar) {
        float behind = back + 0.006f, front = -(back + 0.006f), top = collar - 0.006f;
        for (int side = -1; side <= 1; side += 2) {
            float x = side * SHOULDER_X;
            float[][] path = {{x, 0.085f, behind}, {x, top, behind}, {x, top, front}, {x * 0.94f, 0.120f, front},
                {side * CHEST_X, CHEST_Y, front}};
            for (int i = 0; i + 1 < path.length; i++) ribbon(pose, out, light, path[i], path[i + 1], STRAP_WIDTH);
        }
        ribbon(pose, out, light, new float[] {-CHEST_X, CHEST_Y - 0.004f, front - 0.004f},
            new float[] {CHEST_X, CHEST_Y - 0.004f, front - 0.004f}, STRAP_WIDTH * 0.8f);
        box(pose, out, light, -0.030f, CHEST_Y - 0.032f, front - 0.022f, 0.030f, CHEST_Y + 0.024f, front - 0.006f, STEEL_U, STEEL_V);
    }

    /** A flat leather strap from a to b, its width across the direction of travel. */
    private static void ribbon(PoseStack.Pose pose, VertexConsumer out, int light, float[] a, float[] b, float width) {
        float[] along = Vec.sub(b, a);
        // Straps running across the chest widen up and down; those running over the body widen sideways.
        boolean across = Math.abs(along[0]) > Math.abs(along[1]) + Math.abs(along[2]);
        float[] side = across ? Vec.of(0f, width / 2f, 0f) : Vec.of(width / 2f, 0f, 0f);
        float[] thick = Vec.scale(Vec.normalize(Vec.cross(along, side)), STRAP_THICKNESS / 2f);
        float[][] from = new float[4][], to = new float[4][];
        for (int i = 0; i < 4; i++) {
            float s = i == 0 || i == 3 ? -1f : 1f, t = i < 2 ? 1f : -1f;
            float[] offset = Vec.addScaled(Vec.scale(side, s), thick, t);
            from[i] = Vec.add(a, offset);
            to[i] = Vec.add(b, offset);
        }
        float length = Math.min(0.24f, Vec.length(along) / 0.76f * 0.25f);
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            float[] centre = Vec.scale(Vec.add(Vec.add(from[i], from[j]), Vec.add(to[i], to[j])), 0.25f);
            float[] outward = Vec.sub(centre, Vec.scale(Vec.add(a, b), 0.5f));
            float shade = i == 0 || i == 2 ? 1f : 0.7f;
            face(pose, out, light, new float[][] {from[i], to[i], to[j], from[j]}, outward, shade, LEATHER_U + 0.02f, LEATHER_V, 0.20f, length);
        }
    }

    private static void box(PoseStack.Pose pose, VertexConsumer out, int light, float x0, float y0, float z0,
                            float x1, float y1, float z1, float u, float v) {
        float[][] c = {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
        int[][] faces = {{0, 1, 2, 3}, {4, 5, 6, 7}, {0, 4, 7, 3}, {1, 5, 6, 2}, {0, 1, 5, 4}, {3, 2, 6, 7}};
        float[][] outward = {{0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}};
        for (int i = 0; i < faces.length; i++) {
            int[] f = faces[i];
            face(pose, out, light, new float[][] {c[f[0]], c[f[1]], c[f[2]], c[f[3]]}, outward[i], 1f, u + 0.05f, v + 0.05f, 0.08f, 0.08f);
        }
    }

    /** A quad wound so its front faces {@code outward}. */
    private static void face(PoseStack.Pose pose, VertexConsumer out, int light, float[][] p, float[] outward, float shade,
                             float u, float v, float width, float height) {
        float[] n = Vec.normalize(Vec.cross(Vec.sub(p[1], p[0]), Vec.sub(p[2], p[0])));
        boolean flip = Vec.dot(n, outward) < 0f;
        if (flip) n = Vec.scale(n, -1f);
        float[][] uv = {{u, v}, {u, v + height}, {u + width, v + height}, {u + width, v}};
        for (int i = 0; i < 4; i++) {
            int k = flip ? 3 - i : i;
            vertex(pose, out, light, p[k][0], p[k][1], p[k][2], uv[k][0], uv[k][1], n[0], n[1], n[2], shade);
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, int light, float x, float y, float z, float u, float v,
                               float nx, float ny, float nz, float shade) {
        int grey = Math.round(Math.clamp(shade, 0f, 1f) * 255f);
        out.addVertex(pose, x, y, z).setColor(0xFF000000 | grey << 16 | grey << 8 | grey).setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
