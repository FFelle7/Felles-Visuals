package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.hud.HudEffects;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A marker in front of a teammate's name, when "Teammate markers" is on. Only names the game already shows. */
@Mixin(AvatarRenderer.class)
abstract class HudNameMarkerMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void fellesvisuals$teammate(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        HudEffects.teamMarker(avatar, state);
    }
}
