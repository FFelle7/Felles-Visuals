package dev.felle.visuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.cosmetics.CosmeticLoadout;
import dev.felle.visuals.cosmetics.WingsRenderer;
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

/** Draw independently of whether the player has a cape, before CapeLayer's early exits. */
@Mixin(CapeLayer.class)
abstract class WingsLayerMixin {
    @Shadow @Final private HumanoidModel<AvatarRenderState> model;
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V", at = @At("HEAD"))
    private void fellesvisuals$wings(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot, CallbackInfo ci) {
        var settings = CosmeticLoadout.of(state, dev.felle.visuals.FellesVisualsClient.settings());
        if (!WingsRenderer.shouldRender(state, settings)) return;
        pose.pushPose();
        model.setupAnim(state);
        model.body.translateAndRotate(pose);
        // The wing origin is on the shoulder line, just behind a hanging cape or chest armour;
        // short mounting bones reach forward to the back itself.
        boolean armour = !state.chestEquipment.isEmpty();
        // The back surface sits just outside the skin's jacket layer (or the chestplate).
        // A worn shield takes the back's place: the wings mount outside it.
        float shield = dev.felle.visuals.cosmetics.BackGearRenderer.wingClearance(state, settings);
        float origin = (armour ? 0.25f : 0.21f) + shield, back = (armour ? 0.19f : 0.143f) + shield;
        pose.translate(0, 0, origin);
        WingsRenderer.submit(pose, collector, light, back - origin, settings);
        pose.popPose();
    }
}
