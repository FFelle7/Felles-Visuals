package dev.felle.visuals.smoke.mixin;

import com.mojang.renderpearl.backend.opengl.GlDebug;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Development-only diagnostic: identify which GL call emits invalid-operation messages during reload. */
@Mixin(GlDebug.class)
abstract class GlDebugSmokeMixin {
    @Unique private static final Logger FELLES_SMOKE_GL = LoggerFactory.getLogger("FellesVisualsSmokeGL");
    @Unique private static int fellesvisuals$reported;

    @ModifyVariable(method = "enableDebugCallback", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static boolean fellesvisuals$synchronousDiagnostics(boolean synchronous) {
        return synchronous || Boolean.getBoolean("fellesvisuals.smoke");
    }

    @Inject(method = "printDebugLog(IIIIIJJ)V", at = @At("HEAD"))
    private void fellesvisuals$traceInvalidOperation(int source, int type, int id, int severity, int length,
            long message, long userParam, CallbackInfo ci) {
        if (id == 1282 && Boolean.getBoolean("fellesvisuals.smoke") && fellesvisuals$reported++ < 16) {
            FELLES_SMOKE_GL.error("Smoke GL invalid operation diagnostic #{}: {}", fellesvisuals$reported,
                    org.lwjgl.opengl.GLDebugMessageCallback.getMessage(length, message),
                    new Throwable("GL 1282 callback origin"));
        }
    }
}
