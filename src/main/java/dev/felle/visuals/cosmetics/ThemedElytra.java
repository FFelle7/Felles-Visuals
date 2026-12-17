package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.felle.visuals.FellesVisualsClient;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.object.equipment.ElytraModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * The elytra of a shader (themed) cape, drawn with the cape's own shader instead of a texture. The geometry is the
 * vanilla wing's shape (see {@link CapeImages#elytraPixel}) as thin sheets on the model's outer face and front edge,
 * posed by the vanilla elytra model, so it moves and sits exactly like Minecraft's elytra and is just as thin.
 */
public final class ThemedElytra {
    /** Left-wing quads in model units: x0, x1, y0, y1, z0, z1, u0, u1, v0, v1 (shader UVs), and the face (0 outer, 1 edge). */
    private static final float[][] LEFT_WING = build();

    private ThemedElytra() {}

    /** Draws both wings for a themed cape; returns false (and draws nothing) for any other elytra. */
    public static boolean submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, ElytraModel model) {
        var settings = CosmeticLoadout.of(state, FellesVisualsClient.settings());
        if (state.skin.elytra() == null) return false;
        CosmeticStyle style = CapeManager.themedStyle(state.skin.elytra().texturePath(), settings);
        if (style == null) return false;
        var portal = dev.felle.visuals.portal.Portals.capeLook(settings.capeTheme);
        int color, overlay;
        net.minecraft.client.renderer.rendertype.RenderType type;
        if (portal != null) {
            type = dev.felle.visuals.portal.Portals.CAPE;
            color = 0xFF000000 | dev.felle.visuals.portal.Portals.capeRow(portal, settings.capeColor);
            overlay = OverlayTexture.NO_OVERLAY;
        } else {
            type = CosmeticPipelines.SURFACE;
            color = 0xFF000000 | style.surfaceTint(settings.capeColor);
            overlay = style.id | SurfaceWriter.CAPE << 16;
        }
        model.setupAnim(state);
        ModelPart root = model.root(), left = root.getChild("left_wing"), right = root.getChild("right_wing");
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 0.125F);
        for (int side = 0; side < 2; side++) {
            pose.pushPose();
            root.translateAndRotate(pose);
            (side == 0 ? left : right).translateAndRotate(pose);
            float mirror = side == 0 ? 1f : -1f;
            collector.submitCustomGeometry(pose, type, (p, out) -> emit(p, out, light, color, overlay, mirror));
            pose.popPose();
        }
        pose.popPose();
        return true;
    }

    private static void emit(PoseStack.Pose pose, VertexConsumer out, int light, int color, int overlay, float mirror) {
        for (float[] q : LEFT_WING) {
            float x0 = q[0] * mirror / 16f, x1 = q[1] * mirror / 16f, y0 = q[2] / 16f, y1 = q[3] / 16f, z0 = q[4] / 16f, z1 = q[5] / 16f;
            boolean outer = q[10] == 0;
            // The vanilla mapping shows the cape's artwork mirrored on the left wing (as seen from behind); turn it
            // round there, so a logo or lettering reads the right way on both wings instead of mirroring across the back.
            float u0 = q[6], u1 = q[7];
            if (mirror > 0 && outer) { u0 = 12f / 64f - q[6]; u1 = 12f / 64f - q[7]; }
            float nx = outer ? 0 : mirror, nz = outer ? 1 : 0;
            if (outer) {
                vertex(pose, out, x0, y0, z0, u0, q[8], color, overlay, light, nx, nz);
                vertex(pose, out, x1, y0, z0, u1, q[8], color, overlay, light, nx, nz);
                vertex(pose, out, x1, y1, z0, u1, q[9], color, overlay, light, nx, nz);
                vertex(pose, out, x0, y1, z0, u0, q[9], color, overlay, light, nx, nz);
            } else {
                vertex(pose, out, x0, y0, z0, q[6], q[8], color, overlay, light, nx, nz);
                vertex(pose, out, x0, y0, z1, q[7], q[8], color, overlay, light, nx, nz);
                vertex(pose, out, x0, y1, z1, q[7], q[9], color, overlay, light, nx, nz);
                vertex(pose, out, x0, y1, z0, q[6], q[9], color, overlay, light, nx, nz);
            }
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z, float u, float v,
                               int color, int overlay, int light, float nx, float nz) {
        out.addVertex(pose, x, y, z).setColor(color).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, nx, 0, nz);
    }

    /**
     * The vanilla wing's left half: its box runs x -11..1, y -1..21, z -1..3 once inflated by one unit. Texture
     * column u of the outer (south, +z) face sits at x = 1 - (u - 36) * 1.2, row v at y = -1 + (v - 2) * 1.1; the
     * front edge (east, x = 1) maps columns 34..36 to z -1..3. Runs of the shape become one quad each.
     */
    private static float[][] build() {
        List<float[]> quads = new ArrayList<>();
        for (int v = 2; v < 22; v++) {
            float y0 = -1 + (v - 2) * 1.1f, y1 = y0 + 1.1f;
            // The shader maps the cape's outside face: u 1..11 across, v 1..17 down (in 64x32 pixels).
            float tv0 = (1 + 16 * (v - 2) / 20f) / 32f, tv1 = (1 + 16 * (v - 1) / 20f) / 32f;
            int start = -1;
            for (int u = 36; u <= 46; u++) {
                boolean on = u < 46 && CapeImages.elytraPixel(u, v);
                if (on && start < 0) start = u;
                if (!on && start >= 0) {
                    float xa = 1 - (start - 36) * 1.2f, xb = 1 - (u - 36) * 1.2f;
                    float tu0 = (11 - 10 * (start - 36) / 10f) / 64f, tu1 = (11 - 10 * (u - 36) / 10f) / 64f;
                    quads.add(new float[] {xa, xb, y0, y1, 3, 3, tu0, tu1, tv0, tv1, 0});
                    start = -1;
                }
            }
            for (int u = 34; u < 36; u++) {
                if (!CapeImages.elytraPixel(u, v)) continue;
                float za = -1 + (u - 34) * 2, zb = za + 2;
                // Edge UVs fall outside the cape faces, where the shader draws its matte trim.
                quads.add(new float[] {1, 1, y0, y1, za, zb, 0.5f / 64f, 0.5f / 64f, tv0, tv1, 1});
            }
        }
        return quads.toArray(float[][]::new);
    }
}
