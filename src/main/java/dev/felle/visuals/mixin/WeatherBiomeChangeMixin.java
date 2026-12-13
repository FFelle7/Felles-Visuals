package dev.felle.visuals.mixin;

import dev.felle.visuals.weather.WeatherColumnCache;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.network.FriendlyByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A biome-only update (/fillbiome) changes rain to snow or none without any block or chunk event. */
@Mixin(ClientChunkCache.class)
abstract class WeatherBiomeChangeMixin {
    @Inject(method = "replaceBiomes", at = @At("TAIL"))
    private void fellesvisuals$forgetColumns(int chunkX, int chunkZ, FriendlyByteBuf buffer, CallbackInfo ci) {
        // Biome lookups blend into neighbouring chunks, so one chunk's change can move its neighbours' edge columns.
        WeatherColumnCache.invalidateAll();
    }
}
