package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractButton.class)
abstract class GlassButtonMixin {
    @Inject(method = "extractDefaultSprite", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$glassButton(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (!GlassUi.buttonsOn()) return;
        AbstractWidget self = (AbstractWidget) (Object) this;
        GlassUi.button(graphics, self.getX(), self.getY(), self.getWidth(), self.getHeight(), self.isHoveredOrFocused(), self.active, self.getAlpha());
        ci.cancel();
    }
}
