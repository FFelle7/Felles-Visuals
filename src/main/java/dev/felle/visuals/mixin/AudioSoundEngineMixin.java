package dev.felle.visuals.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.felle.visuals.audio.ChannelSourceAccess;
import dev.felle.visuals.audio.SoundEngineAccess;
import dev.felle.visuals.audio.SoundEqEngine;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Options;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundEngineExecutor;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures the SoundEngine executor and routes newly acquired sound channels through {@link SoundEqEngine}. */
@Mixin(SoundEngine.class)
public abstract class AudioSoundEngineMixin implements SoundEngineAccess {
    @Shadow private boolean loaded;
    @Shadow @Final private SoundEngineExecutor executor;

    @Override
    public boolean fv$loaded() {
        return this.loaded;
    }

    @Override
    public SoundEngineExecutor fv$executor() {
        return this.executor;
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void fv$audioCapture(SoundManager soundManager, Options options, ResourceProvider resourceProvider, CallbackInfo ci) {
        SoundEqEngine.captureEngine((SoundEngine) (Object) this);
    }

    @WrapOperation(method = "play", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;"))
    private Object fv$audioAfterHandle(CompletableFuture<?> future, Operation<Object> original) {
        Object handle = original.call(future);
        if (handle instanceof ChannelAccess.ChannelHandle channelHandle) {
            channelHandle.execute(channel -> SoundEqEngine.routeNew(((ChannelSourceAccess) channel).fv$source()));
        }
        return handle;
    }
}
