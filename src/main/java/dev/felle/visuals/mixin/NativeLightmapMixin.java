package dev.felle.visuals.mixin;

import dev.felle.visuals.nativeshader.NativeShaders;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Warm sun, cool night and amber lamps through the light map everything already reads. */
@Mixin(LightmapRenderStateExtractor.class)
abstract class NativeLightmapMixin {
    @Inject(method = "extract", at = @At("TAIL"))
    private void fellesvisuals$nativeLight(LightmapRenderState state, float partialTicks, CallbackInfo ci) {
        if (state.needsUpdate) NativeShaders.light(state);
    }
}
