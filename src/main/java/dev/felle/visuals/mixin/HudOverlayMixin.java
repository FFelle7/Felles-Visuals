package dev.felle.visuals.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.uilab.hud.HudEffects;
import dev.felle.visuals.uilab.hud.HudRuntime;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The HUD editor's changes to Minecraft's own HUD. Each is off until switched on under "Vanilla" in the editor. */
@Mixin(Hud.class)
abstract class HudOverlayMixin {
    @Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideEffects(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        if (HudRuntime.hidesVanillaEffects()) ci.cancel();
    }

    @Inject(method = "extractEffects", at = @At("TAIL"))
    private void fellesvisuals$effectTimers(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        HudEffects.timers(g);
    }

    /**
     * Only the crosshair sprite: vanilla's conditions and attack indicator stay as they are. A client that draws its
     * crosshair another way (Lunar may) keeps its own instead of failing to start.
     */
    @WrapOperation(method = "extractCrosshair", require = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
    private void fellesvisuals$shapedCrosshair(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier sprite,
            int x, int y, int width, int height, Operation<Void> original) {
        if (!HudEffects.shapedCrosshair(g)) original.call(g, pipeline, sprite, x, y, width, height);
    }

    /** Minecraft's crosshair attack indicator stands down while one of ours is chosen. */
    @WrapOperation(method = "extractCrosshair", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object fellesvisuals$attackIndicator(net.minecraft.client.OptionInstance<?> option, Operation<Object> original) {
        Object value = original.call(option);
        return value == net.minecraft.client.AttackIndicatorStatus.CROSSHAIR && dev.felle.visuals.uilab.hud.AttackIndicator.replacesVanilla()
                ? net.minecraft.client.AttackIndicatorStatus.OFF : value;
    }

    @Inject(method = "extractCrosshair", at = @At("TAIL"))
    private void fellesvisuals$crosshair(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        HudEffects.crosshair(g);
    }

    @Inject(method = "extractScoreboardSidebar", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideScoreboard(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        if (HudRuntime.hidesVanillaScoreboard()) ci.cancel();
    }

    @Inject(method = "extractBossOverlay", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideBossBars(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        if (HudRuntime.enabled() && HudRuntime.profile().hideBossBars) ci.cancel();
    }
}
