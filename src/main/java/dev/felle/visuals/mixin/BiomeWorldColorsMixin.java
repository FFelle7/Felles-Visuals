package dev.felle.visuals.mixin;

import dev.felle.visuals.worldcolor.WorldColors;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** World Colours: every biome's grass, leaf and water colour moves toward the chosen ones. Purely visual. */
@Mixin(Biome.class)
abstract class BiomeWorldColorsMixin {
    @Inject(method = "getGrassColor", at = @At("RETURN"), cancellable = true)
    private void fellesvisuals$grass(double x, double z, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(WorldColors.grass(cir.getReturnValueI(), x, z));
    }

    @Inject(method = "getFoliageColor", at = @At("RETURN"), cancellable = true)
    private void fellesvisuals$foliage(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(WorldColors.foliage(cir.getReturnValueI()));
    }

    @Inject(method = "getDryFoliageColor", at = @At("RETURN"), cancellable = true)
    private void fellesvisuals$dryFoliage(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(WorldColors.foliage(cir.getReturnValueI()));
    }

    @Inject(method = "getWaterColor", at = @At("RETURN"), cancellable = true)
    private void fellesvisuals$water(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(WorldColors.water(cir.getReturnValueI()));
    }
}
