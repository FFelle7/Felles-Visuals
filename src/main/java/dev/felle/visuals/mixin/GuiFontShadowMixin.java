package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassUi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Keep vanilla GUI shadows optional while the Interface module is enabled; world-space text is unaffected. */
@Mixin(GuiGraphicsExtractor.class)
abstract class GuiFontShadowMixin {
    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private boolean fellesvisuals$fontShadow(boolean shadow) {
        if (dev.felle.visuals.uilab.hud.HudRuntime.paintingWidget()) return shadow;
        var settings = GlassUi.settings();
        return shadow && (!settings.enabled || settings.fontShadow);
    }
}
