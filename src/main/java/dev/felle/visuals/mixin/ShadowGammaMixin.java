package dev.felle.visuals.mixin;

import dev.felle.visuals.lighting.SunShadows;
import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fakehax keeps ownership of the module state, original gamma and multiplier. */
@Pseudo
@Mixin(targets = "fakehax.systems.modules.render.Gamma", remap = false)
abstract class ShadowGammaMixin {
    @Shadow private double originalGamma;
    @Shadow private Field valueField;

    @org.spongepowered.asm.mixin.gen.Invoker("applyGamma")
    protected abstract void fellesvisuals$applyGamma();

    @Inject(method = "onDeactivate", at = @At("HEAD"))
    private void fellesvisuals$forgetGamma(CallbackInfo ci) { SunShadows.gammaDeactivated(); }

    @Inject(method = "applyGamma", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$naturalBrightness(CallbackInfo ci) {
        if (!SunShadows.ownsLighting() || valueField == null) return;
        var option = Minecraft.getInstance().options.gamma();
        double natural = Math.clamp(originalGamma, 0.0, 1.0);
        if (option.get() != natural) option.set(natural);
        SunShadows.gammaSuspended(this::fellesvisuals$applyGamma);
        ci.cancel();
    }
}
