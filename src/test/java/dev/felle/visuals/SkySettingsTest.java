package dev.felle.visuals;

import java.nio.file.Files;
import java.nio.file.Path;

/** Dependency-light executable regression tests; run with ./gradlew settingsTest. */
public final class SkySettingsTest {
    /** Sky presets and back gear: safe defaults for old configs, and a clean round trip. */
    private static void checkPalettesAndBackGear(Path file) throws Exception {
        Files.writeString(file, "{}");
        SkySettings old = SkySettings.load(file);
        assert old.palette(SkyStyle.ECLIPSE) == SkyPalette.ECLIPSE_SILVER && old.palette(SkyStyle.SINGULARITY) == SkyPalette.HOLE_EMBER
            : "An existing config keeps the shipped eclipse and black hole";
        assert !old.palette(SkyStyle.ECLIPSE).repaints() && !old.palette(SkyStyle.SINGULARITY).repaints();
        assert !old.eclipseRing && old.infernoVortex && old.palette(SkyStyle.AZURE) == null;
        assert !old.shieldEnabled && !old.weaponEnabled && old.shieldStyle.equals("VANGUARD_SHIELD")
            && old.weaponStyle.equals("VANILLA_SWORD") && !old.hideShields && !old.hideBackWeapons && old.shieldHideWhenHeld;
        SkySettings settings = new SkySettings();
        for (SkyStyle style : SkyStyle.values()) if (!SkyPalette.of(style).isEmpty()) settings.setPalette(SkyPalette.of(style).getLast());
        settings.style = SkyStyle.COSMIC_VORTEX;
        settings.eclipseRing = true;
        settings.infernoVortex = false;
        settings.capeEnabled = true;
        settings.wearOnBack(dev.felle.visuals.cosmetics.CosmeticCategory.BACK_WEAPON);
        assert settings.weaponEnabled && !settings.capeEnabled && !settings.shieldEnabled : "The back slot holds one thing";
        settings.weaponStyle = "CELESTIAL_KATANA";
        settings.save(file);
        SkySettings copy = SkySettings.load(file);
        assert copy.style == SkyStyle.COSMIC_VORTEX && copy.eclipseRing && !copy.infernoVortex;
        assert copy.skyPalettes.equals(settings.skyPalettes) : copy.skyPalettes;
        assert !copy.shieldEnabled && copy.weaponEnabled && !copy.capeEnabled && copy.weaponStyle.equals("VANILLA_SWORD");
        int shields = 0, weapons = 0;
        for (var gear : dev.felle.visuals.cosmetics.BackGear.values()) {
            if (!gear.privatePiece()) continue;
            if (gear.slot == dev.felle.visuals.cosmetics.CosmeticCategory.SHIELD) {
                shields++;
                copy.shieldStyle = gear.name();
                copy.wearOnBack(gear.slot);
                copy.save(file);
                SkySettings loaded = SkySettings.load(file);
                assert loaded.shieldStyle.equals(gear.name()) && loaded.shieldEnabled;
                assert !loaded.weaponEnabled && !loaded.capeEnabled;
            } else weapons++;
        }
        assert shields == 5 && weapons == 1;
        Files.writeString(file, "{\"skyPalettes\":{\"ECLIPSE\":\"HOLE_GOLDEN\",\"NOPE\":\"x\"},\"shieldStyle\":\"CELESTIAL_KATANA\","
            + "\"weaponStyle\":\"UNKNOWN\",\"gearColors\":{\"FROST_SHIELD:P\":\"red\"}}");
        SkySettings repaired = SkySettings.load(file);
        assert repaired.skyPalettes.isEmpty() && repaired.shieldStyle.equals("VANGUARD_SHIELD")
            && repaired.weaponStyle.equals("VANILLA_SWORD");
        for (SkyStyle style : SkyStyle.values())
            assert settings.paletteUniforms(style).length == SkyPalette.UNIFORM_FLOATS;
        // A retired shield becomes the one there is, and a config with several back items keeps one.
        Files.writeString(file, "{\"shieldStyle\":\"FROST_SHIELD\",\"shieldEnabled\":true,\"weaponEnabled\":true,\"capeEnabled\":true}");
        SkySettings crowded = SkySettings.load(file);
        assert crowded.shieldStyle.equals("VANGUARD_SHIELD") && crowded.shieldEnabled && !crowded.weaponEnabled && !crowded.capeEnabled;
    }

    private static void checkArtwork() throws Exception {
        var covered = java.util.EnumSet.of(SkyArt.NEBULA);
        for (var p : SkyPalette.values()) {
            if (p.owner == null) continue;
            for (boolean eye : new boolean[]{true, false}) {
                var art = SkyArt.forSky(p.owner, p, eye);
                assert (art != null) == p.repaints() : p;
                if (art == null) continue;
                covered.add(art);
                assert SkyArt.supports(p.owner);
                float[] gpu = SkyPalette.uniforms(p, true, eye);
                float flags = gpu[19];
                art.apply(gpu);
                assert gpu[19] == flags && gpu[23] > 0 && gpu[11] > 0;
            }
        }
        assert covered.equals(java.util.EnumSet.allOf(SkyArt.class));
        for (var art : covered) {
            try (var stream = SkyArt.class.getResourceAsStream("/assets/fellesvisuals/" + art.path)) {
                assert stream != null : art;
                var image = javax.imageio.ImageIO.read(stream);
                assert image.getWidth() == 2720 && image.getHeight() == 816 : art;
            }
        }
    }

    public static void main(String[] args) throws Exception {
        SettingsFilesTests.main(args);
        Files.createDirectories(Path.of("build"));
        Path directory = Files.createTempDirectory(Path.of("build"), "fellesvisuals-settings-");
        Path file = directory.resolve("settings.json");
        try {
            SkySettings original = new SkySettings();
            assert !original.enabled && original.style == SkyStyle.AZURE && original.quality == SkyQuality.HIGH;
            assert !original.cloudsEnabled : "Clouds should be disabled by default";
            assert original.skyResolutionScale == 1 : "Sky renders at native resolution by default (performance)";
            assert !SkySettings.load(file).cloudsEnabled : "Missing config should use disabled clouds";
            assert !original.betterShadows && original.shadowQuality == dev.felle.visuals.lighting.ShadowQuality.BALANCED;
            original.betterShadows = true;
            original.shadowQuality = dev.felle.visuals.lighting.ShadowQuality.FAST;
            original.enabled = false;
            original.cloudsEnabled = false;
            original.style = SkyStyle.GALAXY;
            original.quality = SkyQuality.REAL;
            original.skyResolutionScale = 4;
            original.brightness = 1.4f;
            original.cloudCoverage = 0.7f;
            original.animationSpeed = 0.4f;
            original.save(file);
            SkySettings copy = SkySettings.load(file);
            assert !copy.enabled && copy.style == SkyStyle.GALAXY && copy.quality == SkyQuality.REAL;
            assert copy.betterShadows && copy.shadowQuality == dev.felle.visuals.lighting.ShadowQuality.FAST;
            assert copy.skyResolutionScale == 4 : "Sky resolution should survive a restart";
            assert !copy.cloudsEnabled : "Clouds off should survive restarting the game";
            assert copy.brightness == 1.4f && copy.cloudCoverage == 0.7f && copy.animationSpeed == 0.4f;
            copy.cloudsEnabled = true;
            copy.save(file);
            copy = SkySettings.load(file);
            assert copy.cloudsEnabled && copy.cloudCoverage == 0.7f : "Restoring clouds should retain coverage";
            assert SkyQuality.ULTRA.next() == SkyQuality.REAL && SkyQuality.REAL.next() == SkyQuality.POOR;
            assert SkyQuality.POOR.next() == SkyQuality.BALANCED;
            assert SkyQuality.POOR.cloudSteps() < SkyQuality.BALANCED.cloudSteps() && SkyQuality.POOR.detailLevel() < SkyQuality.BALANCED.detailLevel();
            assert SkyQuality.REAL.cloudSteps() > SkyQuality.ULTRA.cloudSteps();
            assert SkyQuality.REAL.detailLevel() > SkyQuality.ULTRA.detailLevel();
            Files.writeString(file, "{\"enabled\":false,\"style\":\"UNKNOWN\",\"quality\":null,\"brightness\":99,\"cloudCoverage\":-1,\"animationSpeed\":\"NaN\"}");
            copy = SkySettings.load(file);
            assert !copy.enabled && copy.style == SkyStyle.AZURE && copy.quality == SkyQuality.HIGH;
            assert !copy.cloudsEnabled : "Existing configs without cloudsEnabled should leave clouds off";
            assert copy.brightness == 1.8f && copy.cloudCoverage == 0f && copy.animationSpeed == 1f;
            copy.brightness = Float.POSITIVE_INFINITY;
            copy.cloudCoverage = Float.NaN;
            copy.animationSpeed = Float.NEGATIVE_INFINITY;
            copy.save(file);
            copy = SkySettings.load(file);
            assert copy.brightness == 1f && copy.cloudCoverage == 0.55f && copy.animationSpeed == 1f;
            assert !copy.enabled;
            Files.writeString(file, "{ broken JSON");
            copy = SkySettings.load(file);
            assert !copy.enabled && copy.style == SkyStyle.AZURE;
            Files.writeString(file, "null");
            assert SkySettings.load(file).quality == SkyQuality.HIGH;
            Files.writeString(file, "{\"enabled\":false,\"brightness\":\"invalid\",\"cloudCoverage\":0.2}");
            copy = SkySettings.load(file);
            assert !copy.enabled && copy.brightness == 1f && copy.cloudCoverage == 0.2f;
            // Moon and "Always night": defaults, persistence, legacy files and malformed values.
            SkySettings defaults = new SkySettings();
            assert defaults.showMoon && !defaults.fixedTime && !defaults.steadyView : "Moon on, world time, steady view off by default";
            defaults.showMoon = false;
            defaults.fixedTime = true;
            defaults.save(file);
            copy = SkySettings.load(file);
            assert !copy.showMoon && copy.fixedTime : "Moon off and Always night should survive a restart";
            defaults.skyHour = 17.5f;
            defaults.save(file);
            copy = SkySettings.load(file);
            assert copy.skyHour == 17.5f : "The chosen hour survives a restart";
            copy.enabled = copy.fixedTime = true;
            copy.style = SkyStyle.AZURE;
            for (int hour : new int[] {0, 6, 12, 18, 24}) {
                copy.skyHour = hour;
                assert copy.visualClockTicks(52000) == 48000 + Math.floorMod(hour * 1000 - 6000, 24000);
            }
            copy.fixedTime = false;
            assert copy.visualClockTicks(52000) == 52000;

            copy.skyHour = 99f; copy.normalize();
            assert copy.skyHour == 24f : "The hour is bounded";
            Files.writeString(file, "{\"alwaysNight\":true}");
            copy = SkySettings.load(file);
            assert copy.fixedTime && copy.skyHour == 0f : "An old Always night setting becomes a fixed midnight";
            for (SkyStyle retired : new SkyStyle[] {SkyStyle.NATURAL, SkyStyle.COSMIC, SkyStyle.SOLSTICE, SkyStyle.WINTER}) {
                assert !SkyStyle.choices().contains(retired);
                Files.writeString(file, "{\"style\":\"" + retired.name() + "\"}");
                assert SkySettings.load(file).style == SkyStyle.AZURE : retired + " falls back to Azure";
            }
            Files.writeString(file, "{\"style\":\"AURORA\"}");
            copy = SkySettings.load(file);
            assert copy.showMoon && !copy.fixedTime && copy.style == SkyStyle.AZURE : "Older configs keep the defaults; the retired Aurora style falls back to Azure";
            assert !copy.betterShadows && copy.shadowQuality == dev.felle.visuals.lighting.ShadowQuality.BALANCED;
            assert copy.skyResolutionScale == 1 : "Older configs without the field use the native default";
            for (String invalidScale : new String[] {"null", "\"4\"", "3", "2.5", "true", "[]", "{}", "999999999999999999999"}) {
                Files.writeString(file, "{\"skyResolutionScale\":" + invalidScale + ",\"brightness\":1.3}");
                copy = SkySettings.load(file);
                assert copy.skyResolutionScale == 1 && copy.brightness == 1.3f : "Malformed sky resolution recovers individually";
            }
            copy.skyResolutionScale = -4;
            copy.normalize();
            assert copy.skyResolutionScale == 1 : "Invalid in-memory resolution is bounded";
            Files.writeString(file, "{\"showMoon\":\"no\",\"fixedTime\":1,\"cloudCoverage\":0.3}");
            copy = SkySettings.load(file);
            assert copy.showMoon && !copy.fixedTime && copy.cloudCoverage == 0.3f : "Malformed toggles recover individually";
            for (String malformedBoolean : new String[] {"null", "\"false\"", "0", "[]", "{}"}) {
                Files.writeString(file, "{\"cloudsEnabled\":" + malformedBoolean + ",\"cloudCoverage\":0.7}");
                copy = SkySettings.load(file);
                assert !copy.cloudsEnabled : "Invalid cloud toggle should recover to disabled: " + malformedBoolean;
                assert copy.cloudCoverage == 0.7f : "An invalid toggle should retain valid coverage";
            }
            // Arena material and weather controls survive config migration and malformed fields.
            defaults = new SkySettings();
            assert defaults.arenaStyle == dev.felle.visuals.pvp.ArenaStyle.DARK_WATER;
            assert !defaults.neutralRainSplashes && defaults.rainStreakOpacity == 0.65f && defaults.rainStreakWidth == 1f;
            defaults.arenaStyle = dev.felle.visuals.pvp.ArenaStyle.CLOUD;
            defaults.neutralRainSplashes = false;
            defaults.rainStreakOpacity = 0.4f;
            defaults.rainStreakWidth = 0.6f;
            defaults.save(file);
            copy = SkySettings.load(file);
            assert copy.arenaStyle == dev.felle.visuals.pvp.ArenaStyle.CLOUD;
            Files.writeString(file, "{\"arenaStyle\":\"CLOUD_MIRROR\"}");
            assert SkySettings.load(file).arenaStyle == dev.felle.visuals.pvp.ArenaStyle.CLOUD : "Cloud mirror was renamed to Cloud";
            defaults.save(file);
            copy = SkySettings.load(file);
            assert !copy.neutralRainSplashes && copy.rainStreakOpacity == 0.4f && copy.rainStreakWidth == 0.6f;
            Files.writeString(file, "{}");
            copy = SkySettings.load(file);
            assert copy.arenaStyle == dev.felle.visuals.pvp.ArenaStyle.DARK_WATER && !copy.neutralRainSplashes;
            Files.writeString(file, "{\"arenaStyle\":\"UNKNOWN\",\"neutralRainSplashes\":\"false\",\"rainStreakOpacity\":99,\"rainStreakWidth\":-1,\"brightness\":1.3}");
            copy = SkySettings.load(file);
            assert copy.arenaStyle == dev.felle.visuals.pvp.ArenaStyle.DARK_WATER && !copy.neutralRainSplashes;
            assert copy.rainStreakOpacity == 1f && copy.rainStreakWidth == 0.35f && copy.brightness == 1.3f;
            copy.arenaStyle = null;
            copy.rainStreakOpacity = Float.NaN;
            copy.rainStreakWidth = Float.POSITIVE_INFINITY;
            copy.normalize();
            assert copy.arenaStyle == dev.felle.visuals.pvp.ArenaStyle.DARK_WATER;
            assert copy.rainStreakOpacity == 0.65f && copy.rainStreakWidth == 1f;
            // New arena options remain compatible with iron-only configurations.
            defaults = new SkySettings();
            assert defaults.arenaBlock.equals("minecraft:iron_block") && !defaults.arenaAllBlocks;
            assert defaults.arenaPetals && defaults.arenaPetalDensity == 0.5f;
            for (var material : dev.felle.visuals.pvp.ArenaStyle.values()) {
                defaults.arenaStyle = material;
                defaults.arenaBlock = "minecraft:glass";
                defaults.arenaBlocks = new java.util.ArrayList<>(java.util.List.of("minecraft:glass", "minecraft:gold_block"));
                defaults.arenaAllBlocks = true;
                defaults.arenaMotion = 0.3f;
                defaults.arenaPetalDensity = 0.2f;
                defaults.arenaPetals = false;
                defaults.save(file);
                copy = SkySettings.load(file);
                assert copy.arenaStyle == material && copy.arenaBlock.equals("minecraft:glass");
                assert copy.arenaAllBlocks && copy.arenaPetals && copy.arenaMotion == 0.3f && copy.arenaPetalDensity == 0f;
                assert copy.arenaBlocks.equals(java.util.List.of("minecraft:glass", "minecraft:gold_block"));
            }
            Files.writeString(file, "{}");
            copy = SkySettings.load(file);
            assert copy.arenaBlock.equals("minecraft:iron_block") && !copy.arenaAllBlocks;
            Files.writeString(file, "{\"arenaBlock\":\"../bad\",\"arenaMotion\":99,\"arenaPetalDensity\":-3,\"arenaPetals\":\"no\"}");
            copy = SkySettings.load(file);
            assert copy.arenaBlock.equals("minecraft:iron_block") && copy.arenaMotion == 1 && copy.arenaPetalDensity == 0 && copy.arenaPetals;
            copy.arenaMotion = Float.NaN; copy.arenaPetalDensity = Float.POSITIVE_INFINITY;
            copy.normalize();
            assert copy.arenaMotion == 0.65f && copy.arenaPetalDensity == 0.5f;
            // Existing shader ordinals remain stable when the matching Sakura sky is appended.
            assert SkyStyle.NATURAL.ordinal() == 0 && SkyStyle.AURORA.ordinal() == 1;
            assert SkyStyle.COSMIC.ordinal() == 2 && SkyStyle.GALAXY.ordinal() == 3;
            assert SkyStyle.NEBULA.ordinal() == 4 && SkyStyle.CAUSTICS.ordinal() == 5;
            assert SkyStyle.SAKURA.ordinal() == 6;
            assert !new SkySettings().hideHats : "cosmetic slots start shown";
            assert SkyStyle.SINGULARITY.ordinal() == 11 && SkyStyle.SINGULARITY.nightOnly() && !SkyStyle.NATURAL.nightOnly();
            assert SkyStyle.ECLIPSE.ordinal() == 7 && SkyStyle.SOLSTICE.ordinal() == 8 && SkyStyle.LIGHTNING.ordinal() == 9;
            // The seven picture skies are appended after Singularity; the shader's fixed-scene path selects them by ordinal.
            assert SkyStyle.AZURE.ordinal() == 12 && SkyStyle.AFTERGLOW.ordinal() == 13 && SkyStyle.OVERCAST.ordinal() == 14
                && SkyStyle.DAYBREAK.ordinal() == 15 && SkyStyle.TWILIGHT.ordinal() == 16 && SkyStyle.POLAR_NIGHT.ordinal() == 17
                && SkyStyle.INFERNO.ordinal() == 18 && SkyStyle.RINGED_PLANET.ordinal() == 19
                && SkyStyle.COSMIC_VORTEX.ordinal() == 20 && SkyStyle.values().length == 21;
            checkPalettesAndBackGear(file);
            checkArtwork();
            assert !SkyStyle.LIGHTNING.hasClouds() : "Lightning is veins in an open sky, never under a cloud deck";
            for (SkyStyle style : SkyStyle.values()) {
                if (!style.painted()) continue;
                assert !style.fixedLook() && style.hasClouds() && !style.nightOnly() && style.selectable() : style + " follows the hour and takes volumetric clouds";
                assert !java.util.Arrays.equals(style.fogColor(1f), style.fogColor(-1f)) : style + " has a day and a night";
            }
            for (SkyStyle style : SkyStyle.values()) {
                // Skies that follow world time keep the world's own fog; every fixed sky fades terrain into its horizon.
                assert (style.fogColor() != null) == style.fixedLook() : style + " fog colour matches whether its look is fixed";
                assert style.fogColor() == null || style.fogColor().length == 3;
            }
            assert SkyStyle.ECLIPSE.fixedLook() && SkyStyle.LIGHTNING.fixedLook();
            assert !SkyStyle.NATURAL.fixedLook() && !SkyStyle.SAKURA.fixedLook() && !SkyStyle.WINTER.fixedLook();
            defaults.style = SkyStyle.SAKURA;
            defaults.cloudsEnabled = false;
            defaults.cloudCoverage = 0.65f;
            defaults.save(file);
            copy = SkySettings.load(file);
            assert copy.style == SkyStyle.SAKURA && !copy.cloudsEnabled && copy.cloudCoverage == 0.65f;
            // Reflection quality is persisted independently and malformed values do not reset other controls.
            defaults = new SkySettings();
            assert defaults.arenaReflectionQuality == 2 : "Existing configs should upgrade to high-quality camera reflections";
            defaults.arenaReflectionQuality = 3;
            defaults.save(file);
            assert SkySettings.load(file).arenaReflectionQuality == 3 : "Ultra should survive restarting the game";
            Files.writeString(file, "{}");
            assert SkySettings.load(file).arenaReflectionQuality == 2 : "Legacy configs should select High";
            for (String invalidQuality : new String[] {"null", "\"3\"", "true", "[]", "{}", "2.5", "0", "4", "-1"}) {
                Files.writeString(file, "{\"arenaReflectionQuality\":" + invalidQuality + ",\"brightness\":1.3}");
                copy = SkySettings.load(file);
                assert copy.arenaReflectionQuality == 2 : "Invalid reflection quality should recover individually: " + invalidQuality;
                assert copy.brightness == 1.3f : "Invalid reflection quality must retain valid settings";
            }
            copy.arenaReflectionQuality = Integer.MAX_VALUE;
            copy.normalize();
            assert copy.arenaReflectionQuality == 2 : "Invalid in-memory reflection quality should recover to High";
            System.out.println("SkySettings tests passed");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.resolveSibling("settings.json.tmp"));
            Files.deleteIfExists(directory);
        }
    }
}

