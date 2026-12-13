package dev.felle.visuals.mixin;

import dev.felle.visuals.sky.PremiumSkyRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * "Always night": distant terrain must fade into the night sky, not into daylight fog.
 * Priority below Sodium's (1000): Sodium snapshots the fog for its terrain at the same RETURN, so ours must run first.
 */
@Mixin(value = FogRenderer.class, priority = 500)
abstract class FogRendererMixin {
    @Inject(method = "setupFog", at = @At("RETURN"))
    private void fellesvisuals$fixedTimeFog(Camera camera, int renderDistanceInChunks, DeltaTracker deltaTracker,
                                              float darkenWorldAmount, ClientLevel level, CallbackInfoReturnable<FogData> cir) {
        PremiumSkyRenderer.applyAlwaysNightFog(camera, level, cir.getReturnValue());
        dev.felle.visuals.weather.WeatherController.applyRainMist(camera, level, cir.getReturnValue());
        dev.felle.visuals.pvp.IronArena.applyFog(camera, cir.getReturnValue());
        dev.felle.visuals.ambience.BiomeAmbience.applyFog(camera, cir.getReturnValue());
        dev.felle.visuals.ambience.UnderwaterAmbience.applyFog(camera, cir.getReturnValue());
        dev.felle.visuals.ambience.SurfaceAmbience.applyFog(camera, cir.getReturnValue());
        dev.felle.visuals.worldcolor.WorldColors.applyFog(camera, cir.getReturnValue());
        dev.felle.visuals.surface.SurfaceMemory.captureFog(cir.getReturnValue());
    }
}
