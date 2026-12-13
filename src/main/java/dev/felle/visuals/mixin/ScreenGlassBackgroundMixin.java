package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Glass backgrounds: an inventory's glass panel goes down right after the dimmed world (each container screen then
 * draws its own texture, which glass inventories skip), and menu backdrops become the theme's glass.
 */
@Mixin(Screen.class)
abstract class ScreenGlassBackgroundMixin {
    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void fellesvisuals$inventoryPanel(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a, CallbackInfo ci) {
        if (!((Object) this instanceof AbstractContainerScreen<?> screen) || !GlassUi.glassInventories()) return;
        var at = (AbstractContainerScreenAccessor) screen;
        GlassUi.inventoryPanel(graphics, at.fellesvisuals$leftPos(), at.fellesvisuals$topPos(), at.fellesvisuals$imageWidth(), at.fellesvisuals$imageHeight());
    }

    @Inject(method = "extractBlurredBackground", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$noBlur(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (GlassUi.backdropOff(this, false)) ci.cancel();
    }

    @Inject(method = "extractTransparentBackground", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$noDim(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (GlassUi.backdropOff(this, true)) ci.cancel();
    }

    @Inject(method = "extractMenuBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIII)V", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$menuBackground(GuiGraphicsExtractor graphics, int x, int y, int width, int height, CallbackInfo ci) {
        if (GlassUi.backdropOff(this, true)) { ci.cancel(); return; }
        if (!GlassUi.menusOn()) return;
        GlassUi.menuBackground(graphics, x, y, width, height);
        ci.cancel();
    }
}
