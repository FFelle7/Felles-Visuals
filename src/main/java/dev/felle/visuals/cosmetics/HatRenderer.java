package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.felle.visuals.cosmetics.hat.HatMesh;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import dev.felle.visuals.cosmetics.hat.HatTransform;
import dev.felle.visuals.cosmetics.hat.Hats;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.joml.Quaternionf;

/** Draws the chosen hat on your own head: a built-in one, or an imported model with its texture. */
public final class HatRenderer {
    /** The top of the head in head space (y down from the neck). */
    private static final float HEAD_TOP = -0.5f;

    /** Set on the Hat Lab's preview: true shows the hat whatever the settings say (helmet, off), false hides it. */
    public static final RenderStateDataKey<Boolean> LAB = RenderStateDataKey.create(() -> "fellesvisuals:hat_lab");

    private HatRenderer() {}

    public static boolean shouldRender(AvatarRenderState state) {
        if (CosmeticLoadout.hidden(state, CosmeticCategory.HAT)) return false;
        var loadout = CosmeticLoadout.of(state, null);
        var synced = dev.felle.visuals.cosmetics.sync.CosmeticSync.forState(state);
        if (synced != null && loadout == null && ((FabricRenderState) state).getData(LAB) == null) return synced.hatVisible(state);
        String selected = loadout != null && !loadout.hatPreview.isEmpty() ? loadout.hatPreview : Hats.settings().selected;
        if (CosmeticCatalog.retiredHat(selected)) return false;
        // A library tile only exists for a hat the library lists, so its own preview is never concealed.
        if ((loadout == null || loadout.hatPreview.isEmpty())
                && CosmeticCatalog.concealedHat(dev.felle.visuals.FellesVisualsClient.settings(), selected)) return false;
        Boolean lab = ((FabricRenderState) state).getData(LAB);
        if (lab != null) return lab;
        // A cosmetics-library tile wears only its own item: a hat tile its hat, every other tile none.
        if (loadout != null) return !loadout.hatPreview.isEmpty();
        HatSettings settings = Hats.settings();
        return settings.enabled && !dev.felle.visuals.FellesVisualsClient.settings().hideHats && OfflineAvatar.isYou(state) && !state.isInvisible
            && !(settings.hideUnderHelmet && !state.headEquipment.isEmpty());
    }

    /** {@code pose} is in head space: the head bone's transform is already applied. */
    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state) {
        HatSettings settings = hats(state);
        var loadout = CosmeticLoadout.of(state, null);
        String id = loadout != null && !loadout.hatPreview.isEmpty() ? loadout.hatPreview : settings.selected;
        if (CosmeticCatalog.retiredHat(id)) return;
        HatTransform t = settings.transform(id);
        pose.pushPose();
        pose.translate(t.x(), HEAD_TOP + t.y(), t.z());
        pose.rotate(new Quaternionf().rotationYXZ((float) Math.toRadians(t.yaw()), (float) Math.toRadians(t.pitch()), (float) Math.toRadians(t.roll())));
        pose.scale(t.scale(), t.scale(), t.scale());
        if (HatSettings.builtIn(id)) BuiltInHats.submit(id, pose, collector, light, settings.color(id));
        else custom(id, pose, collector, light);
        pose.popPose();
    }

    /** The worn hat for the aura outline: {@code head} is head space, the transforms are {@link #submit}'s. */
    static void silhouette(AuraSilhouette out, org.joml.Matrix4f head, AvatarRenderState state) {
        HatSettings settings = hats(state);
        var loadout = CosmeticLoadout.of(state, null);
        String id = loadout != null && !loadout.hatPreview.isEmpty() ? loadout.hatPreview : settings.selected;
        if (CosmeticCatalog.retiredHat(id)) return;
        HatTransform t = settings.transform(id);
        var hat = new org.joml.Matrix4f(head).translate(t.x(), HEAD_TOP + t.y(), t.z())
            .rotate(new Quaternionf().rotationYXZ((float) Math.toRadians(t.yaw()), (float) Math.toRadians(t.pitch()), (float) Math.toRadians(t.roll())))
            .scale(t.scale());
        if (HatSettings.builtIn(id)) {
            BuiltInHats.silhouette(out, hat, id);
            return;
        }
        // An imported model may hold thousands of triangles: eight-sided cuts through it stand in for them.
        HatMesh mesh = Hats.mesh(id);
        if (mesh != null) out.profile(hat, mesh.profile());
    }

    /** The hat settings this state wears: a synced player's own, otherwise yours. */
    private static HatSettings hats(AvatarRenderState state) {
        var synced = dev.felle.visuals.cosmetics.sync.CosmeticSync.forState(state);
        return synced != null && CosmeticLoadout.of(state, null) == null ? synced.hat() : Hats.settings();
    }

    private static void custom(String id, PoseStack pose, SubmitNodeCollector collector, int light) {
        HatMesh mesh = Hats.mesh(id);
        Identifier texture = Hats.texture(id);
        if (mesh == null || texture == null) return;
        collector.submitCustomGeometry(pose, mesh.translucent() ? RenderTypes.entityTranslucent(texture) : RenderTypes.entityCutout(texture),
            (p, out) -> emit(p, out, mesh, light));
    }

    /** Triangles go through the entity quad pipelines as quads with a repeated last corner. */
    private static void emit(PoseStack.Pose pose, VertexConsumer out, HatMesh mesh, int light) {
        for (int v = 0; v < mesh.vertexCount(); v++) {
            vertex(pose, out, mesh, v, light);
            if (v % 3 == 2) vertex(pose, out, mesh, v, light);
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, HatMesh mesh, int v, int light) {
        out.addVertex(pose, mesh.x(v), mesh.y(v), mesh.z(v)).setColor(mesh.color(v)).setUv(mesh.u(v), mesh.v(v))
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, mesh.nx(v), mesh.ny(v), mesh.nz(v));
    }
}
