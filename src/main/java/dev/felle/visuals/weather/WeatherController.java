package dev.felle.visuals.weather;

import dev.felle.visuals.FellesVisualsClient;
import java.util.random.RandomGenerator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side weather: the eased override of rain and thunder levels, atmospheric lightning for the
 * premium sky, delayed thunder and world flashes. Runs on the client thread only.
 */
public final class WeatherController {
    /** Per-tick easing; a full change takes about 2.5 seconds, like a quick vanilla weather turn. */
    static final float EASE_PER_TICK = 0.02f;

    private static final LightningScheduler LIGHTNING = new LightningScheduler(RandomGenerator.getDefault());
    private static float blend, forcedRain, forcedThunder;
    private static long lastThunderCheckMs;
    private static final WindField WIND = new WindField(RandomGenerator.getDefault());
    private static WindSound windSound;
    /** Eased storm, blizzard and local snowfall strengths. */
    private static float storm, blizzard, snowfall;

    private WeatherController() {}

    /** Called by the Level mixin for client levels: the rain level the player should see. */
    public static float rain(Level level, float vanilla) {
        if (blend <= 0f || !level.canHaveWeather()) return vanilla;
        return vanilla + (forcedRain - vanilla) * blend;
    }

    /** Called by the Level mixin for client levels. Vanilla thunder is already scaled by rain. */
    public static float thunder(Level level, float vanilla) {
        if (blend <= 0f || !level.canHaveWeather()) return vanilla;
        return vanilla + (forcedThunder * forcedRain - vanilla) * blend;
    }

    public static void tick(Minecraft client) {
        WeatherMode mode = FellesVisualsClient.settings().weather;
        boolean forced = mode != WeatherMode.WORLD;
        ClientLevel level = client.level;
        if (blend <= 0f && level != null) {
            // Start any override from what is visible now, so switching never pops the weather.
            forcedRain = level.getRainLevel(1f);
            forcedThunder = forcedRain > 0.001f ? level.getThunderLevel(1f) / forcedRain : 0f;
        }
        blend = approach(blend, forced ? 1f : 0f);
        if (forced) {
            forcedRain = approach(forcedRain, mode.rain());
            forcedThunder = approach(forcedThunder, mode.thunder());
        }
        long now = System.currentTimeMillis();
        boolean weatherHere = level != null && level.canHaveWeather();
        float rainNow = weatherHere ? level.getRainLevel(1f) : 0f, thunderNow = weatherHere ? level.getThunderLevel(1f) : 0f;
        blizzard = approach(blizzard, blizzardTarget(client, mode, level, weatherHere, thunderNow));
        snowfall = approach(snowfall, snowfallTarget(client, level, weatherHere, rainNow));
        // A blizzard blows harder than rain and gusts like a storm, whether or not it thunders.
        WIND.update(0.05f, windExposure(client, weatherHere) * (1f + 0.45f * blizzard), Math.max(thunderNow, 0.85f * blizzard), rainNow);
        storm = thunderNow;
        if (client.player != null && weatherHere) {
            updateWindSound(client);
        }
        if (level == null || !level.canHaveWeather() || client.player == null) {
            lastThunderCheckMs = now;
            return;
        }
        // Synthetic flashes are drawn by the sky shader at the selected intensity. Vanilla's
        // world flash is binary and would turn even the lowest setting into a full-bright flash.
        LIGHTNING.update(now, level.getThunderLevel(1f), FellesVisualsClient.settings().thunderFrequency);
        for (LightningScheduler.Strike due : LIGHTNING.thunderDue(lastThunderCheckMs, now)) playThunder(client, level, due);
        lastThunderCheckMs = now;
    }

    /**
     * Wind always blows; the weather sets how hard. It picks up with height (calm in valleys, strong on peaks) and
     * only drafts stir where there is no weather, like the Nether and the End. {@code windStrength} scales it all;
     * players never change it, the visual tests do.
     */
    private static float windExposure(Minecraft client, boolean weatherHere) {
        if (client.level == null || client.player == null) return 0f;
        float scale = FellesVisualsClient.settings().windStrength * 2f;
        if (!weatherHere) return 0.35f * scale;
        float height = Math.clamp(0.85f + (float) (client.player.getY() - 63) / 160f, 0.85f, 1.5f);
        return height * scale;
    }

    public static float windStrength() { return WIND.strength(); }
    public static float windGust() { return WIND.gust(); }
    public static float windX() { return WIND.dirX() * WIND.strength(); }
    public static float windZ() { return WIND.dirZ() * WIND.strength(); }
    public static double windOffsetX() { return WIND.offsetX(); }
    public static double windOffsetZ() { return WIND.offsetZ(); }
    /** Wind heading as a unit vector, defined even in calm air (snow drifts gently along it). */
    public static float windDirX() { return WIND.dirX(); }
    public static float windDirZ() { return WIND.dirZ(); }
    /** Current thunder level of the client view (0..1), sampled each tick. */
    public static float storm() { return storm; }

    /** How much of a blizzard the view is in (0..1): the chosen mode, or real snow under thunder. */
    public static float blizzard() { return blizzard; }

    /** How heavily it is snowing where you stand (0..1), by any means: the chosen mode or the world's own snow. */
    public static float snowfall() { return Math.max(snowfall, blizzard); }

    private static float snowfallTarget(Minecraft client, ClientLevel level, boolean weatherHere, float rainNow) {
        if (!weatherHere || client.player == null || rainNow < 0.05f) return 0f;
        return level.getPrecipitationAt(client.player.blockPosition()) == net.minecraft.world.level.biome.Biome.Precipitation.SNOW ? rainNow : 0f;
    }

    private static float blizzardTarget(Minecraft client, WeatherMode mode, ClientLevel level, boolean weatherHere, float thunderNow) {
        if (mode == WeatherMode.BLIZZARD) return weatherHere ? 1f : 0f;
        if (mode != WeatherMode.WORLD || !weatherHere || client.player == null || thunderNow < 0.25f) return 0f;
        boolean snowing = level.getPrecipitationAt(client.player.blockPosition()) == net.minecraft.world.level.biome.Biome.Precipitation.SNOW;
        return snowing ? Math.clamp((thunderNow - 0.25f) / 0.5f, 0f, 1f) : 0f;
    }

    /** Snow mode: wherever it would rain, it snows instead (client view only). */
    public static net.minecraft.world.level.biome.Biome.Precipitation precipitation(net.minecraft.world.level.biome.Biome.Precipitation vanilla) {
        WeatherMode mode = FellesVisualsClient.settings().weather;
        if (vanilla == net.minecraft.world.level.biome.Biome.Precipitation.RAIN && mode.snowy())
            return net.minecraft.world.level.biome.Biome.Precipitation.SNOW;
        return vanilla;
    }

    private static void updateWindSound(Minecraft client) {
        if (!FellesVisualsClient.settings().windSound || WIND.strength() < 0.2f) return;
        if (windSound == null || windSound.isStopped() || !client.getSoundManager().isActive(windSound)) {
            windSound = new WindSound();
            client.getSoundManager().play(windSound);
        }
    }

    /** Real lightning (a server bolt) flashed the world: light the sky toward the nearest bolt. */
    public static void onVanillaFlash(ClientLevel level) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return;
        Vec3 eye = client.player.getEyePosition();
        float azimuth = (float) (Math.random() * Math.PI * 2), distance = 300f;
        double best = Double.MAX_VALUE;
        for (LightningBolt bolt : level.getEntitiesOfClass(LightningBolt.class, new AABB(eye, eye).inflate(512))) {
            double d = bolt.position().distanceToSqr(eye);
            if (d < best) {
                best = d;
                Vec3 to = bolt.position().subtract(eye);
                azimuth = (float) Math.atan2(to.z, to.x);
                distance = (float) Math.sqrt(d);
            }
        }
        LIGHTNING.addExternal(System.currentTimeMillis(), azimuth, distance);
    }

    /** Settings preview: a strike in front of the player, with thunder, regardless of the weather. */
    public static void previewStrike() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return;
        float azimuth = (float) Math.toRadians(client.player.getYRot() + 90f + (Math.random() - 0.5) * 40);
        LIGHTNING.addPreview(System.currentTimeMillis(), azimuth);
    }

    /** Short live description for the settings hub. */
    public static String status() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return "Join a world to see the weather";
        if (!level.canHaveWeather()) return "No weather in this dimension";
        float rain = level.getRainLevel(1f), thunder = level.getThunderLevel(1f);
        WeatherMode mode = FellesVisualsClient.settings().weather;
        String seen = blizzard > 0.5f ? "Blizzard" : thunder > 0.5f ? "Thunderstorm" : rain > 0.2f ? (mode.snowy() ? "Snow" : "Rain") : "Clear";
        return (mode == WeatherMode.WORLD ? "Following the server" : "Client override") + " · " + seen
                + " · rain " + Math.round(rain * 100) + "%";
    }

    /**
     * Rain as a light, neutral grey-blue mist. Vanilla's rain fog starts 160 blocks behind the camera and keeps
     * blue over red/green (purple at dusk), which washed the whole view; instead the near field stays clear and
     * the haze gathers in the distance, a storm closing it in somewhat. The premium sky blends onto this colour.
     */
    public static void applyRainMist(net.minecraft.client.Camera camera, ClientLevel level, net.minecraft.client.renderer.fog.FogData fog) {
        var settings = FellesVisualsClient.settings();
        if (fog == null || level == null || !settings.weatherMist) return;
        if (camera.getFluidInCamera() != net.minecraft.world.level.material.FogType.NONE || !level.canHaveWeather()) return;
        if (camera.entity() instanceof net.minecraft.world.entity.LivingEntity living
                && (living.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)
                || living.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS))) return;
        float snow = snowfall();
        if (!settings.premiumPrecipitation && snow <= 0f) return;
        float rain = level.getRainLevel(1f);
        if (rain <= 0.01f) return;
        float thunder = level.getThunderLevel(1f);
        float exposure = Math.clamp(level.getBrightness(net.minecraft.world.level.LightLayer.SKY, camera.blockPosition()) / 8f, 0f, 1f);
        float weight = rain * lerp(1f, exposure, snow) * (settings.premiumPrecipitation ? 1f : snow);
        if (weight <= 0f) return;
        // A clear foreground leaves nearby needles and flakes legible. Gusts bring the far treeline in and out of view.
        float mist = settings.mistDistance * (1f - 0.18f * thunder);
        float snowEnd = Math.max(20f, mist * 0.53f);
        float blizzardEnd = Math.max(14f, mist * (0.28f - 0.07f * WIND.gust()));
        float end = lerp(lerp(mist, snowEnd, snow), blizzardEnd, blizzard);
        fog.environmentalEnd = Math.min(fog.environmentalEnd, lerp(fog.environmentalEnd, end, weight));
        float clearFraction = lerp(lerp(0.42f - 0.06f * thunder, 0.10f, snow), 0.035f, blizzard);
        float start = lerp(fog.environmentalStart, end * clearFraction, weight);
        fog.environmentalStart = Math.min(start, fog.environmentalEnd * 0.85f);
        // Use the scene's own ambient light. The brighter overcast in Snow cools to blue-grey in a blizzard.
        float lum = fog.color.x() * 0.3f + fog.color.y() * 0.59f + fog.color.z() * 0.11f;
        float mix = lerp(0.75f, 0.96f, snow) * weight, flash = 1f + 0.6f * worldFlash();
        float red = lerp(lerp(0.95f, 1.18f, snow), 0.90f, blizzard);
        float green = lerp(lerp(0.99f, 1.21f, snow), 1.04f, blizzard);
        float blue = lerp(lerp(1.05f, 1.25f, snow), 1.24f, blizzard);
        fog.color.set(Math.min(1f, lerp(fog.color.x(), lum * red, mix) * flash),
                Math.min(1f, lerp(fog.color.y(), lum * green, mix) * flash),
                Math.min(1f, lerp(fog.color.z(), lum * blue, mix) * flash), 1f);
    }

    /**
     * Lightning briefly lifts sky light (treetops, open ground; shelters stay dark). It follows the sky flash, so the
     * same safety limit holds: never more than three peaks a second. Hide Lightning Flashes disables it.
     */
    public static float worldFlash() {
        if (Minecraft.getInstance().options.hideLightningFlash().get()) return 0f;
        long now = System.currentTimeMillis();
        LightningScheduler.Strike strike = LIGHTNING.active(now);
        if (strike == null) return 0f;
        return LightningScheduler.intensity(strike, now) * FellesVisualsClient.settings().thunderFlash * 0.28f;
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** Lightning uniforms for the sky: direction xyz, flash intensity and bolt seed. */
    public static float[] skyLightning() {
        long now = System.currentTimeMillis();
        LightningScheduler.Strike strike = LIGHTNING.active(now);
        if (strike == null) return new float[] {0f, 0.2f, 1f, 0f, 0f};
        float intensity = LightningScheduler.intensity(strike, now) * FellesVisualsClient.settings().thunderFlash;
        // Accessibility: "Hide Lightning Flashes" keeps a faint bolt but no bright sky flash.
        if (Minecraft.getInstance().options.hideLightningFlash().get()) intensity = Math.min(intensity, 0.12f);
        float cosElevation = (float) Math.cos(strike.topElevation());
        return new float[] {
                (float) Math.cos(strike.azimuth()) * cosElevation,
                (float) Math.sin(strike.topElevation()),
                (float) Math.sin(strike.azimuth()) * cosElevation,
                intensity, strike.seed()};
    }

    private static void playThunder(Minecraft client, ClientLevel level, LightningScheduler.Strike strike) {
        Vec3 eye = client.player.getEyePosition();
        // Positional: the rumble comes from the strike's direction; nearer strikes are louder and sharper.
        double x = eye.x + Math.cos(strike.azimuth()) * 12, z = eye.z + Math.sin(strike.azimuth()) * 12;
        float volume = Math.clamp(2600f / strike.distance(), 0.35f, 1.6f) * FellesVisualsClient.settings().thunderVolume;
        float pitch = 0.62f + 0.3f * Math.clamp(900f / strike.distance(), 0f, 1f) + (float) Math.random() * 0.08f;
        level.playLocalSound(x, eye.y + 6, z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, volume, pitch, false);
    }

    private static float approach(float value, float target) {
        return value < target ? Math.min(target, value + EASE_PER_TICK) : Math.max(target, value - EASE_PER_TICK);
    }
}
