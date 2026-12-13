package dev.felle.visuals.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.weather.WeatherColumnCache;
import dev.felle.visuals.weather.WeatherController;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Render-thread, event-invalidated 64x64 cache for {@link ClientLevel#getPrecipitationAt(BlockPos)}.
 */
@Mixin(ClientLevel.class)
abstract class ClientLevelPrecipitationCacheMixin {
    @Inject(method = "getPrecipitationAt", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$cachedPrecipitationHead(
        BlockPos pos, CallbackInfoReturnable<Biome.Precipitation> cir
    ) {
        if (!RenderSystem.isOnRenderThread()) return;
        WeatherColumnCache.ensureContext(this, FellesVisualsClient.settings().weather.ordinal());
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        Biome.Precipitation cached = WeatherColumnCache.getPrecipitation(x, y, z, BlockPos.asLong(x, y, z));
        if (cached != null) {
            cir.setReturnValue(cached);
        }
    }

    @ModifyReturnValue(method = "getPrecipitationAt", at = @At("RETURN"))
    private Biome.Precipitation fellesvisuals$resolvePrecipitation(Biome.Precipitation vanilla, BlockPos pos) {
        Biome.Precipitation result = WeatherController.precipitation(vanilla);
        if (RenderSystem.isOnRenderThread()) {
            WeatherColumnCache.putPrecipitation(pos.getX(), pos.getZ(), pos.asLong(), result);
        }
        return result;
    }
}
