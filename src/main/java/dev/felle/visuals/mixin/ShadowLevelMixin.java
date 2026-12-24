package dev.felle.visuals.mixin;

import com.mojang.renderpearl.api.textures.GpuSampler;
import dev.felle.visuals.lighting.SunShadows;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class ShadowLevelMixin {
    @Shadow @Final private LevelRenderState levelRenderState;
    @Shadow private GpuSampler chunkLayerSampler;

    @Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;prepareTranslucents()V"))
    private void fellesvisuals$map(com.mojang.renderpearl.api.buffers.GpuBufferSlice fog, boolean improved,
            net.minecraft.client.renderer.chunk.ChunkSectionsToRender visible,
            net.minecraft.client.renderer.feature.FeatureRenderDispatcher.PreparedFrame features,
            boolean outlines, boolean consistentDepth, CallbackInfo ci) {
        dev.felle.visuals.nativeshader.NativeShaders.prepare(levelRenderState);
        SunShadows.prepare((LevelRenderer)(Object)this, levelRenderState, chunkLayerSampler, visible);
    }

    @Inject(method = "submitFeatures", at = @At("HEAD"))
    private void fellesvisuals$keepViewStates(LevelRenderState state, net.minecraft.client.renderer.SubmitNodeCollector collector,
            boolean outlines, CallbackInfo ci) {
        dev.felle.visuals.lighting.EntitySunShadows.keepViewStates(state);
    }

    @Inject(method = "executeSolid", at = @At("HEAD"))
    private void fellesvisuals$receive(net.minecraft.client.renderer.chunk.ChunkSectionsToRender chunks,
            net.minecraft.client.renderer.feature.FeatureRenderDispatcher.PreparedFrame features,
            com.mojang.renderpearl.api.commands.RenderPass pass, CallbackInfo ci) {
        dev.felle.visuals.nativeshader.NativeShaders.bind(pass);
        SunShadows.bind(pass);
    }

    @Redirect(method = "prepareChunkRenders", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;getDynamicUniforms()Lnet/minecraft/client/renderer/DynamicGpuData;"))
    private net.minecraft.client.renderer.DynamicGpuData fellesvisuals$terrainUniforms() {
        return SunShadows.terrainUniforms();
    }

    @Redirect(method = "extractSectionDrawGroups", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<RenderSection> fellesvisuals$casters(LevelRenderer renderer) {
        return SunShadows.casterSections(renderer);
    }

    @Inject(method = "resetLevelRenderData", at = @At("HEAD"))
    private void fellesvisuals$reset(CallbackInfo ci) { SunShadows.reset(); }
}
