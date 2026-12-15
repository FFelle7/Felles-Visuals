package dev.felle.visuals.weather;

import dev.felle.visuals.SkySettings;
import java.nio.file.Files;
import java.nio.file.Path;

/** Weather modes: Flurry's retirement and Blizzard. Snow itself is vanilla's, so there is nothing else to simulate. No game needed. */
public final class BlizzardTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        flurryIsGoneAndOldSettingsStillLoad();
        blizzardModeLevels();
        customSnowSettingsAreGone();
        weatherDetail();
        precipitationCull();
        weatherContext();
        System.out.println("Blizzard tests passed: " + checks + " checks");
    }

    private static void flurryIsGoneAndOldSettingsStillLoad() throws Exception {
        for (WeatherMode mode : WeatherMode.values()) check(!mode.name().equals("FLURRIES"), "Flurry is no longer a mode");
        check(WeatherMode.parse("FLURRIES") == WeatherMode.SNOW, "an old Flurry setting becomes plain snow");
        check(WeatherMode.parse("BLIZZARD") == WeatherMode.BLIZZARD, "Blizzard parses");
        check(WeatherMode.parse("HAIL") == WeatherMode.WORLD && WeatherMode.parse(null) == WeatherMode.WORLD, "anything else follows the world");
        Files.createDirectories(Path.of("build"));
        Path file = Files.createTempFile(Path.of("build"), "blizzard-settings-", ".json");
        try {
            Files.writeString(file, "{\"weather\":\"FLURRIES\"}");
            check(SkySettings.load(file).weather == WeatherMode.SNOW, "a saved Flurry loads as snow");
            Files.writeString(file, "{\"weather\":\"BLIZZARD\"}");
            check(SkySettings.load(file).weather == WeatherMode.BLIZZARD, "a saved Blizzard loads");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void blizzardModeLevels() {
        check(WeatherMode.BLIZZARD.rain() == 1f && WeatherMode.BLIZZARD.thunder() == 0f, "a blizzard is full precipitation without lightning");
        check(WeatherMode.BLIZZARD.snowy() && WeatherMode.SNOW.snowy() && !WeatherMode.RAIN.snowy() && !WeatherMode.THUNDER.snowy(), "snowy modes");
    }

    /** Settings saved by the retired custom snowfall are ignored, not an error. */
    private static void customSnowSettingsAreGone() throws Exception {
        Path file = Files.createTempFile(Path.of("build"), "old-snow-", ".json");
        try {
            Files.writeString(file, "{\"snowDensity\":1.5,\"snowFlakeSize\":2,\"blowingSnow\":true,\"weather\":\"SNOW\"}");
            check(SkySettings.load(file).weather == WeatherMode.SNOW, "old snow settings do not stop the file loading");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void weatherDetail() throws Exception {
        SkySettings s = new SkySettings();
        check(s.snowDrift == 0, "vanilla snow motion by default");
        Path file = Files.createTempFile(Path.of("build"), "weather-detail-", ".json");
        try {
            s.rainBands = 0.12f; s.snowDrift = 0.84f;
            s.save(file);
            var read = SkySettings.load(file);
            check(read.rainBands == s.rainBands && read.snowDrift == s.snowDrift, "weather detail persists");
            Files.writeString(file, "{\"rainBands\":7,\"snowDrift\":-1}");
            read = SkySettings.load(file);
            check(read.rainBands == 1 && read.snowDrift == 0, "weather detail clamps");
        } finally { Files.deleteIfExists(file); }
        float a = PrecipitationBuilder.band(29_999_994.20, -29_000_000.0);
        float b = PrecipitationBuilder.band(29_999_994.25, -29_000_000.0);
        check(a != b && Math.abs(a - b) < 0.04, "motion retains sub-block precision near border");
    }

    private static void weatherContext() {
        Object level = new Object();
        int rain = WeatherMode.RAIN.ordinal(), snow = WeatherMode.SNOW.ordinal();
        WeatherColumnCache.ensureContext(level, rain);
        WeatherColumnCache.putHeight(-7, 9, 94);
        WeatherColumnCache.putPrecipitation(-7, 9, 123L, net.minecraft.world.level.biome.Biome.Precipitation.RAIN);
        WeatherColumnCache.ensureContext(level, rain);
        check(WeatherColumnCache.getHeightOrMiss(-7, 9) == 94, "repeated context keeps valid heights");
        check(WeatherColumnCache.getPrecipitation(-7, 94, 9, 123L) != null, "same level retains precipitation");
        WeatherColumnCache.ensureContext(level, snow);
        check(WeatherColumnCache.getPrecipitation(-7, 94, 9, 123L) == null, "changing weather invalidates rain");
        WeatherColumnCache.putHeight(-7, 9, 101);
        WeatherColumnCache.reset();
        check(WeatherColumnCache.getHeightOrMiss(-7, 9) == Integer.MIN_VALUE, "disconnect drops old roof heights");
        WeatherColumnCache.ensureContext(level, snow);
        WeatherColumnCache.putHeight(-7, 9, 88);
        WeatherColumnCache.ensureContext(new Object(), snow);
        check(WeatherColumnCache.getHeightOrMiss(-7, 9) == Integer.MIN_VALUE, "a different world starts clean");
        WeatherColumnCache.reset();
    }

    private static void precipitationCull() {
        SkySettings s = new SkySettings();
        s.premiumPrecipitation = true;
        s.snowDrift = 1f;
        // A 40-block column leaning 0.48 blocks per block of fall can cross the camera.
        float headwind = PrecipitationBuilder.behindCutoff(20, 0, -1, s);
        check(headwind <= -19.2f, "a headwind keeps visible rain rooted behind us");
        check(PrecipitationBuilder.behindCutoff(20, 0, 1, s) == -4.5f, "a tailwind leans away");
        check(PrecipitationBuilder.behindCutoff(8, 0, -1, s) > headwind, "short columns use their own radius");
        float up = PrecipitationBuilder.behindCutoff(20, -45, 0, s);
        check(up <= -21 && up == PrecipitationBuilder.behindCutoff(20, 45, 0, s), "pitch exposes both ends");
        s.premiumPrecipitation = false;
        check(PrecipitationBuilder.behindCutoff(20, 0, -1, s) <= -6.5f, "drifting snow gets a wind margin");
        s.snowDrift = 0;
        check(PrecipitationBuilder.behindCutoff(20, 0, -1, s) == -4.5f, "straight columns ignore wind");
    }

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
}
