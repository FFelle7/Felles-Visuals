package dev.felle.visuals.mixin;

import dev.felle.visuals.share.ChatShare;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Every chat line (player, server or client) passes here; shared presets in it get an [Apply] link. */
@Mixin(ChatComponent.class)
abstract class ChatShareLinkMixin {
    @ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Component fellesvisuals$presetLinks(Component contents) {
        try {
            return ChatShare.decorate(contents);
        } catch (RuntimeException error) {
            return contents;
        }
    }
}
