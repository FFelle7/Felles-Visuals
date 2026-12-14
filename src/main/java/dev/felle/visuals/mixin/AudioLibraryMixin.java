package dev.felle.visuals.mixin;

import com.mojang.blaze3d.audio.Library;
import dev.felle.visuals.audio.SoundEqEngine;
import java.nio.IntBuffer;
import org.lwjgl.system.MemoryStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Requests auxiliary sends on OpenAL context creation and tracks context lifecycle for the Sound Equalizer. */
@Mixin(Library.class)
public abstract class AudioLibraryMixin {
    @Shadow private long currentDevice;

    @Inject(method = "createAttributes", at = @At("RETURN"), cancellable = true)
    private void fv$audioAttributes(MemoryStack stack, boolean enableHrtf, CallbackInfoReturnable<IntBuffer> cir) {
        cir.setReturnValue(SoundEqEngine.extendAttributes(stack, cir.getReturnValue()));
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void fv$audioAfterInit(CallbackInfo ci) {
        SoundEqEngine.onContextCreated(this.currentDevice);
    }

    @Inject(method = "cleanup", at = @At("HEAD"))
    private void fv$audioBeforeCleanup(CallbackInfo ci) {
        SoundEqEngine.onContextDestroyed();
    }
}
