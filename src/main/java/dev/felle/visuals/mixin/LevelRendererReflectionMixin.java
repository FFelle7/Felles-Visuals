package dev.felle.visuals.mixin;
import dev.felle.visuals.pvp.EntityReflections;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(LevelRenderer.class)
abstract class LevelRendererReflectionMixin {
    @Inject(method="submitFeatures", at=@At("HEAD"))
    private void fellesvisuals$reflectEntities(LevelRenderState state, SubmitNodeCollector collector, boolean renderOutline, CallbackInfo ci) {
        EntityReflections.render(state);
    }
}
