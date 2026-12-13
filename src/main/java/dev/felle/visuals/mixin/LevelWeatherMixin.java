package dev.felle.visuals.mixin;

import dev.felle.visuals.weather.WeatherController;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Client-only weather override. The integrated server's levels share this class and are left untouched. */
@Mixin(Level.class)
abstract class LevelWeatherMixin {
    /** Network section updates and local edits invalidate only their chunk's arena snapshot. */
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At("RETURN"))
    private void fellesvisuals$arenaBlockChanged(BlockPos pos, BlockState state, int flags, int limit, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ClientLevel && cir.getReturnValue()) {
            if (dev.felle.visuals.FellesVisualsClient.settings().ironArena) dev.felle.visuals.pvp.IronArena.onBlockChanged(pos);
        }
    }

    @Inject(method = "getRainLevel", at = @At("RETURN"), cancellable = true)
    private void fellesvisuals$clientRain(float partialTick, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ClientLevel level)
            cir.setReturnValue(WeatherController.rain(level, cir.getReturnValueF()));
    }

    @Inject(method = "getThunderLevel", at = @At("RETURN"), cancellable = true)
    private void fellesvisuals$clientThunder(float partialTick, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ClientLevel level)
            cir.setReturnValue(WeatherController.thunder(level, cir.getReturnValueF()));
    }
}
