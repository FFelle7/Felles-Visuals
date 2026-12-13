package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.contextualbar.ContextualBar;
import net.minecraft.client.gui.contextualbar.ExperienceBar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The experience bar in the interface's style, lifted with the glass hotbar. */
@Mixin(ExperienceBar.class)
abstract class ExperienceBarGlassMixin {
    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$experience(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ContextualBar bar = (ContextualBar) this;
        int left = bar.left(mc.getWindow()), top = bar.top(mc.getWindow());
        GlassHud.beginLift(graphics);
        boolean handled = GlassHud.experience(graphics, mc.player, left, top);
        if (handled) {
            GlassHud.endLift(graphics);
            ci.cancel();
        }
    }

    @Inject(method = "extractBackground", at = @At("RETURN"))
    private void fellesvisuals$endExperience(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (Minecraft.getInstance().player != null) GlassHud.endLift(graphics);
    }
}
