package dev.felle.visuals.mixin;

import dev.felle.visuals.music.render.Lyrics3DRenderer;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Blend our handwritten atlas without changing native font texture ownership. */
@Mixin(GlyphRenderTypes.class)
abstract class LyricsGlyphRenderTypesMixin {
    @Inject(method = "createForGrayscaleTexture", at = @At("RETURN"), cancellable = true)
    private static void fellesvisuals$lyricsBlend(Identifier name, CallbackInfoReturnable<GlyphRenderTypes> cir) {
        if (!name.getNamespace().equals("fellesvisuals") || !(name.getPath().startsWith("lyrics_script/") || name.getPath().startsWith("lyrics_inter/"))) return;
        GlyphRenderTypes stock = cir.getReturnValue();
        cir.setReturnValue(new GlyphRenderTypes(stock.normal(), Lyrics3DRenderer.blendedLyricsType(name),
                stock.polygonOffset(), stock.guiPipeline()));
    }
}
