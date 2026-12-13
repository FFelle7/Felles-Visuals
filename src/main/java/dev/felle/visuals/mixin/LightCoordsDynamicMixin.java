package dev.felle.visuals.mixin;

import dev.felle.visuals.lighting.DynamicLights;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Dynamic lights: terrain (vanilla and Sodium meshing) sees held/dropped/burning light added to block light. */
@Mixin(LightCoordsUtil.class)
abstract class LightCoordsDynamicMixin {
    @Inject(method = "getLightCoords(Lnet/minecraft/util/LightCoordsUtil$BrightnessGetter;Lnet/minecraft/world/level/BlockAndLightGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I",
            at = @At("RETURN"), cancellable = true)
    private static void fellesvisuals$dynamic(LightCoordsUtil.BrightnessGetter getter, BlockAndLightGetter level, BlockState state, BlockPos pos,
                                              CallbackInfoReturnable<Integer> cir) {
        if (state.emissiveRendering()) return;
        int dynamic = DynamicLights.levelAt(pos.getX(), pos.getY(), pos.getZ());
        if (dynamic == 0) return;
        int packed = cir.getReturnValueI(), block = (packed >> 4) & 15;
        if (dynamic > block) cir.setReturnValue((packed & ~0xF0) | dynamic << 4);
    }
}
