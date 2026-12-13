package dev.felle.visuals.mixin;

import dev.felle.visuals.stretch.Stretch;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The world is projected narrower than the window and spread across it. Vanilla's wider culling still covers it. */
@Mixin(Camera.class)
abstract class StretchCameraMixin {
    @ModifyArg(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setupPerspective(FFFFF)V"), index = 3)
    private float fellesvisuals$stretchWorld(float width) {
        return Stretch.width(width);
    }
}
