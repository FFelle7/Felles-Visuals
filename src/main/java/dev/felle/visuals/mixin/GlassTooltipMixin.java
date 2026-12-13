package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TooltipRenderUtil.class)
abstract class GlassTooltipMixin {
    /** Plain tooltips go glass; items with a tooltip style of their own keep it. */
    @Inject(method = "extractTooltipBackground", at = @At("HEAD"), cancellable = true)
    private static void fellesvisuals$glassTooltip(GuiGraphicsExtractor graphics, int x, int y, int w, int h, Identifier style, CallbackInfo ci) {
        if (style != null || !GlassUi.tooltipsOn()) return;
        GlassUi.tooltip(graphics, x, y, w, h);
        ci.cancel();
    }
}
