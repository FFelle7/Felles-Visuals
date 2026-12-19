package dev.felle.visuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.cosmetics.CapeManager;
import dev.felle.visuals.cosmetics.CosmeticLoadout;
import dev.felle.visuals.cosmetics.ClothCapeRenderer;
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

/** Cloth cloak: draws the cape as simulated cloth instead of a stiff plate (elytra untouched). */
@Mixin(CapeLayer.class)
abstract class CapeLayerClothMixin {
    @Shadow @Final private HumanoidModel<AvatarRenderState> model;

    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V"), cancellable = true)
    private void fellesvisuals$cloth(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot, CallbackInfo ci) {
        if (CosmeticLoadout.hidden(state, dev.felle.visuals.cosmetics.CosmeticCategory.CAPE)) {
            ci.cancel();
            return;
        }
        // The back slot holds one thing: a shield or weapon leaves no room for a cape, the account's own included.
        if (dev.felle.visuals.cosmetics.BackGearRenderer.worn(state, CosmeticLoadout.of(state, FellesVisualsClient.settings())) != null) {
            ci.cancel();
            return;
        }
        if (state.skin.cape() == null) return;
        var texture = state.skin.cape().texturePath();
        // Themed capes only exist as cloth; other capes take the cloth only when it is on and their layout is known.
        boolean themed = CapeManager.themedStyle(texture, CosmeticLoadout.of(state, FellesVisualsClient.settings())) != null;
        if (!themed && (!ClothCapeRenderer.enabled(state) || !ClothCapeRenderer.knownLayout(texture))) return;
        if (ClothCapeRenderer.behindCamera(state)) {
            ci.cancel();
            return;
        }
        pose.pushPose();
        model.setupAnim(state);
        model.body.translateAndRotate(pose);
        boolean armour = !state.chestEquipment.isEmpty();
        pose.translate(0.0F, 0.0F, armour ? 2.6F / 16F : 2.05F / 16F);
        ClothCapeRenderer.submit(pose, collector, light, state, state.skin.cape().texturePath());
        pose.popPose();
        ci.cancel();
    }
}
