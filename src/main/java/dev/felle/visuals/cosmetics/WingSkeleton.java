package dev.felle.visuals.cosmetics;

import java.util.ArrayList;
import java.util.List;

/**
 * One bat wing in wing space: x outward from the spine, y down from the shoulder line, z away from the back.
 * A hub at the shoulder carries the arm (to a raised wrist claw, then out to the tip) and three fingers whose
 * tips end the scalloped trailing edge. Proportions follow the reference art: span ~1.1 blocks, drooping tip.
 */
final class WingSkeleton {
    static final int ROOT = 0, HUB = 1, WRIST = 2, TIP = 3, F1 = 4, F2 = 5, F3 = 6, CLAW = 7;

    /**
     * A silhouette: the rest points, how far each trailing-edge arc is pulled toward the hub (negative bulges
     * it outward into a rounded lobe), how much the leading finger bows, and whether the wrist carries a claw.
     */
    enum Shape {
        /** The classic bat wing: drooping tip, three scallops. */
        BAT(new float[][] {
            {0.035f, 0.05f, -0.075f}, {0.13f, 0.015f, 0.0f}, {0.41f, -0.085f, 0.03f}, {1.04f, 0.21f, 0.10f},
            {0.64f, 0.43f, 0.07f}, {0.36f, 0.43f, 0.04f}, {0.11f, 0.40f, 0.012f}, {0.385f, -0.155f, 0.035f},
        }, new float[] {0.33f, 0.30f, 0.27f}, 0.035f, true),
        /** Tall dragon wings: a high wrist, a long reach and deep scallops between long finger points. */
        DRAGON(new float[][] {
            {0.035f, 0.05f, -0.075f}, {0.13f, 0.0f, 0.0f}, {0.40f, -0.36f, 0.035f}, {1.22f, -0.16f, 0.12f},
            {0.98f, 0.50f, 0.09f}, {0.56f, 0.76f, 0.05f}, {0.15f, 0.56f, 0.014f}, {0.36f, -0.46f, 0.04f},
        }, new float[] {0.40f, 0.36f, 0.30f}, 0.07f, true),
        /** Rounded fairy wings: a broad upper lobe over a hanging lower one, every edge a soft outward curve. */
        PETAL(new float[][] {
            {0.035f, 0.05f, -0.075f}, {0.12f, 0.02f, 0.0f}, {0.42f, -0.44f, 0.03f}, {1.06f, -0.40f, 0.11f},
            {0.96f, 0.20f, 0.09f}, {0.52f, 0.84f, 0.05f}, {0.13f, 0.50f, 0.012f}, {0.42f, -0.44f, 0.03f},
        }, new float[] {-0.30f, -0.10f, -0.34f}, 0.10f, false),
        /** Hard-light blades: straight edges swept up and back to a sharp point. */
        BLADE(new float[][] {
            {0.035f, 0.05f, -0.075f}, {0.13f, 0.0f, 0.0f}, {0.36f, -0.20f, 0.03f}, {1.30f, -0.46f, 0.13f},
            {0.92f, 0.10f, 0.08f}, {0.66f, 0.50f, 0.05f}, {0.17f, 0.58f, 0.014f}, {0.36f, -0.20f, 0.03f},
        }, new float[] {0.07f, 0.10f, 0.12f}, 0.0f, false),
        /** Sweeping arched bat wings: higher wrist arch, wide reach and clean cape clearance. */
        COSMIC(new float[][] {
            {0.06f, 0.035f, -0.065f}, {0.17f, 0.005f, 0.005f}, {0.49f, -0.17f, 0.035f}, {1.26f, 0.14f, 0.11f},
            {0.82f, 0.39f, 0.07f}, {0.50f, 0.40f, 0.042f}, {0.24f, 0.36f, 0.018f}, {0.49f, -0.17f, 0.035f},
        }, new float[] {0.37f, 0.34f, 0.28f}, 0.062f, false);

        final float[][] rest;
        final float[] pull;
        final float bow;
        final boolean claw;
        private WingSkeleton restPose;

        Shape(float[][] rest, float[] pull, float bow, boolean claw) {
            this.rest = rest;
            this.pull = pull;
            this.bow = bow;
            this.claw = claw;
        }

        /** The unflapped wing, for patterns and distances that must not move with the beat. */
        WingSkeleton restPose() {
            if (restPose == null) restPose = new WingSkeleton(Double.NaN, this);
            return restPose;
        }

        static Shape of(CosmeticStyle style) {
            return switch (style) {
                case AURORA -> DRAGON;
                case SAKURA -> PETAL;
                case NEON -> BLADE;
                case GALAXY -> COSMIC;
                default -> BAT;
            };
        }
    }

    /** Trailing-edge scallops, from the tip inward. */
    private static final int[][] SCALLOPS = {{TIP, F1}, {F1, F2}, {F2, F3}};
    /** Bones that bound the membrane, as point pairs. */
    private static final int[][] FRAME = {{HUB, WRIST}, {WRIST, TIP}, {HUB, F1}, {HUB, F2}, {HUB, F3}};

    final Shape shape;
    final float[][] p;
    /** Unit normal of the wing plane, pointing away from the back. */
    final float[] planeNormal;
    /** Flap phase in radians; NaN holds the rest pose. */
    private final double phase;

    private WingSkeleton(double phase, Shape shape) {
        this.phase = phase;
        this.shape = shape;
        float[][] rest = shape.rest;
        p = new float[rest.length][];
        for (int i = 0; i < rest.length; i++) p[i] = i == ROOT ? rest[i].clone() : place(rest[i]);
        float[] n = Vec.normal(p[HUB], p[F2], p[TIP]);
        planeNormal = n[2] < 0 ? Vec.scale(n, -1f) : n;
    }

    /** Carries a rest-pose point along with the flap, so effects and patterns stay attached to the wing. */
    float[] place(float[] rest) {
        float[] hub = shape.rest[HUB];
        float dx = rest[0] - hub[0], dy = rest[1] - hub[1], dz = rest[2] - hub[2];
        float a = 0f, b = 0f;
        if (!Double.isNaN(phase)) {
            // The wrist leads the outer fingers through the reversal. A shallow recovery
            // rolls the trailing edge back before the next high, tucked crest.
            double local = phase - 0.48 * Math.max(0f, dx) - 0.15 * Math.max(0f, dy);
            double beat = 0.5 - 0.5 * Math.cos(local - 0.14 * Math.sin(local));
            float amplitude = shape == Shape.BAT ? 1f : shape == Shape.COSMIC ? .78f : shape == Shape.DRAGON ? .69f : .45f;
            a = (float) (-.14 + 1.33 * beat) * amplitude;
            b = (float) (.18 + .34 * beat + .10 * Math.sin(local));
            double roll = (.80 - .58 * beat) * amplitude;
            float y = (float) (dy * Math.cos(roll) - dz * Math.sin(roll));
            dz = (float) (dy * Math.sin(roll) + dz * Math.cos(roll));
            dy = y;
        }
        float x1 = dx * (float) Math.cos(a) + dy * (float) Math.sin(a);
        float y1 = -dx * (float) Math.sin(a) + dy * (float) Math.cos(a);
        float x2 = x1 * (float) Math.cos(b) - dz * (float) Math.sin(b);
        float z2 = x1 * (float) Math.sin(b) + dz * (float) Math.cos(b);
        return Vec.of(hub[0] + x2, hub[1] + y1, hub[2] + z2);
    }

    float[] place(float x, float y, float z) { return place(Vec.of(x, y, z)); }

    /** The wing at a moment of its slow, eased beat. */
    static WingSkeleton at(double seconds) { return at(seconds, Shape.BAT); }

    static WingSkeleton at(double seconds, Shape shape) { return new WingSkeleton(seconds * Math.PI, shape); }

    static WingSkeleton rest() { return Shape.BAT.restPose(); }

    float[] point(int index) { return p[index]; }

    /** A point on a trailing-edge scallop, 0 at the outer finger and 1 at the inner one. */
    float[] scallop(int index, float t) {
        float[] a = p[SCALLOPS[index][0]], c = p[SCALLOPS[index][1]];
        float[] mid = Vec.lerp(a, c, 0.5f);
        float[] control = Vec.lerp(mid, p[HUB], shape.pull[index]);
        // Preserve the curve in the moving membrane plane.
        return Vec.bezier(a, control, c, t);
    }

    /** The outline of each of the three membrane panels, all fanning around the hub. */
    List<float[]> panel(int index, int samples) {
        List<float[]> edge = new ArrayList<>();
        if (index == 0) {
            for (int i = 0; i < samples; i++) edge.add(leadingEdge(i / (float) samples));
        }
        for (int i = 0; i <= samples; i++) edge.add(scallop(index, i / (float) samples));
        return edge;
    }

    /** The arm's outer finger, bowed slightly upward like the reference. */
    float[] leadingEdge(float t) {
        float[] a = p[WRIST], c = p[TIP];
        float[] control = Vec.lerp(a, c, 0.45f);
        control[1] -= shape.bow;
        return Vec.bezier(a, control, c, t);
    }

    /** Distance in the wing plane to the nearest framing bone; 0 on a bone. */
    float boneDistance(float[] q) {
        float best = Float.MAX_VALUE;
        for (int[] bone : FRAME) best = Math.min(best, segmentDistance(q, p[bone[0]], p[bone[1]]));
        return best;
    }

    private static float segmentDistance(float[] q, float[] a, float[] b) {
        float abx = b[0] - a[0], aby = b[1] - a[1];
        float t = Math.clamp(((q[0] - a[0]) * abx + (q[1] - a[1]) * aby) / (abx * abx + aby * aby), 0f, 1f);
        float dx = q[0] - (a[0] + abx * t), dy = q[1] - (a[1] + aby * t);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
