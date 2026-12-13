package dev.felle.visuals.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.felle.visuals.uilab.UiSettings;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Resolve the detailed Inter/Nunito glyphs in the GUI's sampler, including enlarged headings. */
@Mixin(GlyphRenderState.class)
abstract class UiFontSamplingMixin {
    @Inject(method = "textureSetup", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$detailedFont(CallbackInfoReturnable<TextureSetup> cir) {
        var view = ((GlyphRenderState) (Object) this).renderable().textureView();
        if (view != null && UiSettings.UiFont.smoothAtlas(view.texture().getLabel(), view.texture().getFormat() != GpuFormat.R8_UNORM))
            cir.setReturnValue(TextureSetup.singleTextureWithLightmap(view,
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)));
    }
}
