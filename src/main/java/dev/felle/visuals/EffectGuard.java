package dev.felle.visuals;

import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** One instance per subsystem. Shared by its tick and render callbacks on the client thread. */
public enum EffectGuard {
    ARENA, PETALS, SURFACES, SPLASHES, CAPES, SYNC, KILL_LAB, PORTALS, TRAVEL, WORLD_COLORS,
    BIOME, DIMENSION, COLOR_LIGHT, DYNAMIC_LIGHT, WET_REFLECTIONS, POST, ENTITY_REFLECTIONS, NATIVE_SHADERS;

    private boolean failed;
    private static String paused = "";

    /** Only rebuilt on failure or recovery, never during ordinary rendering. */
    public static String paused() { return paused; }

    /** Hot hooks with several arguments can check this without capturing a callback per invocation. */
    public boolean isPaused() { return failed; }

    /** Pause before cleanup so callbacks caused by invalidation cannot resubmit failed work. */
    public void pause(RuntimeException error, Runnable cleanup) {
        if (failed) return;
        failed = true;
        if (cleanup != null) {
            try {
                cleanup.run();
            } catch (RuntimeException secondary) {
                if (secondary != error) error.addSuppressed(secondary);
            }
        }
        String label = name().replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        paused = paused.isEmpty() ? label : paused + ", " + label;
        Logger.getLogger("FellesVisuals").log(Level.SEVERE,
            "FellesVisuals paused " + name() + " after an error. Reload resources or change worlds to retry.", error);
    }

    // False means that this submission threw. Abandon the remainder of this render pass,
    // preserving the engine's cleanup boundary. Future passes skip only the failed subsystem.
    <T> boolean run(T context, Consumer<T> callback) {
        return run(context, callback, null);
    }

    <T> boolean run(T context, Consumer<T> callback, Runnable cleanup) {
        if (failed) return true;
        try {
            callback.accept(context);
            return true;
        } catch (RuntimeException error) {
            pause(error, cleanup);
            return false;
        }
    }

    static void retry() {
        for (var effect : values()) effect.failed = false;
        paused = "";
    }
}
