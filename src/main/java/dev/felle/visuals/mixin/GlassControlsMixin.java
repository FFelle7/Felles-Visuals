package dev.felle.visuals.mixin;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Glass sliders: the track and handle sprites are drawn as a glass well with an accent fill and a bright pill. */
@Mixin(AbstractSliderButton.class)
abstract class GlassControlsMixin {
    @Shadow protected double value;

    @Redirect(method = "extractWidgetRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V"))
    private void fellesvisuals$glassSlider(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, int color) {
        if (!GlassUi.controlsOn()) {
            graphics.blitSprite(pipeline, sprite, x, y, w, h, color);
            return;
        }
        AbstractWidget self = (AbstractWidget) (Object) this;
        float alpha = (color >>> 24) / 255f;
        if (sprite.getPath().contains("handle")) GlassUi.sliderHandle(graphics, x, y, w, h, self.isHovered(), alpha);
        else GlassUi.sliderTrack(graphics, x, y, w, h, (float) value, self.isHovered(), alpha);
    }
}
