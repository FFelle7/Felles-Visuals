package dev.felle.visuals.cosmeticslab;

import dev.felle.visuals.cosmetics.ClothCapeRenderer;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.core.ClientAsset;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Studio view: your player alone on a flat colour, turned and framed by {@link LabView}. Draws no widgets or text. */
final class LabScreen extends Screen {
    private static final ClientAsset.ResourceTexture CLEAR = new ClientAsset.ResourceTexture(
        Identifier.fromNamespaceAndPath("fellesvisuals_cosmetics_lab", "clear"),
        Identifier.fromNamespaceAndPath("fellesvisuals_cosmetics_lab", "textures/clear.png"));
    private final LabView view;
    private long last;

    LabScreen(LabView view) {
        super(Component.literal("Cosmetics Lab"));
        this.view = view;
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g.fill(0, 0, width, height, view.background);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        view.yaw = (view.yaw + view.spin * dt) % 360f;
        if (minecraft.player != null) draw(g, minecraft.player, width, height, view);
        super.extractRenderState(g, mouseX, mouseY, a);
    }

    /** Like the inventory preview, plus pitch, zoom and lift; your own player keeps its wings and bandana. */
    private static void draw(GuiGraphicsExtractor g, LivingEntity entity, int width, int height, LabView view) {
        var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
        EntityRenderState state = renderer.createRenderState(entity, 1.0F);
        state.shadowPieces.clear();
        state.outlineColor = 0;
        // Idle sway follows the entity's age; pinning it keeps successive captures pixel-identical.
        state.ageInTicks = 0F;
        if (state instanceof LivingEntityRenderState living) {
            living.walkAnimationPos = 0F;
            living.walkAnimationSpeed = 0F;
            living.bodyRot = 180.0F + view.yaw;
            living.yRot = 0F;
            living.xRot = 0F;
            living.boundingBoxWidth = living.boundingBoxWidth / living.scale;
            living.boundingBoxHeight = living.boundingBoxHeight / living.scale;
            living.scale = 1.0F;
            ((FabricRenderState) living).setData(ClothCapeRenderer.PREVIEW, true);
        }
        if (!view.body && state instanceof AvatarRenderState avatar) {
            PlayerSkin skin = avatar.skin;
            avatar.skin = new PlayerSkin(CLEAR, skin.cape(), skin.elytra(), skin.model(), skin.secure());
        }
        float scale = Math.min(width, height) / 2.9f * view.zoom;
        Quaternionf camera = new Quaternionf().rotateX((float) Math.toRadians(view.pitch));
        Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI).mul(camera);
        Vector3f translation = new Vector3f(0.0F, state.boundingBoxHeight / 2.0F + view.lift, 0.0F);
        g.entity(state, scale, translation, rotation, camera, 0, 0, width, height);
    }

    @Override public boolean isPauseScreen() { return false; }
}
