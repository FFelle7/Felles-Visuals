package dev.felle.visuals.weather;

import dev.felle.visuals.FellesVisualsClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/** A low, looping rush of air that swells with each gust and quietens indoors. */
final class WindSound extends AbstractTickableSoundInstance {
    private float outdoors = 1f;

    WindSound() {
        super(SoundEvents.ELYTRA_FLYING, SoundSource.WEATHER, RandomSource.create());
        looping = true;
        delay = 0;
        relative = true;
        attenuation = SoundInstance.Attenuation.NONE;
        volume = 0.0001f;
        pitch = 0.5f;
    }

    @Override public void tick() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null || !FellesVisualsClient.settings().windSound) { stop(); return; }
        boolean sky = client.level.canSeeSky(BlockPos.containing(client.player.getEyePosition()));
        outdoors += ((sky ? 1f : 0.25f) - outdoors) * 0.05f;
        float wind = WeatherController.windStrength(), gust = WeatherController.windGust();
        volume = Math.clamp((wind - 0.18f) * 0.42f, 0f, 0.45f) * outdoors + 0.0001f;
        pitch = 0.42f + 0.18f * gust + 0.08f * wind;
        if (wind < 0.12f) stop();
    }

    @Override public boolean canStartSilent() { return true; }
}
