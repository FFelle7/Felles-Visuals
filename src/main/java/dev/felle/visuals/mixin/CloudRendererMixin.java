package dev.felle.visuals.mixin;

import dev.felle.visuals.sky.PremiumSkyRenderer;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CloudRenderer.class)
abstract class CloudRendererMixin {
    @Inject(method = {"render", "renderOit"}, at = @At("HEAD"), cancellable = true)
    private void fellesvisuals$clouds(CallbackInfo ci) {
        // A sky with clouds of its own replaces Minecraft's; one without (a space sky) can keep them if asked.
        var settings = dev.felle.visuals.FellesVisualsClient.settings();
        if (PremiumSkyRenderer.active() && !(settings.spaceClouds && !settings.style.hasClouds())) ci.cancel();
    }
}
