package dev.felle.visuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.cosmetics.AuraRenderer;
import dev.felle.visuals.cosmetics.CosmeticLoadout;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The aura wraps the player's real, posed body and what it wears; drawn here so it works with or without a cape. */
@Mixin(CapeLayer.class)
abstract class AuraLayerMixin {
    @Shadow @Final private HumanoidModel<AvatarRenderState> model;

    @Shadow private boolean hasLayer(ItemStack stack, EquipmentClientInfo.LayerType type) { throw new AssertionError(); }

    @SuppressWarnings("unchecked")
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V", at = @At("HEAD"))
    private void fellesvisuals$aura(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot, CallbackInfo ci) {
        var settings = CosmeticLoadout.of(state, FellesVisualsClient.settings());
        if (!AuraRenderer.shouldRender(state, settings)) return;
        // The aura writes no depth, so in the sun's shadow map it would cost time and leave no trace.
        if (dev.felle.visuals.lighting.SunShadows.castingEntities()) return;
        boolean capeShown = state.showCape && state.skin.cape() != null && !hasLayer(state.chestEquipment, EquipmentClientInfo.LayerType.WINGS)
                && dev.felle.visuals.cosmetics.BackGearRenderer.worn(state, settings) == null;
        boolean chestplate = hasLayer(state.chestEquipment, EquipmentClientInfo.LayerType.HUMANOID);
        var parent = (HumanoidModel<AvatarRenderState>) ((RenderLayer<AvatarRenderState, ?>) (Object) this).getParentModel();
        AuraRenderer.submit(pose, collector, parent, state, settings, model, capeShown, chestplate);
    }
}
