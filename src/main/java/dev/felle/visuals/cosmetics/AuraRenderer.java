package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.felle.visuals.SkySettings;
import java.util.List;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A single aura around the current posed player, including when terrain hides the player. */
public final class AuraRenderer {
    /** Mirrored by aura.fsh. */
    private static final int FLAMES = 1, LIGHTNING = 2, PULSE = 4;
    private static final float[][] HALF = {{.25f, .25f, .25f}, {.25f, .375f, .125f}, {.125f, .375f, .125f}, {.125f, .375f, .125f}, {.125f, .375f, .125f}, {.125f, .375f, .125f}};
    private static final float SLIM_ARM_HALF = .09375f;
    private static final float BASE_RADIUS = 0.2f;
    private static final float FEET_Y = 1.5f, TAU = (float) (Math.PI * 2);

    /** Rebuilt for each aura drawn, on the client thread. */
    private static final AuraSilhouette SILHOUETTE = new AuraSilhouette();

    private AuraRenderer() {}

    public static boolean shouldRender(AvatarRenderState state, SkySettings s) {
        if (CosmeticLoadout.hidden(state, CosmeticCategory.AURA)) return false;
        return s.auraEnabled && !s.hideAuras && !state.isInvisible && OfflineAvatar.wears(state);
    }

    /**
     * {@code pose} is the player's model space; the parent model has already been posed for this state.
     * {@code capeModel} is the cape layer's own model, which places every cosmetic; {@code capeShown} and
     * {@code chestplate} are the cape layer's own checks.
     */
    public static void submit(PoseStack pose, SubmitNodeCollector collector, HumanoidModel<AvatarRenderState> model, AvatarRenderState state,
                              SkySettings s, HumanoidModel<AvatarRenderState> capeModel, boolean capeShown, boolean chestplate) {
        if (SkyCollection.piece(s.collectionAura)) {
            if (SkyCollection.allowed() && OfflineAvatar.isYou(state) && s.auraIntensity > 0f)
                CelestialAura.submit(pose, collector, s);
            return;
        }
        if (FounderEffects.special(s.collectionAura)) {
            if (!FounderEffects.allowed() || !OfflineAvatar.isYou(state)) return;
            boolean prism = FounderEffects.PRISM.equals(s.collectionAura);
            float time = FxWriter.seconds();
            collector.submitCustomGeometry(pose, CosmeticPipelines.FX,
                (p, out) -> FounderEffects.aura(new FxWriter(p, out), time, prism));
            return;
        }
        if (s.auraIntensity <= 0f) return;
        float radius = BASE_RADIUS * s.auraSize;
        int flags = (s.auraFlames ? FLAMES : 0) | (s.auraLightning ? LIGHTNING : 0) | (s.auraPulse ? PULSE : 0);
        int color = FxWriter.argb(s.auraColor, Math.min(1f, s.auraIntensity * 0.5f));
        boolean slim = state.skin.model() == net.minecraft.world.entity.player.PlayerModelType.SLIM;
        float armShift = slim ? 0.03125f : 0.0625f;
        ModelPart[] parts = {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        float[][] centres = {{0, -.25f}, {0, .375f}, {-armShift, .25f}, {armShift, .25f}, {0, .375f}, {0, .375f}};
        Matrix4f[] poses = new Matrix4f[parts.length], inverses = new Matrix4f[parts.length];
        int visible = 0;
        for (int i = 0; i < parts.length; i++) {
            PoseStack local = new PoseStack();
            model.root().translateAndRotate(local);
            parts[i].translateAndRotate(local);
            local.translate(centres[i][0], centres[i][1], 0f);
            poses[i] = new Matrix4f(local.last().pose());
            inverses[i] = new Matrix4f(poses[i]).invertAffine();
            if (parts[i].visible) visible |= 1 << i;
        }
        if (visible == 0) return;
        float[][] bounds = bounds(poses, visible, slim, radius);
        cosmetics(SILHOUETTE, capeModel, state, s, capeShown, chestplate);
        include(bounds, SILHOUETTE, radius);
        int row = AuraPoseTexture.write(pose.last().pose(), visible, slim, inverses, SILHOUETTE);
        int data = flags | row << 4 | Math.min(63, Math.round(radius * 32f)) << 9;
        // Only your own aura (and menu previews of you) may show through walls.
        boolean you = OfflineAvatar.isYou(state);
        collector.submitCustomGeometry(pose, you ? CosmeticPipelines.AURA : CosmeticPipelines.AURA_OCCLUDED, (p, out) -> shell(p, out, bounds, data, color, s.auraColor2));
        float t = FxWriter.seconds();
        if (s.auraEmbers || s.auraOrbit || s.auraLightning) {
            collector.submitCustomGeometry(pose, you ? CosmeticPipelines.AURA_ACCENTS : CosmeticPipelines.AURA_ACCENTS_OCCLUDED, (p, out) -> effects(new FxWriter(p, out), s, t));
        }
        if (s.auraGround) {
            collector.submitCustomGeometry(pose, CosmeticPipelines.FX, (p, out) -> ground(new FxWriter(p, out), s, t));
        }
    }

    /** Everything worn that sticks out from the body, placed exactly as each cosmetic layer places it. */
    private static void cosmetics(AuraSilhouette out, HumanoidModel<AvatarRenderState> model, AvatarRenderState state, SkySettings s,
                                  boolean capeShown, boolean chestplate) {
        out.clear();
        model.setupAnim(state);
        boolean armour = !state.chestEquipment.isEmpty();
        if (capeShown && !ClothCapeRenderer.behindCamera(state)) cape(out, model, state, s, armour, chestplate);
        if (WingsRenderer.shouldRender(state, s) && !FounderEffects.special(s.wingsPattern) && CosmeticStyle.of(s.wingsPattern) != CosmeticStyle.SERAPH) {
            PoseStack local = new PoseStack();
            model.body.translateAndRotate(local);
            local.translate(0, 0, armour ? 0.25f : 0.21f);
            out.wings(local.last().pose(), WingSkeleton.at(FxWriter.seconds(), WingSkeleton.Shape.of(CosmeticStyle.of(s.wingsPattern))));
        }
        if (BandanaRenderer.shouldRender(state)) {
            PoseStack local = new PoseStack();
            model.head.translateAndRotate(local);
            if (!state.headEquipment.isEmpty()) {
                float grow = 5.15f / 4f;
                local.translate(0f, -4f / 16f, 0f);
                local.scale(grow, grow, grow);
                local.translate(0f, 4f / 16f, 0f);
            }
            BandanaRenderer.silhouette(out, local.last().pose(), CosmeticStyle.of(s.bandanaPattern), FxWriter.seconds());
        }
        if (HatRenderer.shouldRender(state)) {
            PoseStack local = new PoseStack();
            model.head.translateAndRotate(local);
            HatRenderer.silhouette(out, local.last().pose(), state);
        }
    }

    private static void cape(AuraSilhouette out, HumanoidModel<AvatarRenderState> model, AvatarRenderState state, SkySettings s,
                             boolean armour, boolean chestplate) {
        var texture = state.skin.cape().texturePath();
        boolean cloth = CapeManager.themedStyle(texture, s) != null
            || ClothCapeRenderer.enabled(state) && ClothCapeRenderer.knownLayout(texture);
        PoseStack local = new PoseStack();
        if (cloth) {
            model.body.translateAndRotate(local);
            local.translate(0f, 0f, armour ? 2.6f / 16f : 2.05f / 16f);
            out.cloth(local.last().pose(), ClothCapeRenderer.simulate(state));
            return;
        }
        // The stiff vanilla plate (10 by 16 pixels, 1 thick), swung by the cape model's own animation.
        if (chestplate) local.translate(0f, -0.053125f, 0.06875f);
        model.root().translateAndRotate(local);
        model.body.translateAndRotate(local);
        model.body.getChild("cape").translateAndRotate(local);
        float w = 5f / 16f, h = 1f, z = -0.5f / 16f;
        out.quad(local.last().pose(), new float[] {-w, 0, z}, new float[] {w, 0, z}, new float[] {w, h, z}, new float[] {-w, h, z}, 0.5f / 16f);
    }

    /** Grows the box so the shell also covers the cosmetics and their glow. */
    private static void include(float[][] box, AuraSilhouette cosmetics, float margin) {
        for (int quad = 0; quad < cosmetics.count(); quad++) {
            float reach = margin + cosmetics.thickness(quad);
            for (int corner = 0; corner < 4; corner++) for (int axis = 0; axis < 3; axis++) {
                float at = cosmetics.corner(quad, corner, axis);
                box[0][axis] = Math.min(box[0][axis], at - reach);
                box[1][axis] = Math.max(box[1][axis], at + reach);
            }
        }
    }

    /** The smallest model-space box holding every shown part, grown by {@code margin}: {min, max}. */
    private static float[][] bounds(Matrix4f[] poses, int visible, boolean slim, float margin) {
        float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE}, max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        Vector3f corner = new Vector3f();
        for (int part = 0; part < poses.length; part++) {
            if ((visible & 1 << part) == 0) continue;
            float hx = slim && (part == 2 || part == 3) ? SLIM_ARM_HALF : HALF[part][0];
            for (int c = 0; c < 8; c++) {
                corner.set((c & 1) == 0 ? -hx : hx, (c & 2) == 0 ? -HALF[part][1] : HALF[part][1], (c & 4) == 0 ? -HALF[part][2] : HALF[part][2]);
                poses[part].transformPosition(corner);
                min[0] = Math.min(min[0], corner.x); min[1] = Math.min(min[1], corner.y); min[2] = Math.min(min[2], corner.z);
                max[0] = Math.max(max[0], corner.x); max[1] = Math.max(max[1], corner.y); max[2] = Math.max(max[2], corner.z);
            }
        }
        for (int axis = 0; axis < 3; axis++) { min[axis] -= margin; max[axis] += margin; }
        return new float[][] {min, max};
    }

    /** The shader keeps the far faces using the active camera projection. UVs carry model-space position. */
    private static void shell(PoseStack.Pose p, VertexConsumer out, float[][] box, int data, int color, int color2) {
        int uv2x = (color2 >>> 16 & 255) | (color2 >>> 8 & 255) << 8, uv2y = color2 & 255;
        float cx = (box[0][0] + box[1][0]) * 0.5f, cy = (box[0][1] + box[1][1]) * 0.5f, cz = (box[0][2] + box[1][2]) * 0.5f;
        float hx = (box[1][0] - box[0][0]) * 0.5f, hy = (box[1][1] - box[0][1]) * 0.5f, hz = (box[1][2] - box[0][2]) * 0.5f;
        for (int axis = 0; axis < 3; axis++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                float nx = axis == 0 ? sign : 0, ny = axis == 1 ? sign : 0, nz = axis == 2 ? sign : 0;
                for (int corner = 0; corner < 4; corner++) {
                    int a = corner == 1 || corner == 2 ? 1 : -1, b = corner >= 2 ? 1 : -1;
                    float x = cx + (axis == 0 ? nx * hx : (axis == 1 ? a : b) * hx);
                    float y = cy + (axis == 1 ? ny * hy : a * hy);
                    float z = cz + (axis == 2 ? nz * hz : b * hz);
                    out.addVertex(p, x, y, z).setColor(color).setUv(x, y)
                        .setUv1(Math.round(z * 2048f), data).setUv2(uv2x, uv2y).setNormal(nx, ny, nz);
                }
            }
        }
    }

    private static void effects(FxWriter fx, SkySettings s, float t) {
        if (s.auraEmbers) embers(fx, s, t);
        if (s.auraOrbit) orbit(fx, s, t);
        if (s.auraLightning) sparks(fx, s, t);
    }

    /** Sparks rising off the body, cooling from the hot colour toward the main one. */
    private static void embers(FxWriter fx, SkySettings s, float t) {
        for (int i = 0; i < 15; i++) {
            float seed = FxWriter.hash(i, 3, 91), speed = 0.28f + 0.3f * FxWriter.hash(i, 5, 7);
            float life = fract(seed + t * speed);
            float angle = FxWriter.hash(i, 11, 2) * TAU + t * 0.4f;
            float reach = (0.26f + 0.2f * FxWriter.hash(i, 13, 5)) * s.auraSize * (1f + life * 0.35f);
            float drift = (float) Math.sin(t * 2.3f + i) * 0.05f * life;
            float[] at = {(float) Math.cos(angle) * reach + drift, FEET_Y - life * 2.15f, (float) Math.sin(angle) * reach * 0.7f};
            float fade = smooth(life / 0.12f) * (1f - smooth((life - 0.55f) / 0.45f));
            int rgb = mix(s.auraColor2, s.auraColor, life);
            fx.sprite(at, 0.010f + 0.014f * FxWriter.hash(i, 17, 3), 1.5f, FxWriter.CINDER, i, rgb, fade * Math.min(1f, s.auraIntensity));
        }
    }

    private static void orbit(FxWriter fx, SkySettings s, float t) {
        int motes = 14;
        for (int i = 0; i < motes; i++) {
            float ring = i % 3 - 1f;
            float angle = i * TAU / motes + t * (0.8f + ring * 0.25f);
            float reach = (0.58f + 0.08f * ring) * s.auraSize, tilt = 0.32f * ring;
            float[] at = {(float) Math.cos(angle) * reach, 0.62f + (float) Math.sin(angle) * reach * tilt + (float) Math.sin(t * 1.2f + i) * 0.04f, (float) Math.sin(angle) * reach};
            float twinkle = 0.65f + 0.35f * (float) Math.sin(t * 4.1f + i * 1.7f);
            fx.sprite(at, 0.06f, 1f, FxWriter.GLOW, i, s.auraColor, 0.55f * twinkle);
            fx.sprite(at, 0.024f, 1f, FxWriter.STAR, i + 40, s.auraColor2, 0.9f * twinkle);
        }
    }

    private static final float[] UP = {0, 1, 0};

    /** Two turning circles of light on the ground, the inner one broken into runic dashes. */
    private static void ground(FxWriter fx, SkySettings s, float t) {
        float y = FEET_Y - 0.02f, radius = 0.72f * s.auraSize;
        circle(fx, y, radius, 0.012f, 64, 0f, 1f, s.auraColor2, 0.85f);
        circle(fx, y, radius * 1.02f, 0.05f, 64, 0f, 1f, s.auraColor, 0.3f);
        for (int dash = 0; dash < 9; dash++) {
            float start = dash / 9f + t * 0.06f;
            circle(fx, y, radius * 0.8f, 0.01f, 8, start, start + 0.07f, s.auraColor, 0.8f);
        }
    }

    private static void circle(FxWriter fx, float y, float radius, float width, int segments, float from, float to, int rgb, float alpha) {
        float[][] points = new float[segments + 1][];
        for (int i = 0; i <= segments; i++) {
            float a = (from + (to - from) * i / segments) * TAU;
            points[i] = new float[] {(float) Math.cos(a) * radius, y, (float) Math.sin(a) * radius};
        }
        fx.polyline(points, width, UP, FxWriter.LINE, 0, rgb, alpha);
    }

    /** Short arcs that jump off the body a few times a second. */
    private static void sparks(FxWriter fx, SkySettings s, float t) {
        for (int arc = 0; arc < 3; arc++) {
            float beat = t * (1.7f + 0.18f * arc) + arc * 0.37f;
            int frame = (int)Math.floor(beat);
            float phase = beat - frame;
            float light = smooth(phase / 0.07f) * (1f - smooth((phase - 0.12f) / 0.66f));
            if (light < 0.008f) continue;
            if (FxWriter.hash(frame, arc, 41) < 0.45f) continue;
            float angle = FxWriter.hash(frame, arc, 9) * TAU, y = 0.1f + FxWriter.hash(frame, arc, 15) * 1.3f;
            float reach = 0.3f, out = (0.34f + 0.26f * FxWriter.hash(frame, arc, 21)) * s.auraSize;
            float[][] points = new float[6][];
            for (int i = 0; i < points.length; i++) {
                float k = i / (points.length - 1f), jag = i == 0 ? 0f : (FxWriter.hash(frame, arc * 8 + i, 33) - 0.5f) * 0.16f;
                float at = reach * 0.8f + (out - reach * 0.8f) * k;
                points[i] = new float[] {(float) Math.cos(angle + jag * 2f) * at, y + jag, (float) Math.sin(angle + jag * 2f) * at};
            }
            fx.polyline(points, 0.019f, new float[] {0, 0, 1}, FxWriter.BOLT, frame + arc, mix(s.auraColor, s.auraColor2, 0.5f), light * Math.min(1f,s.auraIntensity));
        }
    }

    private static float fract(float x) { return x - (float) Math.floor(x); }
    private static float smooth(float x) { x = Math.clamp(x, 0f, 1f); return x * x * (3f - 2f * x); }

    private static int mix(int a, int b, float t) {
        int r = Math.round((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t);
        int g = Math.round((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return r << 16 | g << 8 | bl;
    }

    /** Colour pairs offered as tiles in the cosmetics library. The effects are separate switches, kept across picks. */
    public record Look(String name, int color, int color2) {}

    public static final List<Look> LOOKS = List.of(
        new Look("Crimson", 0xFF2E4D, 0xFFB347),
        new Look("Divine Gold", 0xFFB627, 0xFFF0B8),
        new Look("Violet Storm", 0x8B5CFF, 0xE9D3FF),
        new Look("Frost", 0x46C8FF, 0xEAFBFF),
        new Look("Venom", 0x31E86F, 0xDCFF6A),
        new Look("Rose", 0xFF4FA3, 0xFFD3EA));
}
