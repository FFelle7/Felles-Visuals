package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.weather.WeatherController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/**
 * A banded headpiece with depth: a chamfered strip around the head, an ornament at the back (cut gem,
 * moon medallion or knot) and two swallowtail tails hanging from it. Nothing sticks out to the side.
 * Coordinates are head-local: y is down from the neck, +z is the back of the head.
 */
public final class BandanaRenderer {
    static final float TOP = -0.455f, BOTTOM = -0.325f, OUTER = 0.292f, INNER = 0.276f, CHAMFER = 0.06f, KNOT_Y = -0.39f;
    /** How far the band rises over the ears: it dips a little at the forehead and the knot, like cloth tied on. */
    private static final float BEND = 0.024f;
    /** Corner arcs, in segments: the band wraps round the head instead of folding over hard edges. */
    private static final int CORNER_STEPS = 4;
    private BandanaRenderer() {}

    public static boolean shouldRender(AvatarRenderState state) {
        if (CosmeticLoadout.hidden(state, CosmeticCategory.HEADBAND)) return false;
        var settings = CosmeticLoadout.of(state, FellesVisualsClient.settings());
        return settings.bandanaEnabled && !settings.hideHeadbands && !CosmeticCatalog.retiredHeadband(settings.bandanaPattern)
            && !CosmeticCatalog.concealedSet(settings, settings.bandanaPattern)
            && OfflineAvatar.wears(state) && !state.isInvisible;
    }

    /** How the air streams past the head, smoothed: lift raises the tails backward, side pushes them across. */
    private static float lift, side, gust;
    private static long lastAirNanos;

    /**
     * Wind and your own movement blow the tails: walking into still air lifts them back, a crosswind pushes them
     * sideways, and the stronger the air the faster they flutter. Measured in head space from the head's yaw.
     */
    private static void updateAir(AvatarRenderState state) {
        long now = System.nanoTime();
        float dt = lastAirNanos == 0 ? 0f : Math.min(0.1f, (now - lastAirNanos) / 1e9f);
        lastAirNanos = now;
        var player = Minecraft.getInstance().player;
        if (player == null || dt <= 0f) return;
        var settings = FellesVisualsClient.settings();
        float windScale = 4f * settings.clothWindResponse, moveScale = settings.clothMovementResponse;
        float airX = WeatherController.windX() * windScale - (float) (player.getX() - player.xo) * 20f * moveScale;
        float airZ = WeatherController.windZ() * windScale - (float) (player.getZ() - player.zo) * 20f * moveScale;
        float yaw = (float) Math.toRadians(state.bodyRot + state.yRot);
        float forwardX = (float) -Math.sin(yaw), forwardZ = (float) Math.cos(yaw);
        float back = -(airX * forwardX + airZ * forwardZ), across = airX * forwardZ - airZ * forwardX;
        float speed = (float) Math.hypot(airX, airZ);
        float k = 1f - (float) Math.exp(-dt * 4f);
        lift += (Math.clamp(back * 0.22f + Math.abs(across) * 0.1f, -0.25f, 1.2f) - lift) * k;
        side += (Math.clamp(across * 0.08f, -0.45f, 0.45f) - side) * k;
        gust += (Math.min(1f, speed / 6f) - gust) * k;
    }

    /** The band and its tails for the aura outline, with the same shapes {@link #submit} draws. */
    static void silhouette(AuraSilhouette out, org.joml.Matrix4f head, CosmeticStyle style, float t) {
        float top = TOP - BEND, o = OUTER;
        float[] a = Vec.of(-o, top, -o), b = Vec.of(o, top, -o), c = Vec.of(o, top, o), d = Vec.of(-o, top, o);
        float[] e = Vec.of(-o, BOTTOM, -o), f = Vec.of(o, BOTTOM, -o), g = Vec.of(o, BOTTOM, o), h = Vec.of(-o, BOTTOM, o);
        out.quad(head, a, b, f, e, 0f);
        out.quad(head, b, c, g, f, 0f);
        out.quad(head, c, d, h, g, 0f);
        out.quad(head, d, a, e, h, 0f);
        if (style == CosmeticStyle.ECLIPSE || style == CosmeticStyle.AURORA) {
            tailOutline(out, head, 0, t, -0.008f, -0.046f, 0.27f, 0.05f);
            tailOutline(out, head, 1, t, 0.008f, 0.042f, 0.31f, 0.05f);
            return;
        }
        float length = style == CosmeticStyle.PRISMATIC ? 0.2f : 0.24f;
        float width = style == CosmeticStyle.GALAXY || style == CosmeticStyle.STORM ? 0.058f : 0.05f;
        tailOutline(out, head, 0, t, -0.012f, -0.03f, length, width);
        tailOutline(out, head, 1, t, 0.012f, 0.036f, length * 0.87f, width * 0.92f);
    }

    private static void tailOutline(AuraSilhouette out, org.joml.Matrix4f head, int index, float t, float rootX, float endX, float length, float width) {
        float[] middle = tailCentre(index, 0.5f, t, rootX, endX, length);
        out.segment(head, tailCentre(index, 0f, t, rootX, endX, length), middle, width * 0.45f);
        out.segment(head, middle, tailCentre(index, 1f, t, rootX, endX, length), width * 0.4f);
    }

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state) {
        // The air is measured from your own movement; other players' bands keep the last smoothed values.
        if (OfflineAvatar.isYou(state)) updateAir(state);
        var settings = CosmeticLoadout.of(state, FellesVisualsClient.settings());
        CosmeticStyle style = CosmeticStyle.of(settings.bandanaPattern);
        int tint = style.surfaceTint(settings.bandanaColor), glow = style.glow(settings.bandanaColor);
        float t = FxWriter.seconds();
        collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> {
            SurfaceWriter writer = new SurfaceWriter(p, out, light);
            band(writer.material(style, SurfaceWriter.BAND, tint));
            if (style == CosmeticStyle.ECLIPSE) {
                // Polished round rails along the top and bottom edges.
                tube(writer, TOP + 0.006f, 0.011f, 0f);
                tube(writer, BOTTOM - 0.006f, 0.011f, 1f);
            }
            ornament(writer, style, tint);
            if (style == CosmeticStyle.PRISMATIC) cornerCrystals(writer.material(style, SurfaceWriter.GEM, tint));
            writer.material(style, SurfaceWriter.TAIL, tint);
            tails(writer, style, t);
        });
        if (style != CosmeticStyle.SOLID) {
            boolean aura = settings.bandanaAura;
            collector.submitCustomGeometry(pose, CosmeticPipelines.FX, (p, out) -> BandanaEffects.emit(new FxWriter(p, out), style, glow, t, aura));
        }
    }

    /** Eclipse hangs two long ribbons in a V from its medallion, prismatic two crystal shards, the rest two cloth tails. */
    private static void tails(SurfaceWriter writer, CosmeticStyle style, float t) {
        if (style == CosmeticStyle.ECLIPSE || style == CosmeticStyle.AURORA) {
            hangingTail(writer, 0, t, -0.008f, -0.046f, 0.27f, 0.05f, false);
            hangingTail(writer, 1, t, 0.008f, 0.042f, 0.31f, 0.05f, false);
            return;
        }
        boolean shards = style == CosmeticStyle.PRISMATIC;
        float length = shards ? 0.2f : 0.24f, width = style == CosmeticStyle.GALAXY || style == CosmeticStyle.STORM ? 0.058f : 0.05f;
        hangingTail(writer, 0, t, -0.012f, -0.03f, length, width, shards);
        hangingTail(writer, 1, t, 0.012f, 0.036f, length * 0.87f, width * 0.92f, shards);
    }

    /** A polished round rail running round the band (Eclipse); its uv c (0 or 1) reads as chrome in the shader. */
    private static void tube(SurfaceWriter writer, float y, float thickness, float c) {
        int around = 8;
        float radius = OUTER + 0.004f;
        float[][] path = outline(radius);
        float s = -(radius - CHAMFER);
        for (int i = 0; i < path.length; i++) {
            int j = (i + 1) % path.length;
            float length = (float) Math.hypot(path[j][0] - path[i][0], path[j][1] - path[i][1]);
            float yi = y + bend(path[i][0]), yj = y + bend(path[j][0]);
            for (int k = 0; k < around; k++) {
                double a0 = k * Math.PI * 2 / around, a1 = (k + 1) * Math.PI * 2 / around;
                float[][][] corners = {tubePoint(path[i], yi, thickness, a0), tubePoint(path[j], yj, thickness, a0),
                    tubePoint(path[j], yj, thickness, a1), tubePoint(path[i], yi, thickness, a1)};
                float[] along = {s, s + length, s + length, s};
                for (int q = 0; q < 4; q++) writer.vertex(corners[q][0], along[q], c, corners[q][1], 1f);
            }
            s += length;
        }
    }

    /** A point on the tube round the band's outline and its outward normal; angle 0 faces away from the head. */
    private static float[][] tubePoint(float[] corner, float y, float r, double angle) {
        float length = (float) Math.hypot(corner[0], corner[1]);
        float ox = corner[0] / length, oz = corner[1] / length;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        return new float[][] {Vec.of(corner[0] + ox * r * cos, y - r * sin, corner[1] + oz * r * cos), Vec.of(ox * cos, -sin, oz * cos)};
    }

    /** Prismatic: a small crystal point growing out of each back corner of the band. */
    private static void cornerCrystals(SurfaceWriter writer) {
        float x = OUTER - CHAMFER, size = 0.014f;
        for (int sx : new int[] {-1, 1}) {
            for (float edgeY : new float[] {TOP, BOTTOM}) {
                float up = edgeY == TOP ? -1f : 1f, y = edgeY + bend(x);
                float[] base = Vec.of(sx * x, y, OUTER);
                float[] apex = Vec.of(sx * (x + 0.026f), y + up * 0.032f, OUTER + 0.018f);
                float[][] square = {Vec.of(base[0] - size, y, OUTER), Vec.of(base[0], y - size, OUTER),
                    Vec.of(base[0] + size, y, OUTER), Vec.of(base[0], y + size, OUTER)};
                for (int i = 0; i < 4; i++) {
                    writer.triangle(apex, square[i], square[(i + 1) % 4], new float[] {0.5f, 0.5f, 0f, 0f, 1f, 0f}, 0.25f + 0.2f * i);
                }
            }
        }
    }

    /** A point on the centre line of a hanging tail, for effects that follow the cloth. */
    static float[] tailPoint(CosmeticStyle style, int index, float u, float t) {
        float length = (style == CosmeticStyle.PRISMATIC ? 0.2f : 0.24f) * (index == 0 ? 1f : 0.87f);
        float rootX = index == 0 ? -0.012f : 0.012f, endX = index == 0 ? -0.03f : 0.036f;
        return tailCentre(index, u, t, rootX, endX, length);
    }

    private static float[] tailCentre(int index, float u, float t, float rootX, float endX, float length) {
        float sway = 0.008f * (float) Math.sin(t * 1.7f + index * 1.9f) * u;
        // The tail bends back as a smooth arc: angle grows along it, total `bendAngle` at the tip. A ripple runs
        // down the cloth, quicker and larger the stronger the air.
        float ripple = (0.05f + 0.22f * gust) * (float) Math.sin(t * (3f + 7f * gust) + index * 1.9f - u * 4f);
        float bendAngle = Math.max(0f, lift) + 0.06f + ripple;
        float along, out;
        if (Math.abs(bendAngle) < 1e-3f) { along = u; out = 0.5f * bendAngle * u * u; }
        else { along = (float) Math.sin(bendAngle * u) / bendAngle; out = (1f - (float) Math.cos(bendAngle * u)) / bendAngle; }
        float z = OUTER + 0.004f - index * 0.002f + 0.012f * u + length * out + 0.006f * (float) Math.sin(t * 1.3f + index) * u;
        float x = rootX + (endX - rootX) * u + sway + length * along * (float) Math.sin(side) * u;
        return Vec.of(x, KNOT_Y + 0.045f + length * along, z);
    }

    /**
     * The band's outline seen from above, as (x, z) pairs starting at the back left: straight runs over each face
     * joined by rounded corners. Every radius shares the corner centres, so outlines at different radii line up.
     */
    static float[][] outline(float a) {
        float centre = OUTER - CHAMFER, r = a - centre;
        float[][] centres = {{centre, centre}, {centre, -centre}, {-centre, -centre}, {-centre, centre}};
        float[][] points = new float[4 * (CORNER_STEPS + 1)][];
        int n = 0;
        points[n++] = new float[] {-centre, a};
        for (int corner = 0; corner < 4; corner++) {
            double start = Math.PI / 2 - corner * Math.PI / 2;
            for (int k = 0; k <= CORNER_STEPS; k++) {
                if (corner == 3 && k == CORNER_STEPS) break;
                double angle = start - k * (Math.PI / 2) / CORNER_STEPS;
                points[n++] = new float[] {centres[corner][0] + r * (float) Math.cos(angle), centres[corner][1] + r * (float) Math.sin(angle)};
            }
        }
        return points;
    }

    /** Height offset of the band at x (negative is up): level at the centre of the back and front, raised at the sides. */
    static float bend(float x) {
        float f = Math.min(1f, Math.abs(x) / OUTER);
        return -BEND * f * f;
    }

    private static void band(SurfaceWriter writer) {
        float[][] outer = outline(OUTER), inner = outline(INNER);
        float s = -(OUTER - CHAMFER);
        for (int i = 0; i < outer.length; i++) {
            int j = (i + 1) % outer.length;
            float length = (float) Math.hypot(outer[j][0] - outer[i][0], outer[j][1] - outer[i][1]);
            float bi = bend(outer[i][0]), bj = bend(outer[j][0]);
            float[] a = Vec.of(outer[i][0], TOP + bi, outer[i][1]), b = Vec.of(outer[j][0], TOP + bj, outer[j][1]);
            float[] c = Vec.of(outer[j][0], BOTTOM + bj, outer[j][1]), d = Vec.of(outer[i][0], BOTTOM + bi, outer[i][1]);
            writer.quad(a, b, c, d, new float[] {s, 0, s + length, 0, s + length, 1, s, 1}, 1f);
            // Thin rims above and below give the cloth its thickness.
            for (float y : new float[] {TOP, BOTTOM}) {
                float edge = y == TOP ? 0.02f : 0.98f;
                writer.quad(Vec.of(inner[i][0], y + bi, inner[i][1]), Vec.of(inner[j][0], y + bj, inner[j][1]), Vec.of(outer[j][0], y + bj, outer[j][1]),
                    Vec.of(outer[i][0], y + bi, outer[i][1]), new float[] {s, edge, s + length, edge, s + length, edge, s, edge}, 0f);
            }
            s += length;
        }
    }

    private static void ornament(SurfaceWriter writer, CosmeticStyle style, int tint) {
        // Thornrose and Black Velvet tie the band with a rose: the blossom's two cards, cut into rose petals by the shader.
        if (style == CosmeticStyle.THORNROSE || style == CosmeticStyle.BLACK_VELVET) blossom(writer.material(style, SurfaceWriter.GEM, tint));
        else if (style == CosmeticStyle.DIVINE_GOLD || style == CosmeticStyle.CELESTIAL_DIAMOND || style == CosmeticStyle.SPECTRAL_SILVER
                || style == CosmeticStyle.BLOODMOON || style == CosmeticStyle.DARKNESS || style == CosmeticStyle.PRISMATIC || style == CosmeticStyle.FIRE
                || style == CosmeticStyle.STORM || style == CosmeticStyle.AURORA || style == CosmeticStyle.NEON || (style.id >= 15 && style.id <= 22)) {
            gem(writer.material(style, SurfaceWriter.GEM, tint));
            if (style == CosmeticStyle.PRISMATIC) starPoints(writer);
            if (style == CosmeticStyle.STORM || style == CosmeticStyle.NEON) frame(writer);
        }
        else if (style == CosmeticStyle.SAKURA) blossom(writer.material(style, SurfaceWriter.GEM, tint));
        else if (style == CosmeticStyle.ECLIPSE) medallion(writer.material(style, SurfaceWriter.GEM, tint));
        // Galaxy keeps its band's spiral uncovered and ties its ribbon in a rosette just below it.
        else if (style == CosmeticStyle.GALAXY) rosette(writer.material(style, SurfaceWriter.TAIL, tint));
        else knot(writer.material(style, SurfaceWriter.BAND, tint));
    }

    /** A cut rhombus stone: four crown facets around the apex inside a sloped bezel. */
    private static void gem(SurfaceWriter writer) {
        float z = OUTER + 0.008f;
        float[][] crown = rhombus(0.04f, 0.052f, z), bezel = rhombus(0.052f, 0.068f, z - 0.007f);
        float[] apex = Vec.of(0f, KNOT_Y, z + 0.026f);
        float[] facets = {0.95f, 0.5f, 0.2f, 0.7f};
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            writer.triangle(apex, crown[i], crown[j], new float[] {0.5f, 0.5f, 0f, 0f, 1f, 0f}, facets[i]);
            writer.quad(crown[i], bezel[i], bezel[j], crown[j], new float[] {0, 0, 0, 1, 1, 1, 1, 0}, 0.35f + 0.15f * i);
        }
    }

    /**
     * Sakura: a cherry blossom at the knot. Two stacked cards (uv -1..1, the shade tells the layers apart) that the
     * shader cuts into five notched petals each, the upper one smaller and turned, so the flower has depth.
     */
    private static void blossom(SurfaceWriter writer) {
        for (int layer = 0; layer < 2; layer++) {
            float half = layer == 0 ? 0.082f : 0.052f, z = OUTER + 0.01f + layer * 0.009f;
            writer.quad(Vec.of(-half, KNOT_Y - half, z), Vec.of(half, KNOT_Y - half, z), Vec.of(half, KNOT_Y + half, z), Vec.of(-half, KNOT_Y + half, z),
                new float[] {-1, -1, 1, -1, 1, 1, -1, 1}, layer == 0 ? 0.3f : 0.9f);
        }
    }

    /** Storm: a raised silver frame around the gem (uv.x = 1 reads as silver in the shader). */
    private static void frame(SurfaceWriter writer) {
        float z = OUTER + 0.006f;
        float[][] inner = rhombus(0.054f, 0.07f, z), outer = rhombus(0.068f, 0.086f, z - 0.004f);
        float[] uv = {1f, 0f, 1f, 0f, 1f, 0f, 1f, 0f};
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            writer.quad(inner[i], outer[i], outer[j], inner[j], uv, 0.6f);
        }
    }

    /** Galaxy: a pleated ribbon rosette below the band's spiral, the tails hanging from it. */
    private static void rosette(SurfaceWriter writer) {
        int pleats = 14;
        float radius = 0.034f, y = BOTTOM + 0.012f, z = OUTER + 0.01f;
        float[] centre = Vec.of(0f, y, z + 0.008f);
        for (int i = 0; i < pleats; i++) {
            double a0 = i * Math.PI * 2 / pleats, a1 = (i + 1) * Math.PI * 2 / pleats;
            float r0 = radius * (i % 2 == 0 ? 1f : 0.86f), r1 = radius * (i % 2 == 0 ? 0.86f : 1f);
            float[] p0 = Vec.of(r0 * (float) Math.cos(a0), y + r0 * (float) Math.sin(a0), z);
            float[] p1 = Vec.of(r1 * (float) Math.cos(a1), y + r1 * (float) Math.sin(a1), z);
            float c = i % 2 == 0 ? 0.3f : 0.7f;
            writer.triangle(centre, p0, p1, new float[] {0f, 0.5f, 0.1f, c, 0.1f, c}, 1f);
        }
    }

    /** Prismatic: long crystal points out of the gem's four tips, turning it into a four-point star. */
    private static void starPoints(SurfaceWriter writer) {
        float z = OUTER + 0.008f;
        float[][] directions = {{0f, -1f, 0.045f}, {1f, 0f, 0.04f}, {0f, 1f, 0.065f}, {-1f, 0f, 0.04f}};
        for (int i = 0; i < directions.length; i++) {
            float dx = directions[i][0], dy = directions[i][1], reach = directions[i][2];
            float[] tip = Vec.of(dx * (0.052f + reach), KNOT_Y + dy * (0.068f + reach), z + 0.006f);
            float[] left = Vec.of(dx * 0.044f - dy * 0.012f, KNOT_Y + dy * 0.058f + dx * 0.012f, z);
            float[] right = Vec.of(dx * 0.044f + dy * 0.012f, KNOT_Y + dy * 0.058f - dx * 0.012f, z);
            float[] ridge = Vec.of(dx * 0.05f, KNOT_Y + dy * 0.064f, z + 0.012f);
            writer.triangle(tip, left, ridge, new float[] {0.5f, 0.5f, 0f, 0f, 1f, 0f}, 0.9f);
            writer.triangle(tip, ridge, right, new float[] {0.5f, 0.5f, 0f, 0f, 1f, 0f}, 0.4f);
        }
    }

    private static float[][] rhombus(float halfWidth, float halfHeight, float z) {
        return new float[][] {Vec.of(0f, KNOT_Y - halfHeight, z), Vec.of(halfWidth, KNOT_Y, z), Vec.of(0f, KNOT_Y + halfHeight, z), Vec.of(-halfWidth, KNOT_Y, z)};
    }

    /** A domed disc with a raised rim; the crescent itself is light drawn by {@link BandanaEffects}. */
    private static void medallion(SurfaceWriter writer) {
        int sides = 18;
        float radius = 0.052f, z = OUTER + 0.009f;
        float[] centre = Vec.of(0f, KNOT_Y, z + 0.004f);
        for (int i = 0; i < sides; i++) {
            double a0 = i * Math.PI * 2 / sides, a1 = (i + 1) * Math.PI * 2 / sides;
            float[] p0 = Vec.of(radius * (float) Math.cos(a0), KNOT_Y + radius * (float) Math.sin(a0), z);
            float[] p1 = Vec.of(radius * (float) Math.cos(a1), KNOT_Y + radius * (float) Math.sin(a1), z);
            writer.triangle(centre, p0, p1, new float[] {0f, 0f, 1f, 0f, 1f, 0f}, 0.5f);
            float[] b0 = Vec.of(p0[0], p0[1], OUTER), b1 = Vec.of(p1[0], p1[1], OUTER);
            writer.quad(p0, b0, b1, p1, new float[] {1, 0, 1, 0, 1, 0, 1, 0}, 0.5f);
        }
    }

    /** A gathered knot of the band's own cloth. */
    private static void knot(SurfaceWriter writer) {
        float x = 0.036f, top = KNOT_Y - 0.042f, bottom = KNOT_Y + 0.042f, z0 = OUTER, z1 = OUTER + 0.022f;
        writer.quad(Vec.of(-x, top, z1), Vec.of(x, top, z1), Vec.of(x, bottom, z1), Vec.of(-x, bottom, z1), new float[] {-x, 0, x, 0, x, 1, -x, 1}, 1f);
        for (int sign : new int[] {-1, 1}) {
            float edge = x * sign;
            writer.quad(Vec.of(edge, top, z0), Vec.of(edge, top, z1), Vec.of(edge, bottom, z1), Vec.of(edge, bottom, z0), new float[] {0, 0, 0.02f, 0, 0.02f, 1, 0, 1}, 1f);
        }
        writer.quad(Vec.of(-x, top, z0), Vec.of(x, top, z0), Vec.of(x, top, z1), Vec.of(-x, top, z1), new float[] {-x, 0.02f, x, 0.02f, x, 0.02f, -x, 0.02f}, 0f);
    }

    /** A tail hanging from the ornament, swaying slightly, its end cut into a swallowtail or, as a shard, a point. */
    private static void hangingTail(SurfaceWriter writer, int index, float t, float rootX, float endX, float length, float width, boolean shard) {
        int steps = 8;
        float[][][] rows = new float[steps + 1][][];
        for (int i = 0; i <= steps; i++) {
            float u = i / (float) steps;
            float[] c = tailCentre(index, u, t, rootX, endX, length);
            float half = shard ? width * 0.5f * (float) Math.pow(1f - u, 0.7) : width * (1f - 0.12f * u) * 0.5f;
            float notch = i == steps && !shard ? Math.min(0.022f, length / steps * 0.75f) : 0f;
            rows[i] = new float[][] {Vec.of(c[0] - half, c[1], c[2]), Vec.of(c[0], c[1] - notch, c[2] + 0.001f), Vec.of(c[0] + half, c[1], c[2])};
        }
        strip(writer, rows, length);
    }

    /** Two columns of quads between rows of (edge, centre, edge) points; uv is (along in blocks, across). */
    private static void strip(SurfaceWriter writer, float[][][] rows, float length) {
        int steps = rows.length - 1;
        for (int i = 0; i < steps; i++) {
            float s0 = length * i / steps, s1 = length * (i + 1) / steps;
            for (int col = 0; col < 2; col++) {
                float c0 = col * 0.5f, c1 = c0 + 0.5f;
                writer.quad(rows[i][col], rows[i][col + 1], rows[i + 1][col + 1], rows[i + 1][col], new float[] {s0, c0, s0, c1, s1, c1, s1, c0}, 1f);
            }
        }
    }
}
