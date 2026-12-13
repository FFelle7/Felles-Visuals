package dev.felle.visuals.mixin;

import dev.felle.visuals.lighting.DynamicLights;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Dynamic lights: entities (and your hand) are lit by nearby moving lights too. */
@Mixin(EntityRenderer.class)
abstract class EntityRendererDynamicMixin {
    @Inject(method = "getBlockLightLevel", at = @At("RETURN"), cancellable = true)
    private void fellesvisuals$dynamic(Entity entity, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        int dynamic = DynamicLights.levelAt(pos.getX(), pos.getY(), pos.getZ());
        if (dynamic > cir.getReturnValueI()) cir.setReturnValue(dynamic);
    }
}
