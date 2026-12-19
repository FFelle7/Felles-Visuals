package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.SkySettings;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.equipment.EquipmentAssets;
import org.joml.Quaternionf;

/**
 * Mounts the back gear on the torso. The pose arrives in torso space (the body bone already applied, so sneaking,
 * swimming and riding carry it): y is down from the neck, +z away from the back.
 *
 * <p>What can be in the way, and what happens: a cape pushes the gear out past the cloth and tips it with the cape;
 * wings make the shield smaller and lower so their roots stay clear; an elytra puts both away; a real shield in hand
 * puts the cosmetic one away (a setting).
 */
public final class BackGearRenderer {
    // ---- tuning: placement, in blocks ----
    /** The back surface: the skin's jacket layer, or a chestplate. */
    static final float SKIN_BACK = 0.143f, ARMOUR_BACK = 0.192f, GAP = 0.008f;
    static final float SHIELD_Y = 0.345f, WEAPON_Y = 0.385f;
    static final float SHIELD_SCALE = 1.0f, WEAPON_SCALE = 1.0f;
    /** Degrees from vertical; negative puts the hilt over the right shoulder. */
    static final float WEAPON_ANGLE = -40f;
    static final float WINGS_SHIELD_SCALE = 0.82f, WINGS_SHIELD_DROP = 0.10f, WINGS_WEAPON_SCALE = 0.94f;
    /** How far the shield rides outside a weapon worn with it. */
    static final float OVER_WEAPON = 0.062f;

    // ---- tuning: motion, in degrees (or degrees per degree of the vanilla cape swing) ----
    static final float CROUCH_TILT = 9f, STEP_SWAY = 2.6f, SWING_PITCH = 0.22f, SWING_ROLL = 0.25f, MAX_CAPE_PITCH = 38f;

    private BackGearRenderer() {}

    public static boolean shouldRender(AvatarRenderState state, SkySettings s, CosmeticCategory slot) {
        if (CosmeticLoadout.hidden(state, slot)) return false;
        boolean shield = slot == CosmeticCategory.SHIELD;
        if (!(shield ? s.shieldEnabled && !s.hideShields : s.weaponEnabled && !s.hideBackWeapons)) return false;
        if (state.isInvisible || !OfflineAvatar.wears(state) || wearsElytra(state) || ClothCapeRenderer.behindCamera(state)) return false;
        return !(shield && s.shieldHideWhenHeld && !preview(state) && holdsShield(state));
    }

    private static boolean preview(AvatarRenderState state) {
        return Boolean.TRUE.equals(((net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState) state).getData(ClothCapeRenderer.PREVIEW));
    }

    private static boolean wearsElytra(AvatarRenderState state) {
        var equippable = state.chestEquipment.get(DataComponents.EQUIPPABLE);
        return equippable != null && equippable.assetId().map(EquipmentAssets.ELYTRA::equals).orElse(false);
    }

    private static boolean holdsShield(AvatarRenderState state) {
        return state.leftHandItemStack.has(DataComponents.BLOCKS_ATTACKS) || state.rightHandItemStack.has(DataComponents.BLOCKS_ATTACKS);
    }

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state,
                              SkySettings settings, boolean shield, boolean weapon) {
        boolean wings = WingsRenderer.shouldRender(state, settings);
        if (weapon) {
            float scale = WEAPON_SCALE * (wings ? WINGS_WEAPON_SCALE : 1f);
            piece(pose, collector, light, state, settings, BackGear.of(settings.weaponStyle, CosmeticCategory.BACK_WEAPON),
                WEAPON_Y, 0.46f, scale, 0f, WEAPON_ANGLE, state.isCrouching ? CROUCH_TILT : 0f);
        }
        if (shield) {
            float scale = SHIELD_SCALE * (wings ? WINGS_SHIELD_SCALE : 1f);
            piece(pose, collector, light, state, settings, BackGear.of(settings.shieldStyle, CosmeticCategory.SHIELD),
                SHIELD_Y + (wings ? WINGS_SHIELD_DROP : 0f), 0.30f * scale, scale, weapon ? OVER_WEAPON : 0f, 0f, 0f);
        }
    }

    private static void piece(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state,
                              SkySettings settings, BackGear gear, float centreY, float halfHeight, float scale,
                              float push, float angle, float tilt) {
        pose.pushPose();
        try {
            mount(pose, state, settings, centreY, halfHeight, push);
            // Steps rock it a little, and the air a sprint or a jump moves swings it like the cape.
            float steps = (float) Math.sin(state.walkAnimationPos * 0.6662f) * Math.min(1f, state.walkAnimationSpeed) * STEP_SWAY;
            float roll = angle + steps + Math.clamp(state.capeLean2, -20f, 20f) * SWING_ROLL;
            pose.rotate(new Quaternionf().rotateX((float) Math.toRadians(tilt)).rotateZ((float) Math.toRadians(roll)));
            pose.scale(scale, scale, scale);
            int metal = gear.color(settings, false), glow = gear.color(settings, true);
            float time = FxWriter.seconds();
            collector.submitCustomGeometry(pose, CosmeticPipelines.SURFACE,
                (p, out) -> BackGearMeshes.solid(gear, new SurfaceWriter(p, out, light), metal, glow, time));
            collector.submitCustomGeometry(pose, CosmeticPipelines.FX,
                (p, out) -> BackGearMeshes.light(gear, new FxWriter(p, out), glow, time));
        } finally {
            pose.popPose();
        }
    }

    /**
     * Moves the pose to the piece's centre on a plane resting against whatever is behind the player: the back, or the
     * outside of a cape, hinged near the top of the piece so it follows the cape as it lifts.
     */
    private static void mount(PoseStack pose, AvatarRenderState state, SkySettings settings, float centreY, float halfHeight, float push) {
        boolean armour = !state.chestEquipment.isEmpty();
        float back = armour ? ARMOUR_BACK : SKIN_BACK;
        float anchor = Math.max(0f, centreY - halfHeight), bottom = centreY + halfHeight;
        float maxSlope = (float) Math.tan(Math.toRadians(MAX_CAPE_PITCH));
        float surface = back, slope;
        if (!capeShown(state)) {
            slope = (float) Math.tan(Math.toRadians(Math.clamp(state.capeFlap, 0f, 30f) * SWING_PITCH));
        } else if (clothCape(state, settings)) {
            ClothSim sim = ClothCapeRenderer.simulate(state);
            // Where CapeLayerClothMixin hangs the cloth, plus half its thickness.
            float origin = (armour ? 2.6f : 2.05f) / 16f + 0.5f / 16f;
            float nearTop = anchor + 0.14f;
            for (int i = 0; i < sim.y.length; i++) if (sim.y[i] <= nearTop) surface = Math.max(surface, origin + sim.z[i]);
            slope = 0f;
            for (int i = 0; i < sim.y.length; i++)
                if (sim.y[i] > nearTop && sim.y[i] <= bottom + 0.05f)
                    slope = Math.max(slope, (origin + sim.z[i] - surface) / (sim.y[i] - anchor));
        } else {
            // The vanilla cape: a plate hinged at the shoulders, swung by the same angle vanilla gives it.
            surface = armour ? 0.256f : 0.192f;
            float swing = Math.clamp(6f + state.capeLean / 2f + state.capeFlap, 0f, MAX_CAPE_PITCH);
            slope = (float) Math.tan(Math.toRadians(swing));
        }
        slope = Math.min(slope, maxSlope);
        pose.translate(0f, anchor, surface + GAP + push);
        pose.rotate(new Quaternionf().rotateX((float) Math.atan(slope)));
        pose.translate(0f, centreY - anchor, 0f);
    }

    private static boolean capeShown(AvatarRenderState state) {
        return state.showCape && state.skin.cape() != null && !CosmeticLoadout.hidden(state, CosmeticCategory.CAPE);
    }

    /** The same choice CapeLayerClothMixin makes. */
    private static boolean clothCape(AvatarRenderState state, SkySettings settings) {
        var texture = state.skin.cape().texturePath();
        return CapeManager.themedStyle(texture, settings) != null
            || ClothCapeRenderer.enabled(state) && ClothCapeRenderer.knownLayout(texture);
    }
}
