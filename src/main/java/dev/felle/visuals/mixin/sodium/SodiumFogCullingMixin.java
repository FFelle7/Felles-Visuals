package dev.felle.visuals.mixin.sodium;

import dev.felle.visuals.ambience.AtmosphereFog;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sodium skips chunks past the fog distance ("fog occlusion"). Our biome, rain and arena fog is close by
 * design, so while it is active Sodium keeps drawing to the normal render distance: terrain stays in the
 * fog instead of disappearing and letting the sky shine through.
 */
@Mixin(value = RenderSectionManager.class, remap = false)
abstract class SodiumFogCullingMixin {
    @Shadow protected abstract float getRenderDistance();

    @Inject(method = "getSearchDistance", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$keepChunks(FogParameters fog, CallbackInfoReturnable<Float> cir) {
        if (AtmosphereFog.shortened()) cir.setReturnValue(getRenderDistance());
    }
}
