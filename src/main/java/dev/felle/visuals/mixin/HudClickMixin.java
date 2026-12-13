package dev.felle.visuals.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.felle.visuals.uilab.hud.HudData;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts attack and use presses as they happen, for clicks per second. */
@Mixin(KeyMapping.class)
abstract class HudClickMixin {
    @Inject(method = "click", at = @At("HEAD"))
    private static void fellesvisuals$countClick(InputConstants.Key key, CallbackInfo ci) {
        var client = Minecraft.getInstance();
        if (client == null || client.options == null) return;
        if (client.options.keyAttack.matches(key)) HudData.INSTANCE.click(true);
        else if (client.options.keyUse.matches(key)) HudData.INSTANCE.click(false);
    }
}
