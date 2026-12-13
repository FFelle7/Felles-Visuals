package dev.felle.visuals.mixin;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Glass text fields: a darker glass well whose edge lights up in the accent colour while you type in it. */
@Mixin(EditBox.class)
abstract class GlassEditBoxMixin {
    @Redirect(method = "extractWidgetRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
    private void fellesvisuals$glassField(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h) {
        if (!GlassUi.controlsOn()) {
            graphics.blitSprite(pipeline, sprite, x, y, w, h);
            return;
        }
        GlassUi.field(graphics, x, y, w, h, ((AbstractWidget) (Object) this).isFocused());
    }
}
