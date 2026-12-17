package dev.felle.visuals.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.cosmetics.CapeManager;
import dev.felle.visuals.cosmetics.ThemedElytra;
import net.minecraft.client.model.object.equipment.ElytraModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.WingsLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.equipment.EquipmentAssets;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Elytra for capes the mod draws. Minecraft paints an elytra with the cape's texture when the skin has no elytra
 * texture of its own; a shader cape's texture is only a plain white marker, so its elytra turned white. A shader
 * cape's elytra is drawn with the cape's shader instead, and with "Also on elytra" off the plain elytra returns.
 */
@Mixin(WingsLayer.class)
abstract class ThemedElytraMixin {
    @Shadow @Final private ElytraModel elytraModel;
    @Shadow @Final private ElytraModel elytraBabyModel;

    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void fellesvisuals$themedElytra(PoseStack pose, SubmitNodeCollector collector, int light, HumanoidRenderState state,
                                            float yRot, float xRot, CallbackInfo ci) {
        if (!(state instanceof AvatarRenderState avatar) || avatar.skin.elytra() == null) return;
        var equippable = state.chestEquipment.get(DataComponents.EQUIPPABLE);
        if (equippable == null || equippable.assetId().isEmpty() || !equippable.assetId().get().equals(EquipmentAssets.ELYTRA)) return;
        if (ThemedElytra.submit(pose, collector, light, avatar, state.isBaby ? elytraBabyModel : elytraModel)) ci.cancel();
    }

    @WrapOperation(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/layers/WingsLayer;getPlayerElytraTexture(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)Lnet/minecraft/resources/Identifier;"),
            require = 0)
    private Identifier fellesvisuals$plainElytra(HumanoidRenderState state, Operation<Identifier> original) {
        return CapeManager.elytraTexture(original.call(state));
    }
}
