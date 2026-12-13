package dev.felle.visuals.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.surface.SurfaceMemory;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Local particle, lighting and surface effects. */
@Mixin(ClientLevel.class)
abstract class ClientLevelEffectsMixin {
    /** Remove only vanilla's blue rain impacts; keep its weather sound selection and hot-surface smoke. */
    @WrapWithCondition(method = "tickWeatherEffects", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private boolean fellesvisuals$neutralRainImpacts(ClientLevel level, ParticleOptions particle,
                                                    double x, double y, double z, double dx, double dy, double dz) {
        var settings = FellesVisualsClient.settings();
        return particle != ParticleTypes.RAIN || !settings.neutralRainSplashes
            || !(settings.premiumPrecipitation || settings.ironArena);
    }

    /** Coloured lights recolour instantly when a light turns on/off or a wall is placed or broken. */
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void fellesvisuals$colouredLight(BlockPos pos, net.minecraft.world.level.block.state.BlockState old,
                                             net.minecraft.world.level.block.state.BlockState current, int flags, CallbackInfo ci) {
        dev.felle.visuals.lighting.ColorLightField.onBlockChanged((ClientLevel) (Object) this, pos, old, current);
        SurfaceMemory.onBlockChanged(pos);
        dev.felle.visuals.weather.WeatherColumnCache.invalidateBlock(pos.getX(), pos.getZ());
    }

    @Inject(method = "trackExplosionEffects", at = @At("HEAD"))
    private void fellesvisuals$scorch(Vec3 center, float radius, int blockCount, WeightedList<?> particles, CallbackInfo ci) {
        SurfaceMemory.onExplosion((ClientLevel) (Object) this, center, radius);
    }
}
