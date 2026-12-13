package dev.felle.visuals.mixin.sodium;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.lighting.SodiumSunShadows;
import dev.felle.visuals.lighting.SunShadows;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.renderer.oit.OitStage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ShaderChunkRenderer.class, remap = false)
abstract class SodiumShadowPipelineMixin {
    @Inject(method = "compileProgram", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$shadowPipeline(TerrainRenderPass pass, OitStage oit, CallbackInfoReturnable<RenderPipeline> ci) {
        if (oit == null && !pass.isTranslucent() && SunShadows.receiving())
            ci.setReturnValue(SodiumSunShadows.pipeline(pass.supportsFragmentDiscard()));
    }
}
