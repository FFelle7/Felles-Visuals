package dev.felle.visuals.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void fellesvisuals$beginFrame(CallbackInfo ci) { PremiumSkyRenderer.beginFrame(); }

    /** Reflections use the same world projection as their surfaces, including hurt, bob and portal effects. */
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private GpuBufferSlice fellesvisuals$reflectionProjection(ProjectionMatrixBuffer buffer, Matrix4f projection, Operation<GpuBufferSlice> original) {
        PremiumSkyRenderer.captureArenaProjection(projection);
        return original.call(buffer, projection);
    }

    /** Steady view: skip the walking bob on the world projection only; the hand keeps its own bob in renderItemInHand. */
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void fellesvisuals$steadyWorld(GameRenderer renderer, CameraRenderState camera, PoseStack pose, Operation<Void> original) {
        if (!FellesVisualsClient.settings().steadyView) original.call(renderer, camera, pose);
    }
}
