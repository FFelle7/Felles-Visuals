package dev.felle.visuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.cosmetics.BackGearRenderer;
import dev.felle.visuals.cosmetics.CosmeticCategory;
import dev.felle.visuals.cosmetics.CosmeticLoadout;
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

/** Back shields and weapons, drawn before CapeLayer's early exits so they need no cape. */
@Mixin(CapeLayer.class)
abstract class BackGearLayerMixin {
    @Shadow @Final private HumanoidModel<AvatarRenderState> model;

    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V", at = @At("HEAD"))
    private void fellesvisuals$backGear(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot, CallbackInfo ci) {
        var settings = CosmeticLoadout.of(state, FellesVisualsClient.settings());
        boolean shield = BackGearRenderer.shouldRender(state, settings, CosmeticCategory.SHIELD);
        boolean weapon = BackGearRenderer.shouldRender(state, settings, CosmeticCategory.BACK_WEAPON);
        if (!shield && !weapon) return;
        pose.pushPose();
        model.setupAnim(state);
        model.body.translateAndRotate(pose);
        BackGearRenderer.submit(pose, collector, light, state, settings, shield, weapon);
        pose.popPose();
    }
}
