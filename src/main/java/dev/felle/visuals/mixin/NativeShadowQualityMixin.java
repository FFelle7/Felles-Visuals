package dev.felle.visuals.mixin;

import dev.felle.visuals.SkySettings;
import dev.felle.visuals.lighting.ShadowQuality;
import dev.felle.visuals.lighting.SunShadows;
import dev.felle.visuals.nativeshader.NativeShaders;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** While FClient Shaders own the shadow pass, their own quality applies and the Better Shadows setting stays untouched. */
@Mixin(value = SunShadows.class, remap = false)
abstract class NativeShadowQualityMixin {
    @Redirect(method = "prepare", at = @At(value = "FIELD",
            target = "Ldev/felle/visuals/SkySettings;shadowQuality:Ldev/felle/visuals/lighting/ShadowQuality;"))
    private static ShadowQuality fellesvisuals$quality(SkySettings settings) {
        return NativeShaders.shadowQuality(settings.shadowQuality);
    }
}
