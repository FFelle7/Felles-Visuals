package dev.felle.visuals.cosmetics;

import static dev.felle.visuals.cosmetics.WingSkeleton.*;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.SkySettings;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * Mirrored bat wings: a sagging membrane in three scalloped panels, framed by tapered diamond-section bones
 * with knuckles at the hub and wrist. The material is computed per pixel by cosmetic_surface; light effects
 * are added on top by {@link WingEffects}.
 */
public final class WingsRenderer {
    private static final int[] SIDES = {1, -1};
    private static final int EDGE_SAMPLES = 16, RINGS = 8;
    /** Half width of the leading finger at the arm and at the claw; shared with the edge smoothing in WingEffects. */
    static final float LEADING_WIDTH_ROOT = 0.04f, LEADING_WIDTH_TIP = 0.003f;
    private WingsRenderer() {}

    /** Whether this state wears wings: your own player, or a preview carrying its own loadout. */
    public static boolean shouldRender(net.minecraft.client.renderer.entity.state.AvatarRenderState state, SkySettings settings) {
        if (CosmeticLoadout.hidden(state, CosmeticCategory.WINGS)) return false;
        if (FounderEffects.special(settings.wingsPattern) && !(OfflineAvatar.isYou(state) && FounderEffects.allowed())) return false;
        return !state.isInvisible && OfflineAvatar.wears(state) && settings.wingsEnabled && !settings.hideWings
            && !CosmeticCatalog.retiredWing(settings.wingsPattern) && !CosmeticCatalog.concealedWing(settings, settings.wingsPattern);
    }

    /** @param backZ the back surface (skin or chest armour), relative to the wing origin */
    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, float backZ, SkySettings settings) {
        pose.pushPose();
        pose.scale(0.82f, 0.82f, 0.82f);
        try {
            if (FounderEffects.special(settings.wingsPattern)) {
                if (!FounderEffects.allowed()) return;
                float time = FxWriter.seconds();
                boolean prism = FounderEffects.PRISM.equals(settings.wingsPattern);
                collector.submitCustomGeometry(pose, CosmeticPipelines.FX,
                    (p, out) -> FounderEffects.wings(new FxWriter(p, out), time, prism));
                return;
            }
            CosmeticStyle style = CosmeticStyle.of(settings.wingsPattern);
            if (style == CosmeticStyle.SERAPH) {
                SeraphWings.submit(pose, collector, light, settings.wingsAura);
                return;
            }
            int tint = style.surfaceTint(settings.wingsColor), glow = style.glow(settings.wingsColor);
            float seconds = FxWriter.seconds();
            WingSkeleton wing = WingSkeleton.at(seconds, WingSkeleton.Shape.of(style));
            collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE, (p, out) -> {
                SurfaceWriter writer = new SurfaceWriter(p, out, light);
                for (int side : SIDES) {
                    writer.material(style, SurfaceWriter.MEMBRANE, tint);
                    for (int panel = 0; panel < 3; panel++) membrane(writer, wing, panel, side);
                    writer.material(style, SurfaceWriter.BONE, tint);
                    bones(writer, wing, side, style);
                }
            });
            // Every style, solid included, gets its outline smoothed in the effects pass.
            boolean aura = settings.wingsAura;
            collector.submitCustomGeometry(pose, CosmeticPipelines.FX,
                (p, out) -> WingEffects.emit(new FxWriter(p, out), style, glow, tint, wing, seconds, backZ, aura));
        } finally {
            pose.popPose();
        }
    }

    /** The upper silhouette of the leading finger, where its hard polygon edge meets the sky. */
    static float[] leadingSilhouette(WingSkeleton wing, float t) {
        float[] c = wing.leadingEdge(t * 1.07f);
        float[] tangent = Vec.normalize(Vec.sub(wing.leadingEdge(Math.min(1f, t + 0.02f) * 1.07f), wing.leadingEdge(Math.max(0f, t - 0.02f) * 1.07f)));
        float[] across = Vec.normalize(Vec.cross(wing.planeNormal, tangent));
        float w = LEADING_WIDTH_ROOT + (LEADING_WIDTH_TIP - LEADING_WIDTH_ROOT) * (float) Math.pow(t, 0.85);
        return Vec.addScaled(c, across, -w);
    }

    /** A fan of rings around the hub out to the panel outline, sagging toward the back between bones. */
    private static void membrane(SurfaceWriter writer, WingSkeleton wing, int panel, int side) {
        WingSkeleton REST_POSE = wing.shape.restPose();
        List<float[]> edge = wing.panel(panel, EDGE_SAMPLES), restEdge = REST_POSE.panel(panel, EDGE_SAMPLES);
        int columns = edge.size();
        float[][][] grid = new float[RINGS + 1][columns][];
        float[][][] uv = new float[RINGS + 1][columns][];
        float[][] interior = new float[RINGS + 1][columns];
        float[] hub = wing.point(HUB), restHub = REST_POSE.point(HUB);
        for (int r = 0; r <= RINGS; r++) {
            float t = r / (float) RINGS;
            for (int j = 0; j < columns; j++) {
                float[] rest = Vec.lerp(restHub, restEdge.get(j), t);
                float inside = smoothstep(0f, 0.11f, REST_POSE.boneDistance(rest));
                float[] q = Vec.lerp(hub, edge.get(j), t);
                q = Vec.addScaled(q, wing.planeNormal, -0.028f * inside);
                grid[r][j] = Vec.mirror(q, side);
                uv[r][j] = rest;
                interior[r][j] = inside;
            }
        }
        for (int r = 0; r < RINGS; r++) {
            for (int j = 0; j + 1 < columns; j++) {
                cell(writer, grid, uv, interior, r, j, side);
            }
        }
    }

    private static void cell(SurfaceWriter writer, float[][][] grid, float[][][] uv, float[][] interior, int r, int j, int side) {
        int[][] corners = {{r, j}, {r + 1, j}, {r + 1, j + 1}, {r, j + 1}};
        for (int[] c : corners) {
            float[] n = gridNormal(grid, c[0], c[1], side);
            float[] rest = uv[c[0]][c[1]];
            writer.vertex(grid[c[0]][c[1]], rest[0], rest[1], n, interior[c[0]][c[1]]);
        }
    }

    /** Smooth normal from neighbouring grid points, oriented away from the back. */
    private static float[] gridNormal(float[][][] grid, int r, int j, int side) {
        int rows = grid.length, columns = grid[0].length;
        float[] radial = Vec.sub(grid[Math.min(r + 1, rows - 1)][j], grid[Math.max(r - 1, 1)][j]);
        float[] along = Vec.sub(grid[Math.max(r, 1)][Math.min(j + 1, columns - 1)], grid[Math.max(r, 1)][Math.max(j - 1, 0)]);
        float[] n = Vec.normalize(Vec.cross(radial, along));
        return n[2] < 0 ? Vec.scale(n, -1f) : n;
    }

    private static void bones(SurfaceWriter writer, WingSkeleton wing, int side, CosmeticStyle style) {
        float[] hub = wing.point(HUB), wrist = wing.point(WRIST);
        if (style == CosmeticStyle.BLACK_VELVET) {
            bone(writer, wing, side, t -> Vec.lerp(hub, wrist, t), 0.006f, 0.006f, 0.004f, 0.004f, 3);
            bone(writer, wing, side, wing::leadingEdge, 0.006f, 0.004f, 0.004f, 0.003f, 18);
            for (int scallop = 0; scallop < 3; scallop++) {
                int edge = scallop;
                bone(writer, wing, side, t -> wing.scallop(edge, t), 0.0045f, 0.0045f, 0.003f, 0.003f, 12);
            }
            bone(writer, wing, side, t -> Vec.lerp(wing.point(F3), hub, t), 0.0045f, 0.005f, 0.003f, 0.003f, 3);
            return;
        }
        if (style == CosmeticStyle.GALAXY) {
            // Sculpted, slender cosmic ribs matching the arched silhouette, plus a fine luminous rim along the scallops.
            bone(writer, wing, side, t -> Vec.lerp(wing.point(ROOT), hub, t), 0.030f, 0.028f, 0.024f, 0.022f, 2);
            bone(writer, wing, side, t -> Vec.lerp(hub, wrist, t), 0.034f, 0.029f, 0.026f, 0.022f, 4);
            bone(writer, wing, side, t -> wing.leadingEdge(t * 1.035f), 0.030f, 0.0025f, 0.023f, 0.0025f, 20);
            for (int finger : new int[] {F1, F2, F3}) {
                float[] tip = wing.point(finger);
                float[] beyond = Vec.addScaled(tip, Vec.normalize(Vec.sub(tip, hub)), 0.026f);
                bone(writer, wing, side, t -> Vec.lerp(hub, beyond, t), 0.027f, 0.0025f, 0.020f, 0.0025f, 10);
            }
            for (int scallop = 0; scallop < 3; scallop++) {
                int edge = scallop;
                bone(writer, wing, side, t -> wing.scallop(edge, t), 0.0055f, 0.0055f, 0.004f, 0.004f, 14);
            }
            knuckle(writer, wing, side, hub, 0.036f);
            knuckle(writer, wing, side, wrist, 0.028f);
            return;
        }
        if (isSculpted(style)) {
            // Sleek, jewel-crafted ribs with delicate scallop framing instead of bulky default bat bars.
            boolean fierce = style == CosmeticStyle.FIRE || style == CosmeticStyle.STORM || style == CosmeticStyle.DARKNESS;
            boolean delicate = style == CosmeticStyle.ROSE_QUARTZ || style == CosmeticStyle.PRISMATIC;
            float rootW = delicate ? 0.024f : 0.029f;
            float armW = delicate ? 0.028f : 0.032f;
            float leadW = delicate ? 0.024f : 0.029f;
            float fingerW = delicate ? 0.021f : 0.025f;
            float rimW = delicate ? 0.0042f : 0.0052f;
            float tipExtend = fierce ? 1.055f : 1.035f;
            bone(writer, wing, side, t -> Vec.lerp(wing.point(ROOT), hub, t), rootW, rootW * 0.92f, rootW * 0.78f, rootW * 0.72f, 2);
            bone(writer, wing, side, t -> Vec.lerp(hub, wrist, t), armW, armW * 0.86f, armW * 0.76f, armW * 0.68f, 4);
            bone(writer, wing, side, t -> wing.leadingEdge(t * tipExtend), leadW, 0.0025f, leadW * 0.76f, 0.0025f, 20);
            if (!delicate && wing.shape.claw) {
                float clawW = fierce ? 0.017f : 0.013f;
                bone(writer, wing, side, t -> Vec.lerp(wrist, wing.point(CLAW), t), clawW, 0.0018f, clawW * 0.78f, 0.0018f, 4);
            }
            for (int finger : new int[] {F1, F2, F3}) {
                float[] tip = wing.point(finger);
                float[] beyond = Vec.addScaled(tip, Vec.normalize(Vec.sub(tip, hub)), fierce ? 0.032f : 0.022f);
                bone(writer, wing, side, t -> Vec.lerp(hub, beyond, t), fingerW, 0.0022f, fingerW * 0.74f, 0.0022f, 10);
            }
            for (int scallop = 0; scallop < 3; scallop++) {
                int edge = scallop;
                bone(writer, wing, side, t -> wing.scallop(edge, t), rimW, rimW, rimW * 0.75f, rimW * 0.75f, 14);
            }
            knuckle(writer, wing, side, hub, delicate ? 0.030f : 0.036f);
            knuckle(writer, wing, side, wrist, delicate ? 0.023f : 0.028f);
            return;
        }
        bone(writer, wing, side, t -> Vec.lerp(wing.point(ROOT), hub, t), 0.038f, 0.036f, 0.032f, 0.028f, 2);
        bone(writer, wing, side, t -> Vec.lerp(hub, wrist, t), 0.044f, 0.038f, 0.034f, 0.03f, 3);
        // The outer finger runs a little past the membrane into a hooked claw.
        bone(writer, wing, side, t -> wing.leadingEdge(t * 1.07f), LEADING_WIDTH_ROOT, LEADING_WIDTH_TIP, 0.03f, 0.003f, 18);
        if (wing.shape.claw) bone(writer, wing, side, t -> Vec.lerp(wrist, wing.point(CLAW), t), 0.02f, 0.002f, 0.016f, 0.002f, 4);
        for (int finger : new int[] {F1, F2, F3}) {
            float[] tip = wing.point(finger);
            float[] beyond = Vec.addScaled(tip, Vec.normalize(Vec.sub(tip, hub)), 0.035f);
            bone(writer, wing, side, t -> Vec.lerp(hub, beyond, t), 0.036f, 0.003f, 0.026f, 0.003f, 10);
        }
        if (style == CosmeticStyle.BLOODMOON) {
            // Three sleek, curved-back obsidian barbs raked along the leading arch.
            for (int barb = 0; barb < 3; barb++) {
                float along = 0.28f + 0.21f * barb, length = 0.058f - 0.009f * barb;
                float[] root = wing.leadingEdge(along), point = Vec.addScaled(wing.leadingEdge(along + 0.085f), Vec.of(0f, -1f, 0f), length);
                bone(writer, wing, side, t -> Vec.lerp(root, point, t), 0.012f, 0.0012f, 0.009f, 0.0012f, 3);
            }
        } else if (style == CosmeticStyle.THORNROSE || style == CosmeticStyle.TIDEPOOL) {
            // Thorns along the leading finger, raked back toward the tip. Model y grows downward, so up is negative.
            for (int thorn = 0; thorn < 5; thorn++) {
                float along = 0.24f + 0.165f * thorn, length = (0.11f - 0.012f * thorn) * 0.66f;
                float[] root = wing.leadingEdge(along), point = Vec.addScaled(wing.leadingEdge(along + 0.05f), Vec.of(0f, -1f, 0f), length);
                bone(writer, wing, side, t -> Vec.lerp(root, point, t), 0.017f, 0.0015f, 0.013f, 0.0015f, 3);
            }
        }
        knuckle(writer, wing, side, hub, 0.055f);
        knuckle(writer, wing, side, wrist, 0.04f);
    }

    static boolean isSculpted(CosmeticStyle style) {
        return switch (style) {
            case FIRE, STORM, DIVINE_GOLD, PRISMATIC, CELESTIAL_DIAMOND, SPECTRAL_SILVER, DARKNESS, ROSE_QUARTZ -> true;
            default -> false;
        };
    }

    /**
     * A tapered bone with a diamond cross-section: two lit faces toward the viewer meet at a raised ridge
     * (across = 0); the side edges (across = ±1) carry each style's inlay.
     */
    private static void bone(SurfaceWriter writer, WingSkeleton wing, int side, java.util.function.Function<Float, float[]> path,
                             float width0, float width1, float depth0, float depth1, int segments) {
        float[] n = wing.planeNormal;
        float[][][] ring = new float[segments + 1][][];
        for (int k = 0; k <= segments; k++) {
            float t = k / (float) segments;
            float[] c = path.apply(t);
            float[] tangent = Vec.normalize(Vec.sub(path.apply(Math.min(1f, t + 0.02f)), path.apply(Math.max(0f, t - 0.02f))));
            float[] across = Vec.normalize(Vec.cross(n, tangent));
            float taper = (float) Math.pow(t, 0.85);
            float w = width0 + (width1 - width0) * taper, h = depth0 + (depth1 - depth0) * taper;
            ring[k] = new float[][] {Vec.addScaled(c, across, w), Vec.addScaled(c, n, h), Vec.addScaled(c, across, -w), Vec.addScaled(c, n, -h * 0.7f)};
        }
        float[] acrossOf = {1f, 0f, -1f, 0f};
        for (int k = 0; k < segments; k++) {
            float u0 = k / (float) segments, u1 = (k + 1) / (float) segments;
            for (int f = 0; f < 4; f++) {
                int g = (f + 1) % 4;
                float[] a = Vec.mirror(ring[k][f], side), b = Vec.mirror(ring[k + 1][f], side);
                float[] c = Vec.mirror(ring[k + 1][g], side), d = Vec.mirror(ring[k][g], side);
                writer.quad(a, b, c, d, new float[] {u0, acrossOf[f], u1, acrossOf[f], u1, acrossOf[g], u0, acrossOf[g]}, 1f);
            }
        }
        float[][] cap = ring[0];
        writer.quad(Vec.mirror(cap[0], side), Vec.mirror(cap[1], side), Vec.mirror(cap[2], side), Vec.mirror(cap[3], side),
            new float[] {0, 1, 0, 0, 0, -1, 0, 0}, 1f);
    }

    /** A small faceted joint where bones meet. */
    private static void knuckle(SurfaceWriter writer, WingSkeleton wing, int side, float[] at, float size) {
        float[] n = wing.planeNormal;
        float[] x = Vec.normalize(Vec.cross(Vec.of(0, 1, 0), n)), y = Vec.normalize(Vec.cross(n, x));
        float[][] around = {Vec.addScaled(at, x, size), Vec.addScaled(at, y, size * 0.8f), Vec.addScaled(at, x, -size), Vec.addScaled(at, y, -size * 0.8f)};
        float[] top = Vec.addScaled(at, n, size * 0.85f), bottom = Vec.addScaled(at, n, -size * 0.5f);
        for (int i = 0; i < 4; i++) {
            float[] a = Vec.mirror(around[i], side), b = Vec.mirror(around[(i + 1) % 4], side);
            writer.triangle(Vec.mirror(top, side), a, b, new float[] {0.5f, 0f, 0.5f, 0.9f, 0.5f, -0.9f}, 1f);
            writer.triangle(Vec.mirror(bottom, side), b, a, new float[] {0.5f, 0f, 0.5f, 0.9f, 0.5f, -0.9f}, 1f);
        }
    }

    static float smoothstep(float a, float b, float x) {
        float t = Math.clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
}
