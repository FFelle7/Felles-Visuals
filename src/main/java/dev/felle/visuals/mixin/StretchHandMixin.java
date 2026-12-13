package dev.felle.visuals.mixin;

import dev.felle.visuals.stretch.Stretch;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Your hand and held item stretch with the world. */
@Mixin(GameRenderer.class)
abstract class StretchHandMixin {
    @ModifyArgs(method = "render3dHud", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Projection;setupPerspective(FFFFF)V"))
    private void fellesvisuals$stretchHand(Args args) {
        float width = args.get(3);
        args.set(3, Stretch.width(width));
    }
}
