package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.hud.HudEffects;
import net.minecraft.client.renderer.entity.TntRenderer;
import net.minecraft.client.renderer.entity.state.TntRenderState;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The time left over primed TNT, when "TNT timers" is on. */
@Mixin(TntRenderer.class)
abstract class HudTntTimerMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/PrimedTnt;Lnet/minecraft/client/renderer/entity/state/TntRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void fellesvisuals$fuseTimer(PrimedTnt tnt, TntRenderState state, float partialTick, CallbackInfo ci) {
        HudEffects.tntTimer(tnt, state);
    }
}
