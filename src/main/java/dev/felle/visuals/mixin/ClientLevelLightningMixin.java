package dev.felle.visuals.mixin;

import dev.felle.visuals.weather.WeatherController;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Real lightning bolts flash the world; let the premium sky light its clouds toward them too. */
@Mixin(ClientLevel.class)
abstract class ClientLevelLightningMixin {
    @Shadow private int skyFlashTime;

    @Inject(method = "setSkyFlashTime", at = @At("HEAD"))
    private void fellesvisuals$newFlash(int flashTime, CallbackInfo ci) {
        // Vanilla also calls this every tick to count down; only a rising value is a new strike.
        if (flashTime > skyFlashTime) WeatherController.onVanillaFlash((ClientLevel) (Object) this);
    }
}
