package dev.felle.visuals.mixin;

import com.mojang.blaze3d.audio.Channel;
import dev.felle.visuals.audio.ChannelSourceAccess;
import dev.felle.visuals.audio.SoundEqEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Exposes OpenAL source handles and unregisters them when a sound channel is destroyed. */
@Mixin(Channel.class)
public abstract class AudioChannelMixin implements ChannelSourceAccess {
    @Shadow @Final private int source;

    @Override
    public int fv$source() {
        return this.source;
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void fv$audioOnDestroy(CallbackInfo ci) {
        SoundEqEngine.onSourceDestroyed(this.source);
    }
}
