package dev.felle.visuals.smoke.mixin;

import dev.felle.visuals.smoke.SkySmokeClient;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Development-only synthetic walk phases exercise the real production render path. */
@Mixin(GameRenderer.class)
abstract class GameRendererSmokeMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void fellesvisualsSmoke$walkingFixture(CallbackInfo ci) {
        SkySmokeClient.applyWalkingBobOverride((GameRenderer) (Object) this);
    }
}
