package dev.felle.visuals.mixin;

import dev.felle.visuals.menu.CustomMenuBackground;
import dev.felle.visuals.portal.PortalTravel;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelLoadingScreen.class)
abstract class LevelLoadingScreenPortalMixin {
    @Shadow private LevelLoadingScreen.Reason reason;

    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$portalBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
        if (CustomMenuBackground.drawLoading(graphics)) {
            ci.cancel();
            return;
        }
        if (reason == LevelLoadingScreen.Reason.OTHER) return;
        if (PortalTravel.loadingBackground(graphics, reason == LevelLoadingScreen.Reason.END_PORTAL)) ci.cancel();
    }
}
