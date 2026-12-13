package dev.felle.visuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.cosmetics.BandanaRenderer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CapeLayer.class)
abstract class BandanaLayerMixin {
    /** Head half-width 4 px, helmet 5 px, plus a sliver so the band sits on top of it. */
    @Unique private static final float HELMET_SCALE = 5.15f / 4f;
    @Shadow @Final private HumanoidModel<AvatarRenderState> model;
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V", at = @At("HEAD"))
    private void fellesvisuals$bandana(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot, CallbackInfo ci) {
        if (!BandanaRenderer.shouldRender(state)) return;
        pose.pushPose();
        model.setupAnim(state);
        model.head.translateAndRotate(pose);
        if (!state.headEquipment.isEmpty()) {
            // A helmet is one pixel larger than the head on every side; the band grows about the head's centre to
            // tie round the helmet instead of disappearing inside it.
            pose.translate(0f, -4f / 16f, 0f);
            pose.scale(HELMET_SCALE, HELMET_SCALE, HELMET_SCALE);
            pose.translate(0f, 4f / 16f, 0f);
        }
        BandanaRenderer.submit(pose, collector, light, state);
        pose.popPose();
    }
}
