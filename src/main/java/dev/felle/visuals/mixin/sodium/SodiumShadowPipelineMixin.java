package dev.felle.visuals.mixin.sodium;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.lighting.SodiumSunShadows;
import dev.felle.visuals.lighting.SunShadows;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.renderer.oit.OitStage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ShaderChunkRenderer.class, remap = false)
abstract class SodiumShadowPipelineMixin {
    @Group(name = "fellesvisuals$shadowCompiler", min = 1, max = 1)
    @Inject(method = "compileProgram(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/minecraft/client/renderer/oit/OitStage;)Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;", at = @At("HEAD"), cancellable = true, require = 0)
    private void fellesvisuals$shadowPipeline(TerrainRenderPass pass, OitStage oit, CallbackInfoReturnable<RenderPipeline> ci) {
        if (oit == null && !pass.isTranslucent() && SunShadows.receiving())
            ci.setReturnValue(SodiumSunShadows.pipeline(pass.supportsFragmentDiscard()));
        else if (oit == null && pass.isTranslucent()) fellesvisuals$water(false, ci);
    }

    @Group(name = "fellesvisuals$shadowCompiler", min = 1, max = 1)
    @Inject(method = "compileProgram(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;Lnet/minecraft/client/renderer/oit/OitStage;Lnet/caffeinemc/mods/sodium/client/render/chunk/ShaderChunkRenderer$ShaderCompilationParameters;)Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;", at = @At("HEAD"), cancellable = true, require = 0)
    private void fellesvisuals$shadowPipelineWithFog(TerrainRenderPass pass, OitStage oit,
            @Coerce Object parameters, CallbackInfoReturnable<RenderPipeline> ci) {
        if (oit == null && !pass.isTranslucent() && SunShadows.receiving())
            ci.setReturnValue(SodiumSunShadows.pipeline(pass.supportsFragmentDiscard(), parameters));
        else if (oit == null && pass.isTranslucent()) fellesvisuals$water(SodiumSunShadows.sphericalFog(parameters), ci);
    }

    @org.spongepowered.asm.mixin.Unique
    private static void fellesvisuals$water(boolean spherical, CallbackInfoReturnable<RenderPipeline> ci) {
        var water = dev.felle.visuals.nativeshader.NativeSodiumWater.pipeline(spherical);
        if (water != null) ci.setReturnValue(water);
    }
}
