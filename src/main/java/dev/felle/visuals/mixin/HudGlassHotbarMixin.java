package dev.felle.visuals.mixin;

import dev.felle.visuals.uilab.GlassUi;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class HudGlassHotbarMixin {
    @Inject(method = "extractItemHotbar", at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$glassHotbar(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (!GlassUi.hotbarOn()) return;
        Minecraft client = Minecraft.getInstance();
        if (!(client.getCameraEntity() instanceof Player player)) return;
        float charge = client.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR && client.player != null
            ? client.player.getAttackStrengthScale(0f) : 1f;
        GlassUi.hotbar(graphics, graphics.guiWidth() / 2, graphics.guiHeight(), player, charge);
        ci.cancel();
    }
}
