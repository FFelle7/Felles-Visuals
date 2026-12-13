package dev.felle.visuals.cosmetics;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The outline of the worn cosmetics for the aura, as flat quads in the aura's model space. A thickness turns a quad
 * (or a segment, a quad with two equal corners) into a rounded solid. Read by aura.fsh through {@link AuraPoseTexture}.
 * Pure geometry: no allocation after construction, and quads beyond {@link #MAX} are dropped.
 */
final class AuraSilhouette {
    static final int MAX = 80;
    private final float[] corners = new float[MAX * 12];
    private final float[] thickness = new float[MAX];
    private final Vector3f scratch = new Vector3f();
    private int count;

    void clear() { count = 0; }

    int count() { return count; }

    float corner(int quad, int corner, int axis) { return corners[quad * 12 + corner * 3 + axis]; }

    float thickness(int quad) { return thickness[quad]; }

    void quad(Matrix4f toModel, float[] a, float[] b, float[] c, float[] d, float radius) {
        if (count >= MAX) return;
        put(toModel, 0, a);
        put(toModel, 1, b);
        put(toModel, 2, c);
        put(toModel, 3, d);
        thickness[count++] = Math.max(0f, radius);
    }

    void segment(Matrix4f toModel, float[] a, float[] b, float radius) { quad(toModel, a, b, b, a, radius); }

    /** An imported hat from its eight-sided cuts (see {@code HatMesh.profile}): the walls between them and both ends. */
    void profile(Matrix4f toModel, float[][] cuts) {
        float[][] below = null;
        for (int level = 0; level < cuts.length; level++) {
            float[][] ring = octagon(cuts[level]);
            if (below != null) for (int i = 0; i < 8; i++) quad(toModel, below[i], below[(i + 1) % 8], ring[(i + 1) % 8], ring[i], 0f);
            if (level == 0 || level == cuts.length - 1) {
                quad(toModel, ring[0], ring[1], ring[2], ring[3], 0f);
                quad(toModel, ring[0], ring[3], ring[4], ring[7], 0f);
                quad(toModel, ring[4], ring[5], ring[6], ring[7], 0f);
            }
            below = ring;
        }
    }

    /** The corners where neighbouring sides of the eight-sided cut meet. */
    private static float[][] octagon(float[] cut) {
        float[][] corners = new float[8][];
        float d = 0.70710678f;
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            float here = cut[1 + i], next = cut[1 + (i + 1) % 8];
            float along = (next - here * d) / d;
            corners[i] = new float[] {here * cos - along * sin, cut[0], here * sin + along * cos};
        }
        return corners;
    }

    private void put(Matrix4f toModel, int corner, float[] p) {
        toModel.transformPosition(scratch.set(p[0], p[1], p[2]));
        int at = count * 12 + corner * 3;
        corners[at] = scratch.x;
        corners[at + 1] = scratch.y;
        corners[at + 2] = scratch.z;
    }

    // ------------------------------------------------------------------ cosmetic shapes

    /** The cloth cloak: two columns of strips, two cloth rows high each. */
    void cloth(Matrix4f toModel, ClothSim sim) {
        int[] columns = {0, ClothSim.COLUMNS / 2, ClothSim.COLUMNS - 1};
        for (int row = 0; row < ClothSim.ROWS - 1; row += 2) {
            int next = Math.min(row + 2, ClothSim.ROWS - 1);
            for (int half = 0; half < 2; half++) {
                int left = columns[half], right = columns[half + 1];
                quad(toModel, point(sim, left, row), point(sim, right, row), point(sim, right, next), point(sim, left, next), 0f);
            }
        }
    }

    private static float[] point(ClothSim sim, int column, int row) {
        return new float[] {sim.x(column, row), sim.y(column, row), sim.z(column, row)};
    }

    /** Both bat wings: the membrane as a fan from the hub round its outline, the arm bone and the wrist claw. */
    void wings(Matrix4f toModel, WingSkeleton wing) {
        float[][] outline = new float[17][];
        for (int i = 0; i <= 4; i++) outline[i] = wing.leadingEdge(i / 4f);
        for (int scallop = 0; scallop < 3; scallop++)
            for (int i = 1; i <= 4; i++) outline[4 + scallop * 4 + i] = wing.scallop(scallop, i / 4f);
        float[] hub = wing.point(WingSkeleton.HUB), wrist = wing.point(WingSkeleton.WRIST);
        for (int side = -1; side <= 1; side += 2) {
            float[] mirroredHub = Vec.mirror(hub, side);
            for (int i = 0; i + 2 < outline.length; i += 2) {
                quad(toModel, mirroredHub, Vec.mirror(outline[i], side), Vec.mirror(outline[i + 1], side), Vec.mirror(outline[i + 2], side), 0f);
            }
            segment(toModel, mirroredHub, Vec.mirror(wrist, side), 0.035f);
            if (wing.shape.claw) segment(toModel, Vec.mirror(wrist, side), Vec.mirror(wing.point(WingSkeleton.CLAW), side), 0.012f);
        }
    }
}
