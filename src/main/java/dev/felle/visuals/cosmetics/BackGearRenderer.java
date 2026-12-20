package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.SkySettings;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.equipment.EquipmentAssets;
import org.joml.Quaternionf;

/**
 * The back slot's shields and weapons. It holds one thing at a time: while a piece is worn, no cape is drawn. New designs are local to the authenticated owner.
 *
 * <p>The pose arrives in torso space (the body bone already applied, so sneaking, swimming and riding carry the
 * piece): y is down from the neck, +z away from the back.
 */
public final class BackGearRenderer {
    // ---- tuning: placement, in blocks ----
    /** The back surface: the skin's jacket layer, or a chestplate. */
    static final float SKIN_BACK = 0.143f, ARMOUR_BACK = 0.192f, GAP = 0.008f;
    /** The shield leans out at the hip by this many degrees, as a strapped weight would. */
    static final float SHIELD_PITCH = 1.5f;
    static final float WEAPON_Y = 0.385f, WEAPON_SCALE = .88f;
    static final float WEAPON_ANGLE = -5f;
    /** How far wings move back to mount outside the shield. */
    static final float WINGS_CLEARANCE = 0.135f;

    // ---- tuning: weapon motion, in degrees (or degrees per degree of the vanilla cape swing) ----
    static final float CROUCH_TILT = 9f, STEP_SWAY = 2.6f, SWING_PITCH = 0.22f, SWING_ROLL = 0.25f;

    private BackGearRenderer() {}

    /** The piece in this player's back slot, or null: a cape or nothing is there, or they may not wear it. */
    public static BackGear worn(AvatarRenderState state, SkySettings s) {
        boolean shield = s.shieldEnabled && !s.hideShields, weapon = s.weaponEnabled && !s.hideBackWeapons;
        if (!shield && !weapon || !OfflineAvatar.wears(state)) return null;
        BackGear gear = shield ? BackGear.of(s.shieldStyle, CosmeticCategory.SHIELD) : BackGear.of(s.weaponStyle, CosmeticCategory.BACK_WEAPON);
        if (gear.privatePiece()) return OfflineAvatar.isYou(state) && SkyCollection.allowed() ? gear : null;
        return permitted(state) ? gear : null;
    }

    /** Your own gear needs your role, another player's needs theirs; a Locker tile shows every piece. */
    private static boolean permitted(AvatarRenderState state) {
        if (CosmeticLoadout.of(state, null) != null) return true;
        if (OfflineAvatar.isYou(state)) return FounderEffects.allowed();
        var level = Minecraft.getInstance().level;
        return level != null && level.getEntity(state.id) instanceof Player player && FounderEffects.founder(player.getUUID());
    }

    /** Whether the worn piece is drawn this frame. */
    public static boolean visible(AvatarRenderState state, SkySettings s) {
        BackGear gear = worn(state, s);
        if (gear == null || CosmeticLoadout.hidden(state, gear.slot)) return false;
        if (state.isInvisible || wearsElytra(state) || ClothCapeRenderer.behindCamera(state)) return false;
        boolean preview = Boolean.TRUE.equals(((FabricRenderState) state).getData(ClothCapeRenderer.PREVIEW));
        return !(gear.slot == CosmeticCategory.SHIELD && s.shieldHideWhenHeld && !preview && holdsShield(state));
    }

    /** How much further back wings mount so a worn shield does not swallow their roots. */
    public static float wingClearance(AvatarRenderState state, SkySettings s) {
        if (!(s.shieldEnabled || s.weaponEnabled) || !visible(state, s)) return 0f;
        return s.shieldEnabled ? WINGS_CLEARANCE : .085f;
    }

    private static boolean wearsElytra(AvatarRenderState state) {
        var equippable = state.chestEquipment.get(DataComponents.EQUIPPABLE);
        return equippable != null && equippable.assetId().map(EquipmentAssets.ELYTRA::equals).orElse(false);
    }

    private static boolean holdsShield(AvatarRenderState state) {
        return state.leftHandItemStack.has(DataComponents.BLOCKS_ATTACKS) || state.rightHandItemStack.has(DataComponents.BLOCKS_ATTACKS);
    }

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, SkySettings settings) {
        BackGear gear = worn(state, settings);
        if (gear == null) return;
        boolean armour = !state.chestEquipment.isEmpty();
        float back = armour ? ARMOUR_BACK : SKIN_BACK;
        if (gear.tile >= 0) {
            pose.pushPose();
            pose.translate(0f, 0f, back + GAP);
            pose.rotate(new Quaternionf().rotateX((float) Math.toRadians(SHIELD_PITCH)));
            collector.submitCustomGeometry(pose, CosmeticPipelines.RELICS,
                (p, out) -> BackGearMeshes.emit(gear.tile, p, out, light));
            pose.popPose();
        } else if (gear.slot == CosmeticCategory.SHIELD) shield(pose, collector, light, back, armour ? -0.0625f : -0.016f);
        else weapon(pose, collector, light, state, back);
    }

    private static void shield(PoseStack pose, SubmitNodeCollector collector, int light, float back, float collar) {
        var type = RenderTypes.entityCutout(VanguardShield.TEXTURE);
        collector.submitCustomGeometry(pose, type, (p, out) -> VanguardShield.straps(p, out, light, back, collar));
        pose.pushPose();
        pose.translate(0f, 0f, back + GAP);
        pose.rotate(new Quaternionf().rotateX((float) Math.toRadians(SHIELD_PITCH)));
        collector.submitCustomGeometry(pose, type, (p, out) -> VanguardShield.emit(p, out, light));
        pose.popPose();
    }

    // The item resolver honours the active resource pack, including after reload.
    private static final class Sword {
        static final ItemStack stack = new ItemStack(Items.DIAMOND_SWORD);
        static final ItemStackRenderState model = new ItemStackRenderState();
    }

    private static void weapon(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, float back) {
        pose.pushPose();
        pose.translate(0f, 0f, back + GAP);
        // The air a sprint or a jump moves lifts it off the back a little, and steps rock it.
        float lift = Math.clamp(state.capeFlap, 0f, 30f) * SWING_PITCH + (state.isCrouching ? CROUCH_TILT : 0f);
        pose.rotate(new Quaternionf().rotateX((float) Math.toRadians(lift)));
        pose.translate(0f, WEAPON_Y, .047f);
        float steps = (float) Math.sin(state.walkAnimationPos * 0.6662f) * Math.min(1f, state.walkAnimationSpeed) * STEP_SWAY;
        float roll = WEAPON_ANGLE + steps + Math.clamp(state.capeLean2, -20f, 20f) * SWING_ROLL;
        pose.rotate(new Quaternionf().rotateZ((float) Math.toRadians(roll)));
        pose.scale(WEAPON_SCALE, WEAPON_SCALE, WEAPON_SCALE);
        Minecraft mc = Minecraft.getInstance();
        mc.getItemModelResolver().updateForTopItem(Sword.model, Sword.stack, ItemDisplayContext.NONE, mc.level, null, 0);
        int lit = net.minecraft.util.LightCoordsUtil.lightCoordsWithEmission(light, 12);
        Sword.model.submit(pose, collector, lit, OverlayTexture.NO_OVERLAY, 0);
        pose.popPose();
    }
}
