package dev.felle.visuals.mixin;

import dev.felle.visuals.share.ChatShare;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The mod's own chat links ([Apply], [Undo]) are handled here and never sent to the server. */
@Mixin(Screen.class)
abstract class ChatShareClickMixin {
    @Inject(method = "defaultHandleGameClickEvent", at = @At("HEAD"), cancellable = true)
    private static void fellesvisuals$presetClick(ClickEvent event, Minecraft minecraft, Screen activeScreen, CallbackInfo ci) {
        if (event instanceof ClickEvent.Custom custom && ChatShare.handleClick(custom)) ci.cancel();
    }
}
