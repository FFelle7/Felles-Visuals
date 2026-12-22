package dev.felle.visuals.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.felle.visuals.uilab.UiSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Resolve the detailed Inter/Nunito glyphs in the GUI's sampler, including enlarged headings. */
@Mixin(GlyphRenderState.class)
abstract class UiFontSamplingMixin {
    @Unique private static GpuTextureView fellesvisuals$atlas, fellesvisuals$lightmap;
    @Unique private static TextureSetup fellesvisuals$setup;

    @Inject(method = "textureSetup", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$detailedFont(CallbackInfoReturnable<TextureSetup> cir) {
        var view = ((GlyphRenderState) (Object) this).renderable().textureView();
        if (view == null) return;
        var lightmap = Minecraft.getInstance().gameRenderer.lightmap();
        // Every glyph asks for this, and a page of text shares one or two atlases.
        if (view != fellesvisuals$atlas || lightmap != fellesvisuals$lightmap) {
            fellesvisuals$setup = UiSettings.UiFont.smoothAtlas(view.texture().getLabel(), view.texture().getFormat() != GpuFormat.R8_UNORM)
                ? TextureSetup.singleTextureWithLightmap(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)) : null;
            fellesvisuals$atlas = view;
            fellesvisuals$lightmap = lightmap;
        }
        if (fellesvisuals$setup != null) cir.setReturnValue(fellesvisuals$setup);
    }
}
