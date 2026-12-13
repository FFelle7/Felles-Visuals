package dev.felle.visuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.cosmetics.HatRenderer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CapeLayer.class)
abstract class HatLayerMixin {
    @Shadow @Final private HumanoidModel<AvatarRenderState> model;
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V", at = @At("HEAD"))
    private void fellesvisuals$hat(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot, CallbackInfo ci) {
        if (!HatRenderer.shouldRender(state)) return;
        pose.pushPose();
        model.setupAnim(state);
        model.head.translateAndRotate(pose);
        HatRenderer.submit(pose, collector, light, state);
        pose.popPose();
    }
}
