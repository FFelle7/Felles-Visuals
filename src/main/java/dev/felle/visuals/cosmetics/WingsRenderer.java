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
    private static final float[] ACROSS = {1f, 0f, -1f, 0f};
    private static final int[] SIDES = {1, -1};
    private static final int EDGE_SAMPLES = 16, RINGS = 8;
    /** Half width of the leading finger at the arm and at the claw; shared with the edge smoothing in WingEffects. */
    static final float LEADING_WIDTH_ROOT = 0.04f, LEADING_WIDTH_TIP = 0.003f;
    private WingsRenderer() {}

    /** Whether this state wears wings: your own player, or a preview carrying its own loadout. */
    public static boolean shouldRender(net.minecraft.client.renderer.entity.state.AvatarRenderState state, SkySettings settings) {
        if (CosmeticLoadout.hidden(state, CosmeticCategory.WINGS)) return false;
        if (SkyCollection.privateStyle(settings.wingsPattern) && !(OfflineAvatar.isYou(state) && SkyCollection.allowed())) return false;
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
            collector.submitCustomGeometry(pose, style.celestial() ? CosmeticPipelines.CELESTIAL : CosmeticPipelines.SURFACE, (p, out) -> {
                SurfaceWriter writer = new SurfaceWriter(p, out, light);
                Panel[] panels = PANELS.get().computeIfAbsent(wing.shape, Panel::create);
                for (Panel panel : panels) panel.update(wing);
                for (int side : SIDES) {
                    writer.material(style, SurfaceWriter.MEMBRANE, tint);
                    for (Panel panel : panels) panel.draw(writer, side);
                    if (style.celestial()) writer.material(style, SurfaceWriter.BONE, SkyCollection.design(style).trim());
                    else writer.material(style, SurfaceWriter.BONE, tint);
                    bones(writer, wing, side, style);
                }
            });
            // The embroidered edges are shaded in the material. No empty FX pass when disabled.
            if (style.celestial() && !settings.wingsAura) return;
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

    // UVs and distance to the frame are invariant under flapping. Share them between
    // both sides and all wearers, retaining the original 8 x 16 tessellation per curve.
    private static final ThreadLocal<java.util.EnumMap<Shape,Panel[]>> PANELS =
        ThreadLocal.withInitial(() -> new java.util.EnumMap<>(Shape.class));

    private static final class Panel {
        final int index, columns;
        final float[][] rest, pos, normal;
        final float[] interior;

        Panel(Shape shape, int index) {
            this.index = index;
            WingSkeleton wing = shape.restPose();
            List<float[]> edge = wing.panel(index, EDGE_SAMPLES);
            columns = edge.size();
            int size = columns * (RINGS + 1);
            rest = new float[size][];
            interior = new float[size];
            pos = new float[size][3];
            normal = new float[size][3];
            for (int i = 0; i < size; i++) {
                rest[i] = Vec.lerp(wing.point(HUB), edge.get(i % columns), (i / columns) / (float) RINGS);
                interior[i] = smoothstep(0f, 0.11f, wing.boneDistance(rest[i]));
            }
        }

        static Panel[] create(Shape shape) {
            return new Panel[] {new Panel(shape,0), new Panel(shape,1), new Panel(shape,2)};
        }

        void update(WingSkeleton wing) {
            List<float[]> edge = wing.panel(index, EDGE_SAMPLES);
            float[] hub = wing.point(HUB);
            for (int i = 0; i < pos.length; i++) {
                float t = (i / columns) / (float) RINGS;
                float[] end = edge.get(i % columns);
                for (int k = 0; k < 3; k++)
                    pos[i][k] = hub[k] + (end[k] - hub[k]) * t - wing.planeNormal[k] * (.028f * interior[i]);
            }
            // One smooth normal per grid point, reused by all four adjacent cells.
            for (int i = 0; i < pos.length; i++) {
                int row = i / columns, col = i % columns, base = Math.max(row,1) * columns;
                float[] a = pos[Math.min(row+1,RINGS)*columns+col], b = pos[Math.max(row-1,1)*columns+col];
                float[] c = pos[base+Math.min(col+1,columns-1)], d = pos[base+Math.max(col-1,0)];
                float x=a[0]-b[0], y=a[1]-b[1], z=a[2]-b[2];
                float dx=c[0]-d[0], dy=c[1]-d[1], dz=c[2]-d[2];
                float nx=y*dz-z*dy, ny=z*dx-x*dz, nz=x*dy-y*dx;
                float length=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
                float inv=length<1e-7f ? 0f : (nz<0f ? -1f : 1f)/length;
                normal[i][0]=nx*inv;
                normal[i][1]=ny*inv;
                normal[i][2]=inv==0f ? 1f : nz*inv;
            }
        }

        void draw(SurfaceWriter writer, int side) {
            for (int r = 0; r < RINGS; r++) {
                for (int j = 0; j + 1 < columns; j++) {
                    int i = r*columns+j;
                    emit(writer,i,side);
                    emit(writer,i+columns,side);
                    emit(writer,i+columns+1,side);
                    emit(writer,i+1,side);
                }
            }
        }

        void emit(SurfaceWriter writer, int i, int side) {
            writer.mirroredVertex(pos[i], rest[i][0], rest[i][1], normal[i], interior[i], side);
        }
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
        float[][][] ring = writer.rings(segments + 1);
        for (int k = 0; k <= segments; k++) {
            float t = k / (float) segments;
            float[] c = path.apply(t);
            float[] tangent = Vec.normalize(Vec.sub(path.apply(Math.min(1f, t + 0.02f)), path.apply(Math.max(0f, t - 0.02f))));
            float[] across = Vec.normalize(Vec.cross(n, tangent));
            float taper = (float) Math.pow(t, 0.85);
            float w = width0 + (width1 - width0) * taper, h = depth0 + (depth1 - depth0) * taper;
            for (int axis = 0; axis < 3; axis++) {
                ring[k][0][axis] = c[axis] + across[axis] * w;
                ring[k][1][axis] = c[axis] + n[axis] * h;
                ring[k][2][axis] = c[axis] - across[axis] * w;
                ring[k][3][axis] = c[axis] - n[axis] * (h * .7f);
            }
        }
        float[] acrossOf = ACROSS;
        for (int k = 0; k < segments; k++) {
            float u0 = k / (float) segments, u1 = (k + 1) / (float) segments;
            for (int f = 0; f < 4; f++) {
                int g = (f + 1) % 4;
                writer.rib(ring[k][f], ring[k+1][f], ring[k+1][g], ring[k][g], u0, u1, acrossOf[f], acrossOf[g], side);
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
