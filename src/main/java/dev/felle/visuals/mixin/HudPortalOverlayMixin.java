package dev.felle.visuals.mixin;

import dev.felle.visuals.portal.PortalTravel;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class HudPortalOverlayMixin {
    @Inject(method = "extractPortalOverlay", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$portalOverlay(GuiGraphicsExtractor graphics, float alpha, CallbackInfo ci) {
        if (PortalTravel.portalOverlay(graphics, alpha)) ci.cancel();
    }
}
