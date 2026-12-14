package dev.felle.visuals.audio;

import net.minecraft.client.sounds.SoundEngineExecutor;

/** Exposes {@link net.minecraft.client.sounds.SoundEngine}'s loaded flag and sound-thread executor. */
public interface SoundEngineAccess {
    boolean fv$loaded();
    SoundEngineExecutor fv$executor();
}
