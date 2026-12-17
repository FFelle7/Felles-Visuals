package dev.felle.visuals;

import dev.felle.visuals.weather.LightningScheduler;
import dev.felle.visuals.weather.WeatherMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Headless weather checks: flash safety, thunder timing, quiet below storm level, settings. Run with ./gradlew weatherTest. */
public final class WeatherTest {
    public static void main(String[] args) throws Exception {
        flashRateNeverExceedsThreePerSecond();
        thunderFollowsDistance();
        calmWeatherHasNoLightning();
        configurableLightning();
        intensityDecays();
        settingsPersist();
        windFeelsAlive();
        decalsStayBounded();
        newSettingsPersist();
        themePetalPolicy();
        capeFormats();
        capePictures();
        clothBehaves();
        capeLibrary();
        killLab();
        System.out.println("Weather tests passed");
    }

    private static void themePetalPolicy() {
        var sakura = dev.felle.visuals.theme.ThemePetalPolicy.active(true, true, false);
        require(sakura, "Sakura must work outside an arena in the overworld");
        require(!dev.felle.visuals.theme.ThemePetalPolicy.active(true, false, true), "Sakura must not leak into other dimensions");
        require(dev.felle.visuals.theme.ThemePetalPolicy.active(false, true, true), "Arena petals still work without a theme");
        require(!dev.felle.visuals.theme.ThemePetalPolicy.active(false, true, false), "No theme or arena means no petals");
        require(dev.felle.visuals.theme.ThemePetalPolicy.validFloor(true, false), "Sakura petals must accept normal terrain");
        require(!dev.felle.visuals.theme.ThemePetalPolicy.validFloor(false, false), "Arena petals must remain on arena floors");
    }

    /** Ten simulated minutes of heavy storm plus server strikes and previews: never more than 3 peaks per rolling second. */
    private static void flashRateNeverExceedsThreePerSecond() {
        var random = new SplittableRandom(7);
        var scheduler = new LightningScheduler(new SplittableRandom(42));
        List<Long> peaks = new ArrayList<>();
        int strikes = 0;
        for (long now = 0; now < 600_000; now += 50) {
            LightningScheduler.Strike strike = scheduler.update(now, 1f);
            if (random.nextDouble() < 0.02) strike = record(strike, scheduler.addExternal(now, 0f, 200f));
            if (random.nextDouble() < 0.01) strike = record(strike, scheduler.addPreview(now, 1f));
            if (strike != null) {
                strikes++;
                for (int stroke = 0; stroke < strike.strokes(); stroke++) peaks.add(strike.startMs() + stroke * 350L);
            }
        }
        peaks.sort(Long::compare);
        for (int i = 0; i + 3 < peaks.size(); i++)
            require(peaks.get(i + 3) - peaks.get(i) >= 1000, "Four flash peaks within one second at " + peaks.get(i));
        require(strikes > 40, "Storm produced too few strikes: " + strikes);
    }

    private static LightningScheduler.Strike record(LightningScheduler.Strike existing, LightningScheduler.Strike added) {
        return added != null ? added : existing;
    }

    private static void thunderFollowsDistance() {
        var scheduler = new LightningScheduler(new SplittableRandom(3));
        LightningScheduler.Strike strike = null;
        for (long now = 0; strike == null && now < 120_000; now += 50) strike = scheduler.update(now, 1f);
        require(strike != null, "No strike in two minutes of storm");
        long delay = strike.thunderAtMs() - strike.startMs();
        require(Math.abs(delay - strike.distance() / 343f * 1000f) < 2, "Thunder delay must be distance / speed of sound");
        require(scheduler.thunderDue(strike.thunderAtMs() - 1, strike.thunderAtMs()).contains(strike), "Thunder not due on time");
        require(scheduler.thunderDue(strike.startMs(), strike.thunderAtMs() - 1).isEmpty() || delay < 1, "Thunder came early");
        LightningScheduler.Strike silent = scheduler.addExternal(strike.endMs() + 1000, 0f, 150f);
        require(silent != null && !silent.audible(), "Server lightning plays its own thunder; ours must stay silent");
    }

    private static void calmWeatherHasNoLightning() {
        var scheduler = new LightningScheduler(new SplittableRandom(5));
        for (long now = 0; now < 300_000; now += 50) require(scheduler.update(now, 0.2f) == null, "Lightning below storm level");
    }

    private static void configurableLightning() {
        var disabled = new LightningScheduler(new SplittableRandom(5));
        for (long now = 0; now < 120_000; now += 50)
            require(disabled.update(now, 1f, 0f) == null, "Zero frequency disables atmospheric strikes");
        var normal = new LightningScheduler(new SplittableRandom(15));
        var frequent = new LightningScheduler(new SplittableRandom(15));
        int n = 0, f = 0;
        for (long now = 0; now < 600_000; now += 50) {
            if (normal.update(now, 1f, 1f) != null) n++;
            if (frequent.update(now, 1f, 2f) != null) f++;
        }
        require(f > n, "Higher frequency produces more atmospheric strikes");
    }

    private static void intensityDecays() {
        var strike = new LightningScheduler.Strike(1000, 1, 0f, 0.2f, 500f, 1f, true);
        float peak = LightningScheduler.intensity(strike, 1000), later = LightningScheduler.intensity(strike, 1300);
        require(peak > 0.9f && later < 0.1f, "Flash must be sharp and short: " + peak + " -> " + later);
        require(LightningScheduler.intensity(null, 0) == 0f, "No strike, no flash");
        var far = new LightningScheduler.Strike(0, 1, 0f, 0.2f, 4000f, 1f, true);
        require(LightningScheduler.intensity(far, 0) < peak, "Distant strikes are dimmer");
    }

    private static void settingsPersist() throws Exception {
        Files.createDirectories(Path.of("build"));
        Path file = Files.createTempFile(Path.of("build"), "weather-settings-", ".json");
        try {
            SkySettings settings = new SkySettings();
            require(settings.weather == WeatherMode.WORLD && !settings.premiumPrecipitation, "Defaults: follow the world, premium rain off");
            settings.weather = WeatherMode.THUNDER;
            settings.premiumPrecipitation = false;
            settings.save(file);
            SkySettings copy = SkySettings.load(file);
            require(copy.weather == WeatherMode.THUNDER && !copy.premiumPrecipitation, "Weather settings must survive a restart");
            Files.writeString(file, "{\"weather\":\"HAIL\",\"premiumPrecipitation\":\"yes\",\"style\":\"AURORA\"}");
            copy = SkySettings.load(file);
            require(copy.weather == WeatherMode.WORLD && !copy.premiumPrecipitation && copy.style == SkyStyle.AZURE,
                    "Invalid weather values recover individually");
            settings = new SkySettings();
            require(settings.auroraColor == AuroraColor.GREEN, "Aurora defaults to green");
            settings.auroraColor = AuroraColor.VIOLET;
            settings.style = SkyStyle.CAUSTICS;
            settings.save(file);
            copy = SkySettings.load(file);
            require(copy.auroraColor == AuroraColor.VIOLET && copy.style == SkyStyle.CAUSTICS, "New sky styles and aurora colour persist");
            Files.writeString(file, "{\"auroraColor\":\"PLAID\",\"style\":\"NEBULA\"}");
            copy = SkySettings.load(file);
            require(copy.auroraColor == AuroraColor.GREEN && copy.style == SkyStyle.NEBULA, "Invalid aurora colour recovers");
            settings = new SkySettings();
            float[] neutral = settings.styleTint();
            settings.style = SkyStyle.NEBULA;
            require(neutral[0] == 0f && neutral[1] == 1f && settings.styleTint()[0] == 0f && settings.styleTint()[1] == 1f,
                    "Default sky colours leave the shader untouched");
            settings.nebulaHue = SkyTint.PINK.hueFor(SkySettings.NEBULA_BASE_HUE);
            settings.causticsSaturation = 0f;
            settings.save(file);
            copy = SkySettings.load(file);
            require(SkyTint.matching(copy.nebulaHue, copy.nebulaSaturation, SkySettings.NEBULA_BASE_HUE) == SkyTint.PINK.ordinal()
                    && SkyTint.matching(copy.causticsHue, copy.causticsSaturation, SkySettings.CAUSTICS_BASE_HUE) == SkyTint.GRAY.ordinal(),
                    "Nebula and Caustics colours persist and match their presets");
            Files.writeString(file, "{\"nebulaHue\":999,\"causticsSaturation\":\"x\"}");
            copy = SkySettings.load(file);
            require(copy.nebulaHue == 360f && copy.causticsSaturation == 1f, "Out-of-range sky colours recover");
            var music = new dev.felle.visuals.music.config.MusicVisualizerConfig();
            require(!music.lyricsSkyOnly, "Sky-only lyrics are opt-in");
            music.lyricsSkyOnly = true;
            Path musicFile = file.resolveSibling(file.getFileName() + ".music.json");
            music.save(musicFile);
            require(dev.felle.visuals.music.config.MusicVisualizerConfig.load(musicFile).lyricsSkyOnly, "Sky-only lyrics persist");
            require(music.copy().lyricsSkyOnly, "Sky-only lyrics survive copy()");
            Files.deleteIfExists(musicFile);
            require(WeatherMode.THUNDER.rain() == 1f && WeatherMode.THUNDER.thunder() == 1f && WeatherMode.CLEAR.rain() == 0f, "Mode levels");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + ".tmp"));
        }
    }

    /** Calm means calm; otherwise the wind gusts, turns slowly, stays bounded and its travel never jumps. */
    private static void windFeelsAlive() {
        var calm = new dev.felle.visuals.weather.WindField(new SplittableRandom(1));
        for (int i = 0; i < 2000; i++) calm.update(0.05f, 0f, 1f, 1f);
        require(calm.strength() == 0f, "Wind 0 must be calm even in a storm");
        var wind = new dev.felle.visuals.weather.WindField(new SplittableRandom(2));
        float min = Float.MAX_VALUE, max = 0f;
        double lastX = 0, lastZ = 0;
        float firstDir = 0;
        for (int i = 0; i < 20 * 600; i++) {
            wind.update(0.05f, 1f, 1f, 1f);
            if (i == 20 * 30) firstDir = (float) Math.atan2(wind.dirZ(), wind.dirX());
            if (i > 20 * 30) { min = Math.min(min, wind.strength()); max = Math.max(max, wind.strength()); }
            double step = Math.hypot(wind.offsetX() - lastX, wind.offsetZ() - lastZ);
            require(step < 0.1, "Wind travel must be smooth: " + step);
            lastX = wind.offsetX(); lastZ = wind.offsetZ();
        }
        require(max - min > 0.3f, "Gusts must be felt: " + min + ".." + max);
        require(max < 1.6f, "Wind must stay bounded: " + max);
        float lastDir = (float) Math.atan2(wind.dirZ(), wind.dirX());
        require(Math.abs(lastDir - firstDir) > 0.01f, "Wind direction should wander over ten minutes");
        require(averageWind(0f, 0f) < averageWind(1f, 0f) && averageWind(1f, 0f) < averageWind(1f, 1f),
                "Wind follows the weather: a breeze when clear, stronger in rain, strongest in a storm");
        require(averageWind(0f, 0f) > 0.15f, "Clear days still have a breeze");
    }

    private static float averageWind(float weather, float storm) {
        var wind = new dev.felle.visuals.weather.WindField(new SplittableRandom(3));
        double sum = 0;
        int samples = 20 * 600;
        for (int i = 0; i < samples; i++) { wind.update(0.05f, 1f, storm, weather); sum += wind.strength(); }
        return (float) (sum / samples);
    }

    private static void decalsStayBounded() {
        var pool = new dev.felle.visuals.surface.DecalPool(8);
        for (int i = 0; i < 100; i++) pool.add(dev.felle.visuals.surface.DecalPool.FOOTPRINT, i, 0, 0, 0, 0.1f, 0.2f, 0xFF000000, 1000, 10_000, false);
        require(pool.count() == 8, "The decal pool never grows past its capacity");
        require(pool.alpha(0, 1000 + 5000) > 0.9f && pool.alpha(0, 1000 + 9800) < 0.05f && pool.alpha(0, 1000 + 10_001) == 0f, "Decals hold, then fade out");
        require(pool.alpha(0, 1000 + 20) < 0.3f, "Decals fade in");
        pool.add(dev.felle.visuals.surface.DecalPool.RIPPLE, 0, 0, 0, 0, 0.2f, 0.2f, 0xFFFFFFFF, 0, 1000, false);
        int ripple = 100 % 8;
        require(pool.scale(ripple, 100) < pool.scale(ripple, 900), "Ripples open outward");
        pool.clear();
        for (int i = 0; i < 8; i++) require(pool.alpha(i, 5000) == 0f, "Cleared decals are invisible");
    }

    private static void newSettingsPersist() throws Exception {
        Path file = Files.createTempFile(Path.of("build"), "weather-v3-", ".json");
        try {
            SkySettings s = new SkySettings();
            require(!s.ironArena && !s.surfaceMemory && s.windStrength == 0.5f && s.mistDistance == 200f, "New defaults");
            s.weather = WeatherMode.SNOW; s.windStrength = 0.9f; s.rainAmount = 0.4f; s.rainDistance = 18f; s.rainClearRadius = 5f;
            s.rainDenserFar = false; s.mistDistance = 200f; s.mistSky = 1f; s.ironArena = true; s.arenaFog = 0.2f; s.footprints = false; s.surfaceDuration = 2.5f;
            s.weatherMist = false; s.thunderFrequency = 0f; s.thunderVolume = 1.5f; s.thunderFlash = 0.3f;
            s.save(file);
            SkySettings c = SkySettings.load(file);
            require(c.weather == WeatherMode.SNOW && c.windStrength == 0.5f && c.rainAmount == 0.4f && c.rainDistance == 18f && c.rainClearRadius == 5f
                    && !c.rainDenserFar && c.mistDistance == 200f && c.mistSky == 1f && c.ironArena && c.arenaFog == 0.2f && !c.footprints
                    && c.surfaceDuration == 2.5f, "Weather, PvP and surface settings survive a restart; the wind is never saved");
            require(!c.weatherMist && c.thunderFrequency == 0f
                    && c.thunderVolume == 1.5f && c.thunderFlash == 0.3f, "Mist and thunder settings survive a restart");
            Files.writeString(file, "{\"rainDistance\":99,\"mistDistance\":1,\"windStrength\":-3}");
            c = SkySettings.load(file);
            require(c.rainDistance == 20f && c.mistDistance == 24f && c.windStrength == 0.5f, "Out-of-range weather settings are clamped; a saved wind of zero is ignored");
            require(WeatherMode.SNOW.rain() == 1f && WeatherMode.SNOW.thunder() == 0f, "Snow mode is full precipitation without thunder");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void capeFormats() {
        var standard = dev.felle.visuals.cosmetics.CapeFormat.classify(64, 32);
        require(standard.valid() && standard.frames() == 1 && standard.canvasWidth() == 64, "64x32 is a cape");
        var hd = dev.felle.visuals.cosmetics.CapeFormat.classify(512, 256);
        require(hd.valid() && hd.canvasWidth() == 512, "HD capes keep their resolution");
        var classic = dev.felle.visuals.cosmetics.CapeFormat.classify(22, 17);
        require(classic.kind() == dev.felle.visuals.cosmetics.CapeFormat.Kind.CLASSIC && classic.canvasWidth() == 64, "Classic 22x17 capes are padded to 64x32");
        var animated = dev.felle.visuals.cosmetics.CapeFormat.classify(64, 32 * 8);
        require(animated.kind() == dev.felle.visuals.cosmetics.CapeFormat.Kind.ANIMATED && animated.frames() == 8 && animated.frameHeight() == 32, "Stacked frames animate");
        require(!dev.felle.visuals.cosmetics.CapeFormat.classify(100, 50).valid(), "Odd widths are rejected with a reason");
        require(!dev.felle.visuals.cosmetics.CapeFormat.classify(64, 40).valid(), "Wrong ratio is rejected");
        require(!dev.felle.visuals.cosmetics.CapeFormat.classify(2048, 1024).valid(), "Huge images are rejected");
        require(!dev.felle.visuals.cosmetics.CapeFormat.classify(64, 32 * 65).valid(), "Too many frames are rejected");
    }

    /** Writes a 3-frame GIF (red, green, blue) for tests and the smoke client. */
    public static void writeTestGif(Path file, int width, int height) throws Exception {
        var writer = javax.imageio.ImageIO.getImageWritersByFormatName("gif").next();
        try (var out = javax.imageio.ImageIO.createImageOutputStream(Files.newOutputStream(file))) {
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
            for (int color : new int[] {0xFFE03030, 0xFF30C050, 0xFF3070F0}) {
                var frame = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                var g = frame.createGraphics();
                g.setColor(new java.awt.Color(color, true));
                g.fillRect(0, 0, width, height);
                g.setColor(java.awt.Color.WHITE);
                g.fillOval(width / 4, height / 4, width / 2, height / 2);
                g.dispose();
                writer.writeToSequence(new javax.imageio.IIOImage(frame, null, null), null);
            }
            writer.endWriteSequence();
        }
        writer.dispose();
    }

    private static void capePictures() throws Exception {
        require(dev.felle.visuals.cosmetics.CapeImages.supported("Me.JPG") && dev.felle.visuals.cosmetics.CapeImages.supported("a.gif")
                && !dev.felle.visuals.cosmetics.CapeImages.supported("a.txt"), "Common image types are accepted");
        int[] picture = new int[40 * 64];
        java.util.Arrays.fill(picture, 0xFF102030);
        picture[0] = 0xFFFFFFFF;
        int k = dev.felle.visuals.cosmetics.CapeImages.scaleFor(40, 64, 1);
        require(k == 4, "A 40x64 picture maps to a 4x cape (outside panel 40x64): " + k);
        int[] cape = dev.felle.visuals.cosmetics.CapeImages.toCape(picture, 40, 64, k);
        require(cape.length == 64 * k * 32 * k, "Cape canvas is 64x32 times the scale");
        require(cape[(1 * k) * 64 * k + 1 * k] == 0xFFFFFFFF, "The picture's corner lands on the cape's outside corner");
        int inside = cape[(1 * k) * 64 * k + 21 * k + k - 1];
        require(((inside >> 16) & 255) < 255 && ((inside >> 16) & 255) > 100, "The inside is the mirrored picture, darker");
        // The elytra is a thin wing like Minecraft's: the outer face in the wing's shape, nothing else of the slab.
        int row = 64 * k;
        require((cape[(10 * k) * row + 40 * k] >>> 24) == 255, "The outer face of the wing carries the picture");
        require((cape[(10 * k) * row + 28 * k] >>> 24) == 0, "The elytra's underside slab is clear, as in vanilla");
        require((cape[(21 * k) * row + 37 * k] >>> 24) == 0, "Outside the vanilla wing shape is clear");
        require((cape[(15 * k) * row + 22 * k] >>> 24) == 255, "The wing's rim matches vanilla's");
        int[] solid = new int[64 * 32];
        java.util.Arrays.fill(solid, 0xFF336699);
        dev.felle.visuals.cosmetics.CapeImages.repairElytra(solid, 64);
        require((solid[10 * 64 + 28] >>> 24) == 0 && (solid[10 * 64 + 40] >>> 24) == 255 && (solid[5 * 64 + 5] >>> 24) == 255,
                "A cape file painted solid gets the wing shape; the cape itself is untouched");
        int[] classic = new int[64 * 32];
        for (int y = 0; y < 17; y++) for (int x = 0; x < 22; x++) classic[y * 64 + x] = 0xFF884422;
        dev.felle.visuals.cosmetics.CapeImages.repairElytra(classic, 64);
        require((classic[10 * 64 + 40] & 0xFFFFFF) == 0x884422 && (classic[10 * 64 + 28] >>> 24) == 0,
                "A classic cape without elytra art wears its own face on the elytra instead of an invisible one");
        int[] drawn = new int[64 * 32];
        drawn[10 * 64 + 40] = 0xFFFFFFFF;
        drawn[10 * 64 + 28] = 0xFF00FF00;
        dev.felle.visuals.cosmetics.CapeImages.repairElytra(drawn, 64);
        require(drawn[10 * 64 + 28] == 0xFF00FF00, "Elytra art drawn by hand stays exactly as drawn");
        require(dev.felle.visuals.cosmetics.CapeImages.supported("clip.MP4") && dev.felle.visuals.cosmetics.CapeImages.video("a.webm")
                && dev.felle.visuals.cosmetics.CapeImages.animated("a.gif") && !dev.felle.visuals.cosmetics.CapeImages.video("a.gif"),
                "Videos are accepted as animated capes");
        require(dev.felle.visuals.cosmetics.CapeImages.scaleFor(1024, 1536, 12) == 103, "Animated artwork keeps source detail");
        require(dev.felle.visuals.cosmetics.CapeImages.scaleFor(1172, 1920, 12) == 120, "Full-size portrait artwork keeps source detail");
        require(dev.felle.visuals.cosmetics.CapeImages.animatedScaleFor(1172, 1920) == 32, "Animated capes cap upload size");
        require(dev.felle.visuals.cosmetics.CapeImages.animatedScaleFor(40, 64) == 4, "Small animated capes retain their original scale");
        require(java.util.Arrays.equals(dev.felle.visuals.cosmetics.CapeImages.pixelatedDimensions(1024, 1536, 0f), new int[]{32, 16}), "Pixelation minimum is 32x16");
        require(java.util.Arrays.equals(dev.felle.visuals.cosmetics.CapeImages.pixelatedDimensions(1024, 1536, 1f), new int[]{1024, 1536}), "Pixelation maximum keeps original size");
        require(dev.felle.visuals.cosmetics.CapeImages.pixelate(picture, 40, 64, 1f) == picture, "Original setting leaves source pixels unchanged");
        require(dev.felle.visuals.cosmetics.CapeImages.pixelate(picture, 40, 64, 0f).length == 32 * 16, "Minimum setting reduces pixel count");
        Path gif = Files.createTempFile(Path.of("build"), "cape-", ".gif");
        try {
            writeTestGif(gif, 30, 48);
            var read = dev.felle.visuals.cosmetics.CapeImages.read(gif);
            require(read.gif() && read.frames().size() == 3 && read.width() == 30 && read.height() == 48, "GIF frames are read: " + read.frames().size());
            require(read.delays()[0] == 100, "GIFs without a delay play at 10 fps");
            int corner0 = read.frames().get(0)[0], corner2 = read.frames().get(2)[0];
            require((corner0 & 0xFFFFFF) != (corner2 & 0xFFFFFF), "Frames differ (red then blue)");
        } finally {
            Files.deleteIfExists(gif);
        }
    }

    private static void clothBehaves() {
        var c = new dev.felle.visuals.cosmetics.ClothSim();
        for (int i = 0; i < 400; i++) c.update(0.016f, 0f, 0f, 0f, 0f, false, 1f);
        int last = dev.felle.visuals.cosmetics.ClothSim.ROWS - 1, mid = dev.felle.visuals.cosmetics.ClothSim.COLUMNS / 2;
        require(c.y(mid, last) > 0.9f && c.z(mid, last) < 0.25f, "Standing still, the cape hangs down: y=" + c.y(mid, last) + " z=" + c.z(mid, last));
        float restZ = c.z(mid, last);
        for (int i = 0; i < 200; i++) c.update(0.016f, 0f, 5.6f, 0f, 0f, false, 1f);
        require(c.z(mid, last) > restZ + 0.3f, "Sprinting lifts the cape behind you: " + c.z(mid, last));
        for (int r = 0; r < dev.felle.visuals.cosmetics.ClothSim.ROWS; r++)
            for (int col = 0; col < dev.felle.visuals.cosmetics.ClothSim.COLUMNS; col++)
                require(c.y(col, r) < 0.75f ? c.z(col, r) >= 0.0449f : c.z(col, r) > 0f, "Cloth never passes through the back");
        float length = 0;
        for (int r = 0; r + 1 < dev.felle.visuals.cosmetics.ClothSim.ROWS; r++) {
            float dx = c.x(mid, r + 1) - c.x(mid, r), dy = c.y(mid, r + 1) - c.y(mid, r), dz = c.z(mid, r + 1) - c.z(mid, r);
            length += (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        require(Math.abs(length - dev.felle.visuals.cosmetics.ClothSim.LENGTH) < 0.08f, "Cloth does not stretch: " + length);
        for (int i = 0; i < 12; i++) c.update(0.016f, 0f, 5.6f, 0f, 0.06f, false, 1f);
        require(Math.abs(c.x(mid, last)) > 0.01f, "Turning while running swings the cape sideways");
        // No coiling: after hard turning both ways, the bottom edge keeps most of its width.
        for (int i = 0; i < 60; i++) c.update(0.016f, (i % 20 < 10 ? 4f : -4f), 5f, 0f, (i % 20 < 10 ? 0.08f : -0.08f), false, 1f);
        int right = dev.felle.visuals.cosmetics.ClothSim.COLUMNS - 1;
        float wx = c.x(right, last) - c.x(0, last), wy = c.y(right, last) - c.y(0, last), wz = c.z(right, last) - c.z(0, last);
        float width = (float) Math.sqrt(wx * wx + wy * wy + wz * wz);
        require(width > dev.felle.visuals.cosmetics.ClothSim.WIDTH * 0.6f, "The cape keeps its width instead of coiling: " + width);
        var jump = new dev.felle.visuals.cosmetics.ClothSim();
        for (int i = 0; i < 300; i++) jump.update(0.016f, 0f, 0f, 0f, 0f, false, 1f);
        float hanging = jump.z(mid, last);
        for (int i = 0; i < 25; i++) jump.update(0.016f, 0f, 0f, -7f, 0f, false, 1f);
        require(jump.z(mid, last) > hanging + 0.1f, "Falling lifts the cape: " + jump.z(mid, last));
    }

    private static void capeLibrary() throws Exception {
        Path dir = Files.createTempDirectory(Path.of("build"), "capes-");
        try {
            for (String n : new String[] {"Zeta.png", "alpha.gif", "Beta.jpg", "notes.txt"}) Files.writeString(dir.resolve(n), "x");
            var lib = new dev.felle.visuals.cosmetics.CapeLibrary(dir);
            require(lib.capes("", false).equals(java.util.List.of("alpha.gif", "Beta.jpg", "Zeta.png")), "Only images, sorted by name: " + lib.capes("", false));
            lib.setFavorite("Zeta.png", true);
            require(lib.capes("", false).getFirst().equals("Zeta.png") && lib.capes("", true).equals(java.util.List.of("Zeta.png")), "Favourites first / favourites tab");
            require(lib.capes("ET", false).equals(java.util.List.of("Zeta.png", "Beta.jpg")), "Search is case-insensitive (favourites still first)");
            require(lib.rename("Zeta.png", "Omega").equals("Omega.png") && lib.isFavorite("Omega.png"), "Rename keeps the extension and the star");
            require(lib.rename("Omega.png", "alpha").equals("alpha.png"), "Different extension is not a clash");
            require(lib.rename("alpha.png", "Beta").equals("Beta.png"), "jpg vs png do not clash");
            Files.writeString(dir.resolve("Taken.png"), "x");
            require(lib.rename("Beta.png", "Taken").startsWith("!"), "Name clash is refused");
            require(lib.delete("alpha.gif") && !Files.exists(dir.resolve("alpha.gif")) && lib.trashed().equals(java.util.List.of("alpha.gif")), "Delete goes to the trash");
            Files.writeString(dir.resolve("alpha.gif"), "new");
            String restored = lib.restore("alpha.gif");
            require("alpha (2).gif".equals(restored) && Files.exists(dir.resolve("alpha.gif")), "Restore never overwrites: " + restored);
            lib.delete("Beta.jpg");
            lib.purgeExpired(System.currentTimeMillis() + 31L * 24 * 3600_000L);
            require(lib.trashed().isEmpty(), "Trash older than 30 days is removed");
            var reloaded = new dev.felle.visuals.cosmetics.CapeLibrary(dir);
            require(reloaded.isFavorite("Beta.png"), "Favourites survive renames and restarts");
        } finally {
            try (var walk = Files.walk(dir)) { walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> { try { Files.delete(p); } catch (Exception ignored) {} }); }
        }
    }

    private static void killLab() throws Exception {
        var k = new dev.felle.visuals.killlab.KillLabSettings();
        require(k.resolve(true, "minecraft:player") != null && k.resolve(false, "minecraft:zombie") == null, "Defaults: players get Soul Rise, mobs vanilla");
        k.mobOverrides.put("minecraft:creeper", "Shatter");
        require(k.resolve(false, "minecraft:creeper").name.equals("Shatter") && k.resolve(false, "minecraft:pig") == null, "Mob ids override the all-mobs preset");
        k.enabled = false;
        require(k.resolve(true, "x") == null, "Disabled Kill Lab plays nothing");
        k.enabled = true;
        k.playerPreset = "Instant Disappear";
        require(k.resolve(true, "minecraft:player").motion == dev.felle.visuals.killlab.DeathMotion.INSTANT
                && k.resolve(true, "minecraft:player").hideVanillaPoof, "Instant disappearance is selectable and hides vanilla poof");
        require(dev.felle.visuals.killlab.KillLabSettings.normalizeMobId(" Zombie ").equals("minecraft:zombie")
                && dev.felle.visuals.killlab.KillLabSettings.normalizeMobId("mod:thing").equals("mod:thing")
                && dev.felle.visuals.killlab.KillLabSettings.normalizeMobId("bad id!").isEmpty(), "Mob ids normalise");
        var mine = k.find("Shatter").copy(k.nextName("My preset"));
        mine.amount = 9f;
        k.custom.add(mine);
        k.playerPreset = mine.name;
        Path file = Files.createTempFile(Path.of("build"), "killlab-", ".json");
        try {
            k.save(file);
            var copy = dev.felle.visuals.killlab.KillLabSettings.load(file);
            require(copy.find(mine.name).amount == 2f && copy.playerPreset.equals(mine.name) && copy.mobOverrides.get("minecraft:creeper").equals("Shatter"),
                    "Presets and assignments persist; values are clamped");
            require(copy.all().size() == dev.felle.visuals.killlab.KillLabSettings.builtIns().size() + 1, "Built-ins are not duplicated on save");
            Files.writeString(file, "not json");
            require(dev.felle.visuals.killlab.KillLabSettings.load(file).enabled, "Broken files fall back to defaults");
        } finally {
            Files.deleteIfExists(file);
        }
        var particles = new dev.felle.visuals.killlab.KillParticles(512, new SplittableRandom(4));
        for (var preset : k.all()) for (int i = 0; i < 20; i++) particles.play(preset, 0, 64, 0, 0.6f, 1.8f);
        for (int i = 0; i < 200; i++) particles.update(0.016f);
        require(particles.alive() <= 512, "Particles never exceed the pool");
        var fresh = new dev.felle.visuals.killlab.KillParticles(512, new SplittableRandom(5));
        // The Shatter preset now breaks the body itself into pixels; the cube effect stays available in the Lab.
        var cubes = k.find("Shatter").copy("Cubes");
        cubes.effectA = dev.felle.visuals.killlab.DeathEffect.SHATTER;
        fresh.play(cubes, 0, 64, 0, 0.6f, 1.8f);
        fresh.update(0.016f);
        require(fresh.alive() > 30, "Shatter produces cubes");
        for (int i = 0; i < 400; i++) fresh.update(0.016f);
        require(fresh.alive() == 0, "Effects finish and clear themselves");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
