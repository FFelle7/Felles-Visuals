package dev.felle.visuals.mixin;

import dev.felle.visuals.weather.WeatherController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Weather lighting in the sky-light channel, so sheltered blocks keep their local lighting. */
@Mixin(LightmapRenderStateExtractor.class)
abstract class LightmapFlashMixin {
    @Inject(method = "extract", at = @At("TAIL"))
    private void fellesvisuals$lightningFlash(LightmapRenderState renderState, float partialTicks, CallbackInfo ci) {
        if (!renderState.needsUpdate) return;
        var level = Minecraft.getInstance().level;
        float snow = WeatherController.snowfall();
        if (snow > 0 && level != null && level.canHaveWeather()) {
            // Snow scatters daylight back onto exposed terrain. The squared factor keeps nights dark.
            float daylight = Math.clamp(renderState.skyFactor, 0f, 1f);
            float diffuse = (0.30f - 0.08f * WeatherController.blizzard()) * daylight * daylight;
            renderState.skyFactor += Math.min(1f - daylight, diffuse) * snow;
        }
        renderState.skyFactor += WeatherController.worldFlash();
    }
}
