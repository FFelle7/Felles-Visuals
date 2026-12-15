package dev.felle.visuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.felle.visuals.killlab.DeathMotion;
import dev.felle.visuals.killlab.KillLab;
import dev.felle.visuals.killlab.KillPreset;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.felle.visuals.killlab.EntityFx;
import dev.felle.visuals.killlab.RenderEffectData;
import dev.felle.visuals.killlab.HitImpacts;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Kill Lab body motions: replaces vanilla's sideways fall while the entity is dying. Also carries hit impacts. */
@Mixin(LivingEntityRenderer.class)
abstract class LivingEntityDeathMixin {
    @org.spongepowered.asm.mixin.Unique private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";

    @Inject(method = SUBMIT, at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$instantDisappear(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (state.deathTime > 0f && ((FabricRenderState) state).getData(KillLab.MOTION) == DeathMotion.INSTANT) ci.cancel();
    }
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void fellesvisuals$deathMotion(LivingEntity entity, LivingEntityRenderState state, float partialTicks, CallbackInfo ci) {
        DeathMotion motion = null;
        if (entity.deathTime > 0) {
            KillPreset preset = KillLab.presetFor(entity);
            if (preset != null && preset.motion != DeathMotion.VANILLA) motion = preset.motion;
        }
        FabricRenderState data = (FabricRenderState) state;
        RenderEffectData.update(data, KillLab.MOTION, motion);
        RenderEffectData.update(data, EntityFx.DISSOLVE, motion == DeathMotion.DISSOLVE ? dev.felle.visuals.killlab.PixelDust.body(entity.getId()) : null);
        HitImpacts.Hit hit = HitImpacts.active(entity.getId());
        RenderEffectData.update(data, EntityFx.IMPACT, hit);
        if (hit != null && HitImpacts.replacesRedTint()) state.hasRedOverlay = false;
    }

    /** The blow compresses the body for an instant, before it springs back. */
    @Inject(method = "setupRotations", at = @At("HEAD"))
    private void fellesvisuals$impactPunch(LivingEntityRenderState state, PoseStack pose, float bodyRot, float scale, CallbackInfo ci) {
        HitImpacts.Hit hit = ((FabricRenderState) state).getData(EntityFx.IMPACT);
        if (hit == null) return;
        float k = 1f - hit.progress() * 2.4f;
        if (k <= 0f) return;
        float squash = k * k * hit.strength() * 0.09f;
        pose.scale(1f + squash * 0.7f, 1f - squash, 1f + squash * 0.7f);
    }

    // Most bodies have no hit or dissolve effect. Keep the original typed call on that path
    // instead of packing the collector and all nine arguments into an Operation array.
    @WrapWithCondition(method = SUBMIT, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V"))
    private boolean fellesvisuals$bodyFx(SubmitNodeCollector collector, Model model, Object modelState, PoseStack pose, RenderType type, int light, int overlay, int tint,
                                      UvMapping uv, int outline, @Local(argsOnly = true) LivingEntityRenderState state, @Local(argsOnly = true) CameraRenderState camera) {
        if (!EntityFx.active(state)) return true;
        EntityFx.model(collector, model, modelState, pose, type, light, overlay, tint, uv, outline, state, camera);
        return false;
    }

    @ModifyArg(method = SUBMIT, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V"), index = 1)
    private SubmitNodeCollector fellesvisuals$layerFx(SubmitNodeCollector collector, @Local(argsOnly = true) LivingEntityRenderState state, @Local(argsOnly = true) CameraRenderState camera) {
        return EntityFx.active(state) ? EntityFx.forLayers(collector, state, camera) : collector;
    }

    @Inject(method = "setupRotations", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$customDeath(LivingEntityRenderState state, PoseStack pose, float bodyRot, float scale, CallbackInfo ci) {
        if (state.deathTime <= 0f) return;
        DeathMotion motion = ((FabricRenderState) state).getData(KillLab.MOTION);
        if (motion == null) return;
        if (!state.hasPose(Pose.SLEEPING)) pose.rotateDegrees(Axis.YP, 180.0F - bodyRot);
        boolean preview = Boolean.TRUE.equals(((FabricRenderState) state).getData(dev.felle.visuals.cosmetics.ClothCapeRenderer.PREVIEW));
        KillLab.applyMotion(pose, motion, state.deathTime, state.boundingBoxHeight / Math.max(0.01f, scale), preview);
        ci.cancel();
    }
}
