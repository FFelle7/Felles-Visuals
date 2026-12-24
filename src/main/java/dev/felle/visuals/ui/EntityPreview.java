package dev.felle.visuals.ui;

import dev.felle.visuals.SkySettings;
import dev.felle.visuals.cosmetics.CosmeticLoadout;
import dev.felle.visuals.killlab.DeathMotion;
import dev.felle.visuals.killlab.KillLab;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Draws a living entity in a GUI box, turned by {@code yaw}, optionally mid-death with a Kill Lab motion. */
public final class EntityPreview {
    private EntityPreview() {}

    /**
     * @param scale pixels per block; the entity's centre sits at the box centre, so its feet are at
     *              {@code (y0 + y1) / 2 + height / 2 * scale}
     * @param deathTime 0 for alive, then 1..20 like vanilla's death ticks
     */
    public static void draw(GuiGraphicsExtractor g, LivingEntity entity, int x0, int y0, int x1, int y1, float scale,
                            float yaw, float deathTime, DeathMotion motion) {
        draw(g, entity, x0, y0, x1, y1, scale, yaw, 0f, deathTime, motion);
    }

    /** As above, seen from {@code pitch} degrees above (negative: below), turning about the entity's centre. */
    public static void draw(GuiGraphicsExtractor g, LivingEntity entity, int x0, int y0, int x1, int y1, float scale,
                            float yaw, float pitch, float deathTime, DeathMotion motion) {
        draw(g, entity, x0, y0, x1, y1, scale, yaw, pitch, deathTime, motion, null);
    }

    /** As above, wearing {@code loadout} instead of the player's cosmetics when it is not null. */
    public static void draw(GuiGraphicsExtractor g, LivingEntity entity, int x0, int y0, int x1, int y1, float scale,
                            float yaw, float deathTime, DeathMotion motion, SkySettings loadout) {
        draw(g, entity, x0, y0, x1, y1, scale, yaw, 0f, deathTime, motion, loadout);
    }

    /** The full form: pitch tilts the view, loadout (when not null) replaces the player's cosmetics. */
    public static void draw(GuiGraphicsExtractor g, LivingEntity entity, int x0, int y0, int x1, int y1, float scale,
                            float yaw, float pitch, float deathTime, DeathMotion motion, SkySettings loadout) {
        submit(g, state(entity, yaw, deathTime, motion, loadout), x0, y0, x1, y1, scale, pitch);
    }

    /** The figure {@link #draw} shows, without drawing it: for callers that keep their own picture of it. */
    static EntityRenderState state(LivingEntity entity, float yaw, float deathTime, DeathMotion motion, SkySettings loadout) {
        var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
        EntityRenderState state;
        CosmeticLoadout.setPreviewing(loadout);
        try {
            state = renderer.createRenderState(entity, 1.0F);
        } finally {
            CosmeticLoadout.setPreviewing(null);
        }
        state.shadowPieces.clear();
        state.outlineColor = 0;
        // The figure is for looks. Screens that show a name draw it themselves, flat and sharp.
        state.nameTag = null;
        if (state instanceof LivingEntityRenderState living) {
            living.bodyRot = 180.0F + yaw;
            living.yRot = 0F;
            living.xRot = 0F;
            living.deathTime = deathTime;
            living.hasRedOverlay = deathTime > 0F;
            living.boundingBoxWidth = living.boundingBoxWidth / living.scale;
            living.boundingBoxHeight = living.boundingBoxHeight / living.scale;
            living.scale = 1.0F;
            ((FabricRenderState) living).setData(KillLab.MOTION, motion == DeathMotion.VANILLA ? null : motion);
            ((FabricRenderState) living).setData(dev.felle.visuals.cosmetics.ClothCapeRenderer.PREVIEW, true);
            if (loadout != null) ((FabricRenderState) living).setData(CosmeticLoadout.KEY, loadout);
        }
        // Previews are for cosmetics: a worn elytra would hide every cape behind the same folded wings.
        if (state instanceof net.minecraft.client.renderer.entity.state.HumanoidRenderState humanoid) {
            var equippable = humanoid.chestEquipment.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
            if (equippable != null && equippable.assetId().isPresent()
                    && equippable.assetId().get().equals(net.minecraft.world.item.equipment.EquipmentAssets.ELYTRA))
                humanoid.chestEquipment = net.minecraft.world.item.ItemStack.EMPTY;
        }
        return state;
    }

    /** Your skin with the mod's cosmetics, outside a world; {@code loadout} (nullable) replaces your saved ones. */
    public static void drawOffline(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, float scale, float yaw, SkySettings loadout) {
        submit(g, offlineState(yaw, loadout), x0, y0, x1, y1, scale, 0f);
    }

    /** The figure {@link #drawOffline} shows, without drawing it. */
    static EntityRenderState offlineState(float yaw, SkySettings loadout) {
        var state = dev.felle.visuals.cosmetics.OfflineAvatar.state(loadout, System.nanoTime() / 5e7f);
        state.bodyRot = 180.0F + yaw;
        ((FabricRenderState) state).setData(dev.felle.visuals.cosmetics.ClothCapeRenderer.PREVIEW, true);
        return state;
    }

    private static void submit(GuiGraphicsExtractor g, EntityRenderState state, int x0, int y0, int x1, int y1, float scale, float pitch) {
        Quaternionf camera = new Quaternionf().rotateX((float) Math.toRadians(-pitch));
        Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI).mul(camera);
        Vector3f translation = rotation.transform(new Vector3f(0.0F, state.boundingBoxHeight / 2.0F, 0.0F)).negate();
        g.entity(state, scale, translation, rotation, pitch == 0f ? null : camera, x0, y0, x1, y1);
    }
}
