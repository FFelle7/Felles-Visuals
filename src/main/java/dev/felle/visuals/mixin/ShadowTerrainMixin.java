package dev.felle.visuals.mixin;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.lighting.SunShadows;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin({ChunkSectionsToRender.DrawSeparate.class, ChunkSectionsToRender.DrawIndirect.class})
abstract class ShadowTerrainMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;pipeline(Z)Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;"))
    private RenderPipeline fellesvisuals$select(ChunkSectionLayer layer, boolean multi) {
        return SunShadows.pipeline(layer, multi);
    }

}
