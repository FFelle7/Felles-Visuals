package dev.felle.visuals.mixin;

import dev.felle.visuals.menu.CustomMenuBackground;
import dev.felle.visuals.menu.MenuBackground;
import dev.felle.visuals.menu.MenuSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.Panorama;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Menus outside a world show the FellesVisuals scene instead of the spinning panorama. This is also what puts the
 * scene behind Lunar Client's menu when its "Vanilla" theme is selected.
 */
@Mixin(Panorama.class)
abstract class PanoramaSceneMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$scene(GuiGraphicsExtractor graphics, int width, int height, CallbackInfo ci) {
        // The Default scene is this panorama: let it draw (MenuBackground calls in here for it).
        if (!MenuSettings.get().replacePanorama || MenuBackground.drawingPanorama()
                || (MenuSettings.get().theme.panorama() && !CustomMenuBackground.selected())) return;
        Minecraft mc = Minecraft.getInstance();
        var window = mc.getWindow();
        MenuBackground.draw(graphics, width, height, mc.mouseHandler.getScaledXPos(window), mc.mouseHandler.getScaledYPos(window), 1f);
        ci.cancel();
    }
}
