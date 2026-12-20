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
        if (SkyCollection.privateStyle(settings.bandanaPattern) && !(OfflineAvatar.isYou(state) && SkyCollection.allowed())) return false;
        if (FounderEffects.special(settings.bandanaPattern) && !(OfflineAvatar.isYou(state) && FounderEffects.allowed())) return false;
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
        if (style.celestial()) {
            tailOutline(out, head, 0, t, -.014f, -.087f, .237f, .068f);
            tailOutline(out, head, 1, t, .014f, .094f, .310f, .071f);
            return;
        }
        if (style == CosmeticStyle.ECLIPSE || style == CosmeticStyle.AURORA) {
            tailOutline(out, head, 0, t, -0.010f, -0.036f, 0.25f, 0.046f);
            tailOutline(out, head, 1, t, 0.010f, 0.034f, 0.29f, 0.046f);
            return;
        }
        if (style == CosmeticStyle.GALAXY || style == CosmeticStyle.BLACK_VELVET) {
            tailOutline(out, head, 0, t, -0.008f, -0.026f, 0.22f, 0.042f);
            tailOutline(out, head, 1, t, 0.008f, 0.028f, 0.205f, 0.040f);
            return;
        }
        float length = style == CosmeticStyle.PRISMATIC ? 0.215f : 0.235f;
        float width = 0.045f;
        tailOutline(out, head, 0, t, -0.010f, -0.028f, length, width);
        tailOutline(out, head, 1, t, 0.010f, 0.032f, length * 0.89f, width * 0.94f);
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
        boolean founder = FounderEffects.FOUNDER.equals(settings.bandanaPattern) && FounderEffects.allowed() && OfflineAvatar.isYou(state);
        int tint = founder ? 0x091732 : style.surfaceTint(settings.bandanaColor), glow = style.glow(settings.bandanaColor);
        float t = FxWriter.seconds();
        pose.pushPose();
        if (!state.headEquipment.isEmpty()) pose.scale(0.92f, 0.92f, 0.92f);
        try {
            if (style.celestial()) {
                if (SkyCollection.allowed()) CelestialMesh.bandana(pose, collector, light, style, settings.bandanaAura);
                return;
            }
            collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> {
                SurfaceWriter writer = new SurfaceWriter(p, out, light);
                band(writer.material(style, SurfaceWriter.BAND, tint));
                ornament(writer, style, tint);
                writer.material(style, SurfaceWriter.TAIL, tint);
                tails(writer, style, t);
            });
        if (founder) collector.submitCustomGeometry(pose, CosmeticPipelines.FX,
            (p, out) -> FounderEffects.band(new FxWriter(p, out), t));
        if (style != CosmeticStyle.SOLID) {
            boolean aura = settings.bandanaAura;
            collector.submitCustomGeometry(pose, CosmeticPipelines.FX, (p, out) -> BandanaEffects.emit(new FxWriter(p, out), style, glow, t, aura));
        }
        } finally {
            pose.popPose();
        }
    }

    /** Eclipse hangs two long ribbons in a V from its medallion, prismatic two crystal shards, the rest two cloth tails. */
    private static void tails(SurfaceWriter writer, CosmeticStyle style, float t) {
        if (style == CosmeticStyle.ECLIPSE || style == CosmeticStyle.AURORA) {
            hangingTail(writer, 0, t, -0.010f, -0.036f, 0.25f, 0.046f, false);
            hangingTail(writer, 1, t, 0.010f, 0.034f, 0.29f, 0.046f, false);
            return;
        }
        if (style == CosmeticStyle.GALAXY || style == CosmeticStyle.BLACK_VELVET) {
            hangingTail(writer, 0, t, -0.008f, -0.026f, 0.22f, style == CosmeticStyle.BLACK_VELVET ? 0.042f : 0.046f, false);
            hangingTail(writer, 1, t, 0.008f, 0.028f, 0.205f, style == CosmeticStyle.BLACK_VELVET ? 0.040f : 0.044f, false);
            return;
        }
        boolean shards = style == CosmeticStyle.PRISMATIC;
        float length = shards ? 0.215f : 0.235f, width = 0.045f;
        hangingTail(writer, 0, t, -0.010f, -0.028f, length, width, shards);
        hangingTail(writer, 1, t, 0.010f, 0.032f, length * 0.89f, width * 0.94f, shards);
    }

    /** A point on the centre line of a hanging tail, for effects that follow the cloth. */
    static float[] tailPoint(CosmeticStyle style, int index, float u, float t) {
        if (style == CosmeticStyle.GALAXY || style == CosmeticStyle.BLACK_VELVET) {
            float length = index == 0 ? 0.22f : 0.205f;
            float rootX = index == 0 ? -0.008f : 0.008f, endX = index == 0 ? -0.026f : 0.028f;
            return tailCentre(index, u, t, rootX, endX, length);
        }
        float length = (style == CosmeticStyle.PRISMATIC ? 0.215f : 0.235f) * (index == 0 ? 1f : 0.89f);
        float rootX = index == 0 ? -0.010f : 0.010f, endX = index == 0 ? -0.028f : 0.032f;
        return tailCentre(index, u, t, rootX, endX, length);
    }

    private static float[] tailCentre(int index, float u, float t, float rootX, float endX, float length) {
        float[] result = new float[3];
        tailCentre(index, u, t, rootX, endX, length, result);
        return result;
    }

    private static void tailCentre(int index, float u, float t, float rootX, float endX, float length, float[] result) {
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
        result[0] = x;
        result[1] = KNOT_Y + 0.045f + length * along;
        result[2] = z;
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
        // Black Velvet wears a compact couture rose cameo nestled cleanly inside the band's height.
        if (style == CosmeticStyle.BLACK_VELVET) velvetCameo(writer.material(style, SurfaceWriter.GEM, tint));
        else if (style == CosmeticStyle.THORNROSE) blossom(writer.material(style, SurfaceWriter.GEM, tint));
        else if (style == CosmeticStyle.ECLIPSE || style == CosmeticStyle.THE_ABYSS || style == CosmeticStyle.DARKNESS)
            medallion(writer.material(style, SurfaceWriter.GEM, tint));
        else if (style == CosmeticStyle.FIRE || style == CosmeticStyle.STORM || style == CosmeticStyle.DIVINE_GOLD
                || style == CosmeticStyle.CELESTIAL_DIAMOND || style == CosmeticStyle.SPECTRAL_SILVER
                || style == CosmeticStyle.ROSE_QUARTZ) {
            SurfaceWriter gemWriter = writer.material(style, SurfaceWriter.GEM, tint);
            tailoredGem(gemWriter);
            sleekFrame(gemWriter);
        } else if (style == CosmeticStyle.PRISMATIC) {
            SurfaceWriter gemWriter = writer.material(style, SurfaceWriter.GEM, tint);
            tailoredGem(gemWriter);
            starPoints(gemWriter);
        } else if (style == CosmeticStyle.BLOODMOON || style == CosmeticStyle.AURORA || style == CosmeticStyle.NEON
                || (style.id >= 15 && style.id <= 22)) {
            gem(writer.material(style, SurfaceWriter.GEM, tint));
            if (style == CosmeticStyle.NEON || style == CosmeticStyle.BLOODMOON) frame(writer);
        } else if (style == CosmeticStyle.SAKURA) blossom(writer.material(style, SurfaceWriter.GEM, tint));
        // Galaxy keeps its band's spiral uncovered and ties its ribbon in a rosette just below it.
        else if (style == CosmeticStyle.GALAXY) rosette(writer.material(style, SurfaceWriter.TAIL, tint));
        else knot(writer.material(style, SurfaceWriter.BAND, tint));
    }

    /** A sleeker cut rhombus jewel sized to sit cleanly inside the headband's height. */
    private static void tailoredGem(SurfaceWriter writer) {
        float z = OUTER + 0.008f;
        float[][] crown = rhombus(0.032f, 0.043f, z), bezel = rhombus(0.042f, 0.055f, z - 0.006f);
        float[] apex = Vec.of(0f, KNOT_Y, z + 0.018f);
        float[] facets = {0.95f, 0.55f, 0.22f, 0.72f};
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            writer.triangle(apex, crown[i], crown[j], new float[] {0.5f, 0.5f, 0f, 0f, 1f, 0f}, facets[i]);
            writer.quad(crown[i], bezel[i], bezel[j], crown[j], new float[] {0, 0, 0, 1, 1, 1, 1, 0}, 0.35f + 0.15f * i);
        }
    }

    /** A tailored metallic bezel hugging {@link #tailoredGem}; uv.x = 1 marks metal in the shader. */
    private static void sleekFrame(SurfaceWriter writer) {
        float z = OUTER + 0.005f;
        float[][] inner = rhombus(0.042f, 0.055f, z), outer = rhombus(0.051f, 0.065f, z - 0.004f);
        float[] uv = {1f, 0f, 1f, 0f, 1f, 0f, 1f, 0f};
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            writer.quad(inner[i], outer[i], outer[j], inner[j], uv, 0.6f);
        }
    }

    /** Black Velvet: a refined low-profile circular velvet cameo inlaid with a jewel-sized antique-gold rose. */
    private static void velvetCameo(SurfaceWriter writer) {
        int sides = 24;
        float radius = 0.047f, z = OUTER + 0.007f;
        float[] centre = Vec.of(0f, KNOT_Y, z + 0.003f);
        for (int i = 0; i < sides; i++) {
            double a0 = i * Math.PI * 2 / sides, a1 = (i + 1) * Math.PI * 2 / sides;
            float[] p0 = Vec.of(radius * (float) Math.cos(a0), KNOT_Y + radius * (float) Math.sin(a0), z);
            float[] p1 = Vec.of(radius * (float) Math.cos(a1), KNOT_Y + radius * (float) Math.sin(a1), z);
            // facet = 0.15 marks the circular cameo plaque; uv is -1..1 across the disc.
            writer.triangle(centre, p0, p1,
                new float[] {0f, 0f, (float) Math.cos(a0), (float) Math.sin(a0), (float) Math.cos(a1), (float) Math.sin(a1)}, 0.15f);
            float[] b0 = Vec.of(p0[0], p0[1], OUTER), b1 = Vec.of(p1[0], p1[1], OUTER);
            writer.quad(p0, b0, b1, p1, new float[] {1, 0, 1, 0, 1, 0, 1, 0}, 0.15f);
        }
        // Subtle raised antique-gold rose relief seated cleanly inside the cameo ring (facet = 0.85).
        float half = 0.036f, rz = z + 0.0045f;
        writer.quad(Vec.of(-half, KNOT_Y - half, rz), Vec.of(half, KNOT_Y - half, rz), Vec.of(half, KNOT_Y + half, rz), Vec.of(-half, KNOT_Y + half, rz),
            new float[] {-1, -1, 1, -1, 1, 1, -1, 1}, 0.85f);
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

    /** Galaxy: a compact tucked ribbon knot beneath the band's spiral so the vortex stays open. */
    private static void rosette(SurfaceWriter writer) {
        int pleats = 10;
        float radius = 0.020f, y = BOTTOM + 0.002f, z = OUTER + 0.007f;
        float[] centre = Vec.of(0f, y, z + 0.006f);
        for (int i = 0; i < pleats; i++) {
            double a0 = i * Math.PI * 2 / pleats, a1 = (i + 1) * Math.PI * 2 / pleats;
            float r0 = radius * (i % 2 == 0 ? 1f : 0.88f), r1 = radius * (i % 2 == 0 ? 0.88f : 1f);
            float[] p0 = Vec.of(r0 * (float) Math.cos(a0), y + r0 * 0.72f * (float) Math.sin(a0), z);
            float[] p1 = Vec.of(r1 * (float) Math.cos(a1), y + r1 * 0.72f * (float) Math.sin(a1), z);
            float c = i % 2 == 0 ? 0.35f : 0.65f;
            writer.triangle(centre, p0, p1, new float[] {0f, 0.5f, 0.06f, c, 0.06f, c}, 1f);
        }
    }

    /** Prismatic: slender jewel-like star points extending cleanly from the four tips of the central prism. */
    private static void starPoints(SurfaceWriter writer) {
        float z = OUTER + 0.008f;
        float[][] directions = {{0f, -1f, 0.026f}, {1f, 0f, 0.032f}, {0f, 1f, 0.034f}, {-1f, 0f, 0.032f}};
        for (int i = 0; i < directions.length; i++) {
            float dx = directions[i][0], dy = directions[i][1], reach = directions[i][2];
            float[] tip = Vec.of(dx * (0.042f + reach), KNOT_Y + dy * (0.054f + reach), z + 0.005f);
            float[] left = Vec.of(dx * 0.036f - dy * 0.007f, KNOT_Y + dy * 0.046f + dx * 0.007f, z);
            float[] right = Vec.of(dx * 0.036f + dy * 0.007f, KNOT_Y + dy * 0.046f - dx * 0.007f, z);
            float[] ridge = Vec.of(dx * 0.040f, KNOT_Y + dy * 0.051f, z + 0.010f);
            writer.triangle(tip, left, ridge, new float[] {0.5f, 0.5f, 0f, 0f, 1f, 0f}, 0.9f);
            writer.triangle(tip, ridge, right, new float[] {0.5f, 0.5f, 0f, 0f, 1f, 0f}, 0.4f);
        }
    }

    private static float[][] rhombus(float halfWidth, float halfHeight, float z) {
        return new float[][] {Vec.of(0f, KNOT_Y - halfHeight, z), Vec.of(halfWidth, KNOT_Y, z), Vec.of(0f, KNOT_Y + halfHeight, z), Vec.of(-halfWidth, KNOT_Y, z)};
    }

    /** A sleek low-profile domed medallion (Eclipse moon disc, Abyssal pearl clasp); uv.x is radial distance 0..1. */
    private static void medallion(SurfaceWriter writer) {
        int sides = 20;
        float radius = 0.046f, z = OUTER + 0.007f;
        float[] centre = Vec.of(0f, KNOT_Y, z + 0.0035f);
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
    static void knot(SurfaceWriter writer) {
        float x = 0.036f, top = KNOT_Y - 0.042f, bottom = KNOT_Y + 0.042f, z0 = OUTER, z1 = OUTER + 0.022f;
        writer.quad(Vec.of(-x, top, z1), Vec.of(x, top, z1), Vec.of(x, bottom, z1), Vec.of(-x, bottom, z1), new float[] {-x, 0, x, 0, x, 1, -x, 1}, 1f);
        for (int sign : new int[] {-1, 1}) {
            float edge = x * sign;
            writer.quad(Vec.of(edge, top, z0), Vec.of(edge, top, z1), Vec.of(edge, bottom, z1), Vec.of(edge, bottom, z0), new float[] {0, 0, 0.02f, 0, 0.02f, 1, 0, 1}, 1f);
        }
        writer.quad(Vec.of(-x, top, z0), Vec.of(x, top, z0), Vec.of(x, top, z1), Vec.of(-x, top, z1), new float[] {-x, 0.02f, x, 0.02f, x, 0.02f, -x, 0.02f}, 0f);
    }

    /** A tail hanging from the ornament, swaying slightly, its end cut into a swallowtail or, as a shard, a point. */
    static void hangingTail(SurfaceWriter writer, int index, float t, float rootX, float endX, float length, float width, boolean shard) {
        int steps = 8;
        // Reuse the writer's thread-local points. The back edge of each strip is the next one's front.
        float[][][] rows = writer.rings(steps + 1);
        for (int i = 0; i <= steps; i++) {
            float u = i / (float) steps;
            float[] a = rows[i][0], c = rows[i][1], b = rows[i][2];
            tailCentre(index, u, t, rootX, endX, length, c);
            float half = shard ? width * 0.5f * (float) Math.pow(1f - u, 0.7) : width * (1f - 0.12f * u) * 0.5f;
            a[0] = c[0] - half;
            b[0] = c[0] + half;
            a[1] = b[1] = c[1];
            a[2] = b[2] = c[2];
            if (i == steps && !shard) c[1] -= Math.min(0.022f, length / steps * 0.75f);
            c[2] += 0.001f;
            if (i == 0) continue;
            float s0 = length * (i-1) / steps, s1 = length * u;
            for (int col = 0; col < 2; col++) {
                writer.rib(rows[i-1][col+1], rows[i][col+1], rows[i][col], rows[i-1][col],
                    s0, s1, (col+1)*0.5f, col*0.5f, 1);
            }
        }
    }
}
