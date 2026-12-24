package dev.felle.visuals.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.felle.visuals.nativeshader.NativeWaterScene;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets water read the solid world behind it. Without the water shader the main pass stays in one piece. */
@Mixin(LevelRenderer.class)
abstract class NativeWaterPassMixin {
    @WrapOperation(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;executeClassicTransparency(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
    private void fellesvisuals$waterScene(LevelRenderer renderer, ChunkSectionsToRender chunks, FeatureRenderDispatcher.PreparedFrame features,
            RenderPass pass, Operation<Void> original) {
        NativeWaterScene.draw(pass, next -> original.call(renderer, chunks, features, next));
    }
}
