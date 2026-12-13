package dev.felle.visuals.mixin;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.uilab.GlassHud;
import dev.felle.visuals.uilab.GlassHud.Element;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.contextualbar.ContextualBar;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft's own health, armour, hunger, air and mount health, which the interface can hide or recolour, and the
 * experience level in its own colour. All of it rises with a lifted glass hotbar.
 */
@Mixin(Hud.class)
abstract class HudStatusBarsMixin {
    private static final String BLIT = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V";

    @Inject(method = "extractPlayerHealth", at = @At("HEAD"))
    private void fellesvisuals$liftBars(GuiGraphicsExtractor graphics, CallbackInfo ci) { GlassHud.beginLift(graphics); }

    @Inject(method = "extractPlayerHealth", at = @At("RETURN"))
    private void fellesvisuals$endLiftBars(GuiGraphicsExtractor graphics, CallbackInfo ci) { GlassHud.endLift(graphics); }

    @Inject(method = "extractVehicleHealth", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$mount(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (GlassHud.mountHidden()) { ci.cancel(); return; }
        GlassHud.beginLift(graphics);
    }

    @Inject(method = "extractVehicleHealth", at = @At("RETURN"))
    private void fellesvisuals$endMount(GuiGraphicsExtractor graphics, CallbackInfo ci) { GlassHud.endLift(graphics); }

    @Inject(method = "extractHearts", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideHearts(CallbackInfo ci) { if (GlassHud.hidden(Element.HEALTH)) ci.cancel(); }

    @Inject(method = "extractArmor", at = @At("HEAD"), cancellable = true)
    private static void fellesvisuals$hideArmor(CallbackInfo ci) { if (GlassHud.hidden(Element.ARMOR)) ci.cancel(); }

    @Inject(method = "extractFood", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideFood(CallbackInfo ci) { if (GlassHud.hidden(Element.FOOD)) ci.cancel(); }

    @Inject(method = "extractAirBubbles", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$hideAir(CallbackInfo ci) { if (GlassHud.hidden(Element.AIR)) ci.cancel(); }

    @Redirect(method = "extractHeart", at = @At(value = "INVOKE", target = BLIT))
    private void fellesvisuals$heart(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier id, int x, int y, int w, int h) {
        GlassHud.sprite(g, pipeline, id, x, y, w, h, Element.HEALTH);
    }

    @Redirect(method = "extractArmor", at = @At(value = "INVOKE", target = BLIT))
    private static void fellesvisuals$armor(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier id, int x, int y, int w, int h) {
        GlassHud.sprite(g, pipeline, id, x, y, w, h, Element.ARMOR);
    }

    @Redirect(method = "extractFood", at = @At(value = "INVOKE", target = BLIT))
    private void fellesvisuals$food(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier id, int x, int y, int w, int h) {
        GlassHud.sprite(g, pipeline, id, x, y, w, h, Element.FOOD);
    }

    @Redirect(method = "extractAirBubbles", at = @At(value = "INVOKE", target = BLIT))
    private void fellesvisuals$air(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier id, int x, int y, int w, int h) {
        GlassHud.sprite(g, pipeline, id, x, y, w, h, Element.AIR);
    }

    @Redirect(method = "extractHotbarAndDecorations", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/contextualbar/ContextualBar;extractExperienceLevel(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;I)V"))
    private void fellesvisuals$level(GuiGraphicsExtractor graphics, Font font, int level) {
        GlassHud.beginLift(graphics);
        if (!GlassHud.experienceLevel(graphics, font, level)) ContextualBar.extractExperienceLevel(graphics, font, level);
        GlassHud.endLift(graphics);
    }
}
