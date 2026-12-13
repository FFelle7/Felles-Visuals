package dev.felle.visuals.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$sky(GpuBufferSlice fog, SkyRenderState state, CallbackInfo ci) {
        RenderSystem.setShaderFog(fog);
        if (PremiumSkyRenderer.render(state)) ci.cancel();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void fellesvisuals$close(CallbackInfo ci) { PremiumSkyRenderer.reset(); }
}
