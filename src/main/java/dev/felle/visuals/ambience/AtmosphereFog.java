package dev.felle.visuals.ambience;

import dev.felle.visuals.FellesVisualsClient;
import net.minecraft.client.Minecraft;

/** Whether any of our effects is currently pulling the fog in (biome ambience, rain mist, arena fog). */
public final class AtmosphereFog {
    private AtmosphereFog() {}

    public static boolean shortened() {
        var s = FellesVisualsClient.settings();
        if (s.ambience && BiomeAmbience.skyFog() > 0.01f) return true;
        if (s.ironArena && dev.felle.visuals.pvp.IronArena.presence() > 0.01f) return true;
        var level = Minecraft.getInstance().level;
        return s.weatherMist && (s.premiumPrecipitation || dev.felle.visuals.weather.WeatherController.snowfall() > 0f)
                && level != null && level.canHaveWeather() && level.getRainLevel(1f) > 0.01f;
    }
}
