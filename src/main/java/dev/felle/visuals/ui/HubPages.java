package dev.felle.visuals.ui;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkyPalette;
import dev.felle.visuals.SkyQuality;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.SkyStyle;
import dev.felle.visuals.SkyTint;
import dev.felle.visuals.music.MusicVisualizerClient;
import dev.felle.visuals.music.config.HudCorner;
import dev.felle.visuals.music.config.LyricsAnimationStyle;
import dev.felle.visuals.music.config.LyricsFontStyle;
import dev.felle.visuals.music.config.LyricsLayout;
import dev.felle.visuals.music.config.LyricsMode;
import dev.felle.visuals.music.config.LyricsReveal;
import dev.felle.visuals.music.config.MusicSourcePreference;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.playback.PlaybackSnapshot;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.CycleControl;
import dev.felle.visuals.ui.control.SceneGallery;
import dev.felle.visuals.ui.control.SegmentedControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.SwatchControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.weather.WeatherController;
import dev.felle.visuals.weather.WeatherMode;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

/** Builds the hub's pages from the sky, weather and music settings. Changes apply live. */
final class HubPages {
    static final int SKY_ACCENT = 0x70D8DC, WEATHER_ACCENT = 0x8AB4FF, MUSIC_ACCENT = 0xC79BFF, HOME_ACCENT = 0xEDEDED, PVP_ACCENT = 0xB8C4D2, COSMETICS_ACCENT = 0xE6C27A;

    private HubPages() {}

    static List<HubPage> build(FellesHubScreen hub) {
        var pages = new java.util.ArrayList<HubPage>();
        pages.add(home());
        pages.add(sky());
        pages.add(weather());
        // Color Correction and HDR Tuning are not listed (see RetiredModules).
        pages.addAll(List.of(StretchPage.create(),
                StudioPages.motion(hub), pvp(hub), StudioPages.ui(hub), StudioPages.hud(hub), cosmetics(hub), music(), SoundEqPage.create(), RadioPage.create()));
        return List.copyOf(pages);
    }

    private static HubPage home() {
        return new HubPage("home", "Welcome", "Skies, weather, cosmetics and stretch", Glass.ICON_HOME, HOME_ACCENT, null,
                () -> "Choose a module, or switch it on and off right here.", List.of());
    }

    // ------------------------------------------------------------------ sky

    private static HubPage sky() {
        SkySettings s = FellesVisualsClient.settings();
        return new HubPage("sky", "Sky & Atmosphere", "Sky, stars and the moon", Glass.ICON_SKY, SKY_ACCENT,
                toggle(() -> s.enabled, v -> s.enabled = v),
                () -> s.betterShadows ? dev.felle.visuals.lighting.SunShadows.status() : !s.enabled ? "Vanilla sky (custom sky is off)"
                        : s.style.label + " · " + s.quality.label + " · " + PremiumSkyRenderer.effectiveResolutionScale() + "× resolution"
                          + (s.fixedTime && !s.style.nightOnly() ? " · " + clock(s.skyHour) : ""),
                () -> List.of(
                        new Section("Sky preview",
                                new Row("", "Preview day, golden hour and night. Click a preview to set the sky time.",
                                        new dev.felle.visuals.ui.control.SkyPreviewControl(s))),
                        new Section("Atmosphere", rows(
                                new Row("Style", SkyStyle.choices().stream().map(style -> style.label).collect(java.util.stream.Collectors.joining(", ")) + ".",
                                        new CycleControl<>(SkyStyle.choices(), style -> style.label, () -> s.style, v -> s.style = v)),
                                tintRows(s, SkyStyle.NEBULA, 0x7A55E6),
                                tintRows(s, SkyStyle.CAUSTICS, 0x2EC4D6),
                                tintRows(s, SkyStyle.LIGHTNING, 0x4C9BFF),
                                paletteRows(s),
                                new Row("Sky time", "Follow world time or choose the hour for the sky, terrain lighting and shadows.",
                                        new SegmentedControl<>(List.of(false, true), fixed -> fixed ? "Choose hour" : "World",
                                                () -> s.fixedTime, v -> s.fixedTime = v), () -> !s.style.nightOnly()),
                                new Row("Hour", "Any hour of the day: 0:00 is midnight, 6:00 sunrise, 12:00 noon, 18:00 sunset.",
                                        new SliderControl(0, 24, 0.25, () -> s.skyHour, v -> s.skyHour = (float) v, HubPages::clock),
                                        () -> s.fixedTime && !s.style.nightOnly()),
                                new Row("Moon", "Hide the moon for a darker, moonless night.", toggle(() -> s.showMoon, v -> s.showMoon = v),
                                        () -> s.style.hasMoon()),
                                new Row("Steady view", "Walking bob moves only your hand; the ground and sky stay still.",
                                        toggle(() -> s.steadyView, v -> s.steadyView = v)),
                                new Row("Brightness", "Exposure of the whole sky.",
                                        new SliderControl(0.3, 1.8, 0.05, () -> s.brightness, v -> s.brightness = (float) v, v -> fmt("%.2f", v))),
                                new Row("Motion", "Speed of drifting clouds, aurora and twinkle. Zero freezes the sky.",
                                        new SliderControl(0, 2, 0.05, () -> s.animationSpeed, v -> s.animationSpeed = (float) v, v -> fmt("%.2f×", v))))),
                        Section.switched("Better Shadows", () -> s.betterShadows, v -> s.betterShadows = v,
                                new Row("Quality", "Resolution and distance of directional sunlight shadows.",
                                        new SegmentedControl<>(List.of(dev.felle.visuals.lighting.ShadowQuality.values()), q -> q.label,
                                                () -> s.shadowQuality, v -> s.shadowQuality = v))),
                        new Section("Stars",
                                new Row("Density", "How many stars fill the night sky.",
                                        new SliderControl(0.25, 3, 0.05, () -> s.starDensity, v -> s.starDensity = (float) v, v -> fmt("%.2f×", v))),
                                new Row("Brightness", "How bright the stars shine.",
                                        new SliderControl(0.25, 3, 0.05, () -> s.starBrightness, v -> s.starBrightness = (float) v, v -> fmt("%.2f×", v))),
                                new Row("Colour variation", "From pure white stars to blue, gold and orange ones.",
                                        new SliderControl(0, 2, 0.05, () -> s.starColor, v -> s.starColor = (float) v, v -> pct(v))),
                                new Row("Twinkle", "How much the stars flicker.",
                                        new SliderControl(0, 1, 0.05, () -> s.starTwinkle, v -> s.starTwinkle = (float) v, v -> pct(v)))),
                        new Section("Shooting stars",
                                new Row("Frequency", "Shooting stars per minute at night. Zero turns them off.",
                                        new SliderControl(0, 30, 0.5, () -> s.meteorFrequency, v -> s.meteorFrequency = (float) v, v -> v <= 0 ? "Off" : fmt("%.1f / min", v))),
                                new Row("Length", "How long the glowing tail is.",
                                        new SliderControl(0.05, 0.6, 0.01, () -> s.meteorLength, v -> s.meteorLength = (float) v, v -> fmt("%.0fdeg", Math.toDegrees(v))), () -> s.meteorFrequency > 0),
                                new Row("Speed", "How fast they streak across the sky.",
                                        new SliderControl(0.2, 2, 0.05, () -> s.meteorSpeed, v -> s.meteorSpeed = (float) v, v -> fmt("%.2f×", v / 0.6)), () -> s.meteorFrequency > 0),
                                new Row("Colour", "White, ice blue, gold, green, pink or violet tails.",
                                        new SwatchControl(new int[][] {{0x9AA4B5, 0xEEF2FF}, {0xFFFFFF, 0x8CC8FF}, {0xFFFFFF, 0xFFC86B}, {0xFFFFFF, 0x72FF9E}, {0xFFFFFF, 0xFF8CD2}, {0xFFFFFF, 0xB88CFF}},
                                                () -> Math.round(s.meteorColor), i -> s.meteorColor = i), () -> s.meteorFrequency > 0)),
                        new Section("Quality",
                                new Row("Detail", "Cloud ray-march steps and noise detail. Poor is the lightest, REAL the most demanding.",
                                        new SegmentedControl<>(List.of(SkyQuality.values()), q -> q.label, () -> s.quality, v -> s.quality = v)),
                                new Row("Resolution", "0× draws the sky at half size and smooths it back up: a quarter of the cost and "
                                        + "nearly identical, often more FPS than any other setting. 2× and 4× supersample the stars. The world stays native.",
                                        new SegmentedControl<>(List.of(0, 1, 2, 4), r -> r + "×", () -> s.skyResolutionScale, v -> s.skyResolutionScale = v))),
                ShareRows.section(dev.felle.visuals.share.SharedLook.SKY)));
    }

    // ------------------------------------------------------------------ weather

    private static HubPage weather() {
        SkySettings s = FellesVisualsClient.settings();
        return new HubPage("weather", "Clouds & Weather", "Clouds, rain, snow, wind, puddles and storms", Glass.ICON_WEATHER, WEATHER_ACCENT, null,
                WeatherController::status,
                () -> List.of(
                        new Section("Weather presets",
                                new Row("", "Choose local weather. World follows the server. Your sky and time of day stay the same.", SceneGallery.weather(s))),
                        onlyIf(Section.switched("Clouds", () -> s.cloudsEnabled, v -> s.cloudsEnabled = v,
                                new Row("Coverage", "How many volumetric clouds drift in front. A sky's own painted clouds always stay.",
                                        new SliderControl(0, 1, 0.01, () -> s.cloudCoverage, v -> s.cloudCoverage = (float) v, v -> Math.round(v * 100) + "%")),
                                new Row("Sky layer caching", "Shares cloud and aurora detail between the sky, reflective ground and water.",
                                        toggle(() -> s.cloudCache, v -> s.cloudCache = v)),
                                new Row("Layer updates", "How often the cached sky layers refresh. The camera and stars still move every frame.",
                                        new SliderControl(4, 60, 1, () -> s.cloudRefreshRate, v -> s.cloudRefreshRate = (float) v, v -> fmt("%.0f / s", v)), () -> s.cloudCache)), () -> s.enabled && s.style.hasClouds()),
                        onlyIf(new Section("Clouds",
                                new Row("Clouds in this sky", "This sky has no clouds of its own. Turn this on to let Minecraft's clouds drift over it (the Clouds video option must be on).",
                                        toggle(() -> s.spaceClouds, v -> s.spaceClouds = v))), () -> s.enabled && !s.style.hasClouds()),
                        new Section("Weather",
                                new Row("Detailed rain", "Fine, translucent streaks sweep through in bands. Off uses vanilla rain.",
                                        toggle(() -> s.premiumPrecipitation, v -> s.premiumPrecipitation = v)),
                                new Row("Rain bands", "Passing curtains of dense rain with lighter gaps. Zero gives even rainfall.",
                                        new SliderControl(0, 1, 0.05, () -> s.rainBands, v -> s.rainBands = (float) v, HubPages::pct), () -> s.premiumPrecipitation),
                                new Row("Snow drift", "Carry flakes with the wind, from a slow drift to gusts in a blizzard. Zero keeps vanilla movement.",
                                        new SliderControl(0, 1, 0.05, () -> s.snowDrift, v -> s.snowDrift = (float) v, HubPages::pct)),
                                new Row("Wind sound", "A rush of air that swells with each gust. The wind follows the weather: a breeze when clear, gusts in rain, gales in storms.",
                                        toggle(() -> s.windSound, v -> s.windSound = v))),
                        new Section("Rain & snow",
                                new Row("Misty storm", "Thin silver rain, a dark sky and a low misty horizon. Off puts your own settings back.",
                                        PresetToggle.of(s, List.of("premiumPrecipitation", "neutralRainSplashes", "weather", "rainStreakOpacity", "rainStreakWidth",
                                                "rainAmount", "rainDistance", "rainClearRadius", "rainDenserFar", "mistDistance", "mistSky", "enabled", "style",
                                                "fixedTime", "skyHour", "cloudsEnabled", "cloudCoverage", "weatherMist", "rainBands"), () -> {
                                            s.premiumPrecipitation = true; s.neutralRainSplashes = true;
                                            s.weather = WeatherMode.RAIN; s.rainStreakOpacity = 0.5f; s.rainStreakWidth = 0.6f;
                                            s.rainAmount = 0.8f; s.rainDistance = 20f; s.rainClearRadius = 1.5f; s.rainDenserFar = true;
                                            s.weatherMist = true; s.mistDistance = 64f; s.mistSky = 0.65f; s.rainBands = 0.92f;
                                            s.enabled = true; s.style = SkyStyle.OVERCAST; s.fixedTime = true; s.skyHour = 0f;
                                            s.cloudsEnabled = true; s.cloudCoverage = 0.9f;
                                        })),
                                new Row("Whiteout", "A cold, low ceiling with gusts of snow and rolling mist. Switch off to restore your weather.",
                                        PresetToggle.of(s, List.of("weather", "snowDrift", "weatherMist", "mistDistance", "mistSky", "cloudsEnabled", "stormCloudDepth"), () -> {
                                            s.weather = WeatherMode.BLIZZARD; s.snowDrift = 0.88f; s.weatherMist = true;
                                            s.mistDistance = 128f; s.mistSky = 0.28f; s.cloudsEnabled = true; s.stormCloudDepth = 0.95f;
                                        })),
                                new Row("Hide blue splashes", "Removes vanilla blue rain impacts. Arena shader rings remain visible.",
                                        toggle(() -> s.neutralRainSplashes, v -> s.neutralRainSplashes = v)),
                                new Row("Rain splashes", "Grey drops spring up where rain hits the ground and bounce off the heads and shoulders of players and mobs standing in it.",
                                        toggle(() -> s.rainSplashes, v -> s.rainSplashes = v)),
                                new Row("Splashes on entities", "Drops bouncing off players and mobs.",
                                        toggle(() -> s.rainOnEntities, v -> s.rainOnEntities = v), () -> s.rainSplashes),
                                new Row("Rain tint", "Neutral grey rain, or a cool blue cast.",
                                        new SliderControl(0, 1, 0.05, () -> s.rainTint, v -> s.rainTint = (float) v, v -> pct(v)), () -> s.premiumPrecipitation),
                                new Row("Rain opacity", "From a subtle silver veil to stronger visible streaks.",
                                        new SliderControl(0.1, 1, 0.05, () -> s.rainStreakOpacity, v -> s.rainStreakOpacity = (float) v, v -> pct(v)), () -> s.premiumPrecipitation),
                                new Row("Drop length", "Short natural drops or longer streaks.",
                                        new SliderControl(0.4, 2.5, 0.05, () -> s.rainDropLength, v -> s.rainDropLength = (float) v, v -> fmt("%.2fx", v)), () -> s.premiumPrecipitation),
                                new Row("Streak width", "Fine rain or broader streaks close to the camera.",
                                        new SliderControl(0.35, 2, 0.05, () -> s.rainStreakWidth, v -> s.rainStreakWidth = (float) v, v -> fmt("%.2fx", v)), () -> s.premiumPrecipitation),
                                new Row("Amount", "Density of the rain, from a light drizzle to a downpour.",
                                        new SliderControl(0.2, 1.5, 0.05, () -> s.rainAmount, v -> s.rainAmount = (float) v, v -> pct(v)),
                                        () -> s.premiumPrecipitation),
                                new Row("Distance", "How far around you detailed rain is drawn.",
                                        new SliderControl(4, 20, 1, () -> s.rainDistance, v -> s.rainDistance = (float) v, v -> fmt("%.0f blocks", v)),
                                        () -> s.premiumPrecipitation),
                                new Row("Clear space", "Keeps the air right around you clear, so rain never blurs your view.",
                                        new SliderControl(0, 8, 0.5, () -> s.rainClearRadius, v -> s.rainClearRadius = (float) v, v -> fmt("%.1f", v)),
                                        () -> s.premiumPrecipitation),
                                new Row("Denser in the distance", "A light veil close by that thickens toward the horizon.",
                                        toggle(() -> s.rainDenserFar, v -> s.rainDenserFar = v), () -> s.premiumPrecipitation)),
                        Section.switched("Mist", () -> s.weatherMist, v -> s.weatherMist = v,
                                new Row("Storm cloud depth", "Thickness of the overhead cloud bank in rain, snow and blizzards.",
                                        new SliderControl(0, 1, 0.05, () -> s.stormCloudDepth, v -> s.stormCloudDepth = (float) v, HubPages::pct)),
                                new Row("Mist distance", "How far you see in rain and snow before the mist closes in.",
                                        new SliderControl(24, 320, 4, () -> s.mistDistance, v -> s.mistDistance = (float) v, v -> fmt("%.0f blocks", v))),
                                new Row("Sky through mist", "Lets the sky show overhead; the horizon stays misty.",
                                        new SliderControl(0, 1, 0.05, () -> s.mistSky, v -> s.mistSky = (float) v, v -> pct(v)))),
                        new Section("Lightning",
                                new Row("Strike frequency", "Controls added atmospheric strikes; zero disables them.",
                                        new SliderControl(0, 2, 0.05, () -> s.thunderFrequency, v -> s.thunderFrequency = (float) v, HubPages::pct)),
                                new Row("Thunder volume", "Volume of added distant thunder, independent of Minecraft weather sounds.",
                                        new SliderControl(0, 2, 0.05, () -> s.thunderVolume, v -> s.thunderVolume = (float) v, HubPages::pct)),
                                new Row("Sky flash", "Brightness of atmospheric lightning; zero also disables added world flashes.",
                                        new SliderControl(0, 1, 0.05, () -> s.thunderFlash, v -> s.thunderFlash = (float) v, HubPages::pct)),
                                new Row("Preview", "Strikes in front of you. Respects Minecraft's \"Hide Lightning Flashes\".",
                                        new ButtonControl("Strike lightning", true, WeatherController::previewStrike))),
                        Section.switched("Puddles & marks", () -> s.surfaceMemory, v -> s.surfaceMemory = v,
                                new Row("Puddles", "Temporary puddles that fill in the rain, ripple, and dry up after.",
                                        toggle(() -> s.puddles, v -> s.puddles = v), () -> s.surfaceMemory),
                                new Row("Footprints", "Prints in sand, dirt, mud, snow and wet ground, from every player.",
                                        toggle(() -> s.footprints, v -> s.footprints = v), () -> s.surfaceMemory),
                                new Row("Scorch & impacts", "Explosions and lightning scorch the ground; hard landings crack it.",
                                        toggle(() -> s.scorchMarks, v -> s.scorchMarks = v), () -> s.surfaceMemory),
                                new Row("Memory length", "How long marks last before they fade away.",
                                        new SliderControl(0.5, 3, 0.25, () -> s.surfaceDuration, v -> s.surfaceDuration = (float) v, v -> fmt("%.2f×", v)),
                                        () -> s.surfaceMemory)),
                        new Section("Wet surfaces",
                                new Row("Wet ground reflections", "Rain-soaked ground softly reflects the world, strongest at low angles and in puddles.",
                                        toggle(() -> s.wetReflections, v -> s.wetReflections = v), () -> s.surfaceMemory),
                                new Row("Reflection strength", "How clearly wet ground shows what is around it. It never becomes a perfect mirror.",
                                        new SliderControl(0, 1, 0.05, () -> s.wetReflectionStrength, v -> s.wetReflectionStrength = (float) v, HubPages::pct), () -> s.surfaceMemory && s.wetReflections),
                                new Row("Puddle coverage", "How widely shallow water gathers on exposed, supported ground.",
                                        new SliderControl(0, 1, 0.05, () -> s.puddleCoverage, v -> s.puddleCoverage = (float) v, HubPages::pct), () -> s.surfaceMemory && s.puddles),
                                new Row("Reflection", "Strength of sky reflections in puddles; the block remains visible underneath.",
                                        new SliderControl(0, 1, 0.05, () -> s.puddleReflection, v -> s.puddleReflection = (float) v, HubPages::pct), () -> s.surfaceMemory && s.puddles),
                                new Row("Roughness", "Smooth reflective water or a softer, rougher wet surface.",
                                        new SliderControl(0, 1, 0.05, () -> s.puddleRoughness, v -> s.puddleRoughness = (float) v, HubPages::pct), () -> s.surfaceMemory && s.puddles),
                                new Row("Rain ripples", "Strength of raindrop rings disturbing the puddle reflections.",
                                        new SliderControl(0, 1.5, 0.05, () -> s.puddleRipples, v -> s.puddleRipples = (float) v, HubPages::pct), () -> s.surfaceMemory && s.puddles),
                                new Row("Wetting speed", "How quickly local ground gets wet in precipitation.",
                                        new SliderControl(0.25, 4, 0.25, () -> s.surfaceFillSpeed, v -> s.surfaceFillSpeed = (float) v, v -> fmt("%.2fx", v)), () -> s.surfaceMemory),
                                new Row("Drying speed", "How quickly puddles dry after precipitation stops.",
                                        new SliderControl(0.25, 4, 0.25, () -> s.surfaceDrySpeed, v -> s.surfaceDrySpeed = (float) v, v -> fmt("%.2fx", v)), () -> s.surfaceMemory),
                                new Row("Ground splashes", "Small rain impacts with a surface-dependent appearance.",
                                        new SliderControl(0, 2, 0.05, () -> s.rainSplashAmount, v -> s.rainSplashAmount = (float) v, HubPages::pct), () -> s.rainSplashes || s.surfaceMemory && s.premiumPrecipitation)),
                ShareRows.section(dev.felle.visuals.share.SharedLook.WEATHER)));
    }

    // ------------------------------------------------------------------ pvp

    private static HubPage pvp(FellesHubScreen hub) {
        SkySettings s = FellesVisualsClient.settings();
        s.normalize();
        return new HubPage("pvp", "Custom Ground", "Turn the blocks you choose into water, mirror, ice or sky", Glass.ICON_PVP, PVP_ACCENT,
                toggle(() -> s.ironArena, v -> s.ironArena = v),
                () -> !s.ironArena ? "Ground is off" : s.arenaStyle.label + " | " + (s.arenaAllBlocks ? "every solid floor" : s.arenaBlocks.size() == 1 ? "1 block type" : s.arenaBlocks.size() + " block types")
                        + (dev.felle.visuals.pvp.IronArena.presence() > 0.3f ? " | active here" : ""),
                () -> List.of(new Section("Material presets",
                        new Row("", "Select a finish. Reflections follow your sky and the tint you choose.", SceneGallery.ground(s), () -> s.ironArena)),
                        new Section("Material & Colour",
                        new Row("Blocks", "Choose several block types, or every solid floor. Their exposed tops and visible sides change.",
                                new ButtonControl("Choose blocks", true, () -> Minecraft.getInstance().gui.setScreen(new ArenaBlockPickerScreen(hub))), () -> s.ironArena),
                        new Row("Floor material", "Borealis puts the northern lights under glass. Kintsugi sets fine gold seams into dark porcelain. Cycle through all twelve finishes.",
                                new CycleControl<>(List.of(dev.felle.visuals.pvp.ArenaStyle.values()), style -> style.label, () -> s.arenaStyle, v -> s.arenaStyle = v), () -> s.ironArena),
                        new Row("Tint", "Recolour the material while preserving its light and surface detail.",
                                new dev.felle.visuals.ui.control.ColorWheelControl(() -> s.arenaTint, v -> s.arenaTint = v), () -> s.ironArena),
                        new Row("Tint strength", "Zero keeps the material's own colours.",
                                new SliderControl(0, 1, 0.05, () -> s.arenaTintStrength, v -> s.arenaTintStrength = (float) v, v -> pct(v)), () -> s.ironArena)),
                        new Section("Physics & Reflection",
                        new Row("Reflection strength", "How strongly the material mirrors the sky and reflected entities.",
                                new SliderControl(0, 1, 0.05, () -> s.arenaReflectionStrength, v -> s.arenaReflectionStrength = (float) v, v -> pct(v)), () -> s.ironArena && s.arenaStyle != dev.felle.visuals.pvp.ArenaStyle.OPEN_SKY),
                        new Row("Reflect players and mobs", "Draw entities again in the floor. Switch off to save rendering work.",
                                toggle(() -> s.arenaReflectEntities, v -> s.arenaReflectEntities = v), () -> s.ironArena && s.arenaStyle != dev.felle.visuals.pvp.ArenaStyle.OPEN_SKY),
                        new Row("Reflection quality", "Camera-matched reflections: Native, High (2x) or Ultra (3x), bounded by GPU memory limits.",
                                new CycleControl<>(List.of(1, 2, 3), quality -> quality == 1 ? "Native" : quality == 2 ? "High" : "Ultra", () -> s.arenaReflectionQuality, v -> s.arenaReflectionQuality = v), () -> s.ironArena),
                        new Row("Waves", "Calm reflections through flowing swells and moving highlights.",
                                new SliderControl(0, 1, 0.05, () -> s.arenaMotion, v -> s.arenaMotion = (float) v, v -> pct(v)), () -> s.ironArena),
                        new Row("Petal amount", "With the Sakura theme on, zero hides its petals over this floor.",
                                new SliderControl(0, 1, 0.05, () -> s.arenaPetalDensity, v -> s.arenaPetalDensity = (float) v, v -> pct(v)), () -> s.ironArena && s.arenaStyle == dev.felle.visuals.pvp.ArenaStyle.SAKURA_WATER),
                        new Row("Mist", "How thick the atmosphere gets while you stand on the chosen floor.",
                                new SliderControl(0, 1, 0.05, () -> s.arenaFog, v -> s.arenaFog = (float) v, v -> pct(v)), () -> s.ironArena),
                        new Row("Ripples", "Footsteps, landings and raindrops ripple the surface.", toggle(() -> s.arenaRipples, v -> s.arenaRipples = v), () -> s.ironArena)),
                ShareRows.section(dev.felle.visuals.share.SharedLook.GROUND)));
    }

    // ------------------------------------------------------------------ cosmetics

    /** The list of wings, headband and capes and the live preview are drawn by {@link CosmeticsLibrary}. */
    private static HubPage cosmetics(FellesHubScreen hub) {
        SkySettings s = FellesVisualsClient.settings();
        return new HubPage("cosmetics", "Cosmetics", "One per slot, visible to you", Glass.ICON_CAPE, COSMETICS_ACCENT,
                null,
                () -> CosmeticsLibrary.activeName(s),
                () -> List.of(new Section("Visibility",
                        new Row("Hide all cosmetics", "Hide on every player, including yourself. Your selections stay equipped.",
                                toggle(() -> s.viewerHideAllCosmetics, v -> s.viewerHideAllCosmetics = v)),
                        new Row("Hide all capes", "Includes Minecraft capes. Elytra stay visible.",
                                toggle(() -> s.viewerHideAllCapes, v -> s.viewerHideAllCapes = v)),
                        new Row("Hide my cape", "Hide your cape locally while keeping it equipped.",
                                toggle(() -> s.viewerHideOwnCape, v -> s.viewerHideOwnCape = v)),
                        new Row("Hide all wings", "Hide on every player, including yourself. Your selections stay equipped.",
                                toggle(() -> s.viewerHideAllWings, v -> s.viewerHideAllWings = v)),
                        new Row("Hide all hats", "Hide on every player, including yourself. Your selections stay equipped.",
                                toggle(() -> s.viewerHideAllHats, v -> s.viewerHideAllHats = v)),
                        new Row("Hide all headbands", "Hide on every player, including yourself. Your selections stay equipped.",
                                toggle(() -> s.viewerHideAllHeadbands, v -> s.viewerHideAllHeadbands = v)),
                        new Row("Hide all auras", "Hide on every player, including yourself. Your selections stay equipped.",
                                toggle(() -> s.viewerHideAllAuras, v -> s.viewerHideAllAuras = v)),
                        new Row("Hide all back shields", "Hide on every player, including yourself. Your selections stay equipped.",
                                toggle(() -> s.viewerHideAllShields, v -> s.viewerHideAllShields = v)),
                        new Row("Hide all back weapons", "Hide on every player, including yourself. Your selections stay equipped.",
                                toggle(() -> s.viewerHideAllBackWeapons, v -> s.viewerHideAllBackWeapons = v))),
                        onlyIf(hatSection(hub), () -> !s.hideHats), onlyIf(auraSection(s), () -> !s.hideAuras), new Section("Auras",
                                new Row("Wings aura", "Sparkles, moons, orbits or flames around the wings.",
                                        toggle(() -> s.wingsAura, v -> s.wingsAura = v), () -> !s.hideWings && !"SOLID".equals(s.wingsPattern)),
                                new Row("Headband aura", "Light and sparks around the headband.",
                                        toggle(() -> s.bandanaAura, v -> s.bandanaAura = v), () -> !s.hideHeadbands && !"SOLID".equals(s.bandanaPattern))),
                        cosmeticTools(hub),
                        onlyIf(clothSection(s), () -> !s.hideCapes)));
    }

    /** The same group, shown only while {@code shown} holds; a group with no visible rows is left out. */
    private static Section onlyIf(Section section, java.util.function.BooleanSupplier shown) {
        return new Section(section.title(), section.toggle(), section.enabled(), section.rows().stream()
                .map(row -> new Row(row.label(), row.hint(), row.control(), () -> shown.getAsBoolean() && row.visible().getAsBoolean())).toList());
    }

    private static Section auraSection(SkySettings s) {
        return Section.switched("Player aura", () -> s.auraEnabled, v -> s.auraEnabled = v,
                new Row("Main colour", "The outer colour of the outline.", new dev.felle.visuals.ui.control.ColorWheelControl(() -> s.auraColor, c -> s.auraColor = c)),
                new Row("Hot colour", "The colour at the inner edge and in the sparks.", new dev.felle.visuals.ui.control.ColorWheelControl(() -> s.auraColor2, c -> s.auraColor2 = c)),
                new Row("Size", "How far the glow reaches from the body.", new SliderControl(0.5, 2, 0.05, () -> s.auraSize, v -> s.auraSize = (float) v, HubPages::pct)),
                new Row("Intensity", "How bright the outline burns.", new SliderControl(0.2, 2, 0.05, () -> s.auraIntensity, v -> s.auraIntensity = (float) v, HubPages::pct)),
                new Row("Flames", "Tongues of fire licking up the outline.", toggle(() -> s.auraFlames, v -> s.auraFlames = v)),
                new Row("Lightning", "Crackling arcs along the outline and jumping off it.", toggle(() -> s.auraLightning, v -> s.auraLightning = v)),
                new Row("Pulse waves", "Bands of light rising up the body.", toggle(() -> s.auraPulse, v -> s.auraPulse = v)),
                new Row("Embers", "Sparks drifting up around you.", toggle(() -> s.auraEmbers, v -> s.auraEmbers = v)),
                new Row("Orbiting light", "Motes of light circling you.", toggle(() -> s.auraOrbit, v -> s.auraOrbit = v)),
                new Row("Ground circle", "A turning circle of light under your feet.", toggle(() -> s.auraGround, v -> s.auraGround = v)));
    }

    private static Section hatSection(FellesHubScreen hub) {
        var hats = dev.felle.visuals.cosmetics.hat.Hats.settings();
        Runnable save = dev.felle.visuals.cosmetics.hat.Hats::save;
        return new Section("Hats",
                new Row("Hat Lab", "Try hats on, place them on your head, or upload your own 3D model.",
                        new ButtonControl("Open the Hat Lab", true, () -> Minecraft.getInstance().gui.setScreen(new dev.felle.visuals.ui.lab.HatLabScreen(hub)))),
                new Row("Wear a hat", "Show your hat in the world.", toggle(() -> hats.enabled, v -> { hats.enabled = v; save.run(); })),
                new Row("Hat", "The built-in hats and the models you have imported.",
                        new CycleControl<>(dev.felle.visuals.cosmetics.hat.Hats::all,
                                id -> dev.felle.visuals.cosmetics.hat.Hats.all().contains(id) ? dev.felle.visuals.cosmetics.hat.Hats.name(id) : "Choose one",
                                () -> hats.selected, v -> { hats.selected = v; save.run(); }),
                        () -> hats.enabled && !dev.felle.visuals.cosmetics.hat.Hats.all().isEmpty()));
    }

    /** Cape options that do not pick a cape: animation, the library, the picture or video, the folder and elytra. */
    private static Section cosmeticTools(FellesHubScreen hub) {
        SkySettings s = FellesVisualsClient.settings();
        return new Section("Cape tools",
                new Row("Animate GIF / video", "Play the GIF or video on your cape, on loop, with its own timing. Off shows the first frame.",
                        toggle(() -> s.capeAnimate, v -> s.capeAnimate = v), dev.felle.visuals.cosmetics.CapeManager::selectedIsGif),
                new Row("Cape library", "All your capes as thumbnails: search, favourites, rename, and a trash you can restore from.",
                        new ButtonControl("Open library", true,
                                () -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(new dev.felle.visuals.cosmetics.CapeLibraryScreen(hub)))),
                new Row("Add a cape", "Any picture is stretched onto the cape; real 64x32 cape textures are used as drawn. "
                        + "MP4, WEBM, MOV and MKV videos play on the cape, cropped to its shape (first 12 seconds, up to 20 fps).",
                        new ButtonControl("Choose image or video...", true, dev.felle.visuals.cosmetics.CapeManager::pickFile)),
                new Row("Capes folder", "Open the folder; any picture or video you put there shows up in the list.",
                        new ButtonControl("Open folder", false, dev.felle.visuals.cosmetics.CapeManager::openFolder)),
                new Row("Also on elytra", "Use the cape's art on your elytra too, like real capes.",
                        toggle(() -> s.capeElytra, v -> s.capeElytra = v)));
    }

    /** Cloth options for every cape. */
    private static Section clothSection(SkySettings s) {
        return new Section("Cloth",
                new Row("Cloth cloak", "Capes flow like real cloth: they swing as you turn, lift as you run and ripple in the wind.",
                        toggle(() -> s.clothCape, v -> s.clothCape = v)),
                new Row("Cloth sway", "How strongly running and wind move the cloth.",
                        new SliderControl(0, 1.5, 0.05, () -> s.clothSway, v -> s.clothSway = (float) v, v -> pct(v)), () -> s.clothCape),
                new Row("Natural cloth", "Moderate weight, soft folds, slow turns and light wind.",
                        new ButtonControl("Apply", false, () -> {
                            s.clothCape = true; s.clothSway = 1f; s.clothWeight = 1f;
                            s.clothStiffness = 0.65f; s.clothDamping = 0.45f; s.clothTurnResponse = 0.55f;
                            s.clothMovementResponse = 1f; s.clothWindResponse = 1f;
                        })),
                new Row("Fabric weight", "Lighter cloth follows the air; heavier fabric hangs and settles with more weight.",
                        new SliderControl(0.4, 2, 0.05, () -> s.clothWeight, v -> s.clothWeight = (float) v, v -> fmt("%.2fx", v)), () -> s.clothCape),
                new Row("Stiffness", "Resistance to folding, with a softer lower edge.",
                        new SliderControl(0, 1, 0.05, () -> s.clothStiffness, v -> s.clothStiffness = (float) v, HubPages::pct), () -> s.clothCape),
                new Row("Damping", "Higher settles faster; lower preserves more follow-through after movement.",
                        new SliderControl(0, 1, 0.05, () -> s.clothDamping, v -> s.clothDamping = (float) v, HubPages::pct), () -> s.clothCape),
                new Row("Turn response", "Sideways sweep when your body turns.",
                        new SliderControl(0, 1.5, 0.05, () -> s.clothTurnResponse, v -> s.clothTurnResponse = (float) v, HubPages::pct), () -> s.clothCape),
                new Row("Movement response", "Follow-through when starting, stopping, jumping and landing.",
                        new SliderControl(0, 2, 0.05, () -> s.clothMovementResponse, v -> s.clothMovementResponse = (float) v, HubPages::pct), () -> s.clothCape),
                new Row("Wind response", "Small breezes and stronger gusts, independent of walking and turning.",
                        new SliderControl(0, 2, 0.05, () -> s.clothWindResponse, v -> s.clothWindResponse = (float) v, HubPages::pct), () -> s.clothCape));
    }

    private static String clock(double hour) {
        int minutes = (int) Math.round(hour * 60);
        return String.format(Locale.ROOT, "%d:%02d", minutes / 60, minutes % 60);
    }

    private static String pct(double v) { return Math.round(v * 100) + "%"; }

    // ------------------------------------------------------------------ music

    private static HubPage music() {
        MusicVisualizerConfig c = MusicVisualizerClient.config();
        return new HubPage("music", "Music & 3D Lyrics", "Track details and 3D lyrics", Glass.ICON_MUSIC, MUSIC_ACCENT,
                music(() -> c.enabled, v -> c.enabled = v),
                HubPages::nowPlaying,
                () -> musicSections(c));
    }

    private static List<Section> musicSections(MusicVisualizerConfig c) {
        int[][] themes = MusicVisualizerConfig.THEMES.stream().map(t -> new int[] {t.text(), t.accent()}).toArray(int[][]::new);
        return List.of(
                        new Section("Now playing & Music HUD",
                                new Row("", "Playback and track timing reported by the selected media source.",
                                        new dev.felle.visuals.ui.control.NowPlayingControl()),
                                new Row("Source", "Which app to follow. Web players are grouped by browser.",
                                        new CycleControl<>(List.of(MusicSourcePreference.values()), source -> source.label,
                                                () -> c.source, v -> { c.source = v; MusicVisualizerClient.applyConfig(); })),
                                new Row("Music HUD", "Show track progress and synced lyrics. Choose Top center pill for the compact bar.", music(() -> c.showHud, v -> c.showHud = v)),
                                new Row("Auto-hide HUD", "Hide the music bar while world lyrics show the line.",
                                        music(() -> c.hudAutoHide, v -> c.hudAutoHide = v), () -> c.showHud),
                                new Row("HUD position", "Where the now-playing card sits.",
                                        new CycleControl<>(List.of(HudCorner.values()), corner -> corner.label,
                                                () -> c.hudCorner, v -> { c.hudCorner = v; MusicVisualizerClient.applyConfig(); })),
                                new Row("Album art", "Show artwork in the HUD.", music(() -> c.showAlbumArt, v -> c.showAlbumArt = v))),
                        new Section("Lyrics",
                                new Row("Studio preset", "Scatter words in the world as they’re sung and follow the lyrics in the top bar.",
                                        new ButtonControl("Use Studio", false, () -> {
                                            c.studio();
                                            MusicVisualizerClient.applyConfig();
                                            MusicVisualizerClient.repositionLyrics();
                                        })),
                                new Row("Try the look", "Play a silent 12-second sample. Move or turn to check the placement.",
                                        new ButtonControl("Preview 12s", false, MusicVisualizerClient::previewLyrics),
                                        () -> net.minecraft.client.Minecraft.getInstance().level != null),
                                new Row("Lyrics", "Find synchronized lyrics for the HUD and the world.", music(() -> c.showLyrics, v -> c.showLyrics = v)),
                                new Row("World lyrics", "Lyrics placed in the world. Off keeps them in the HUD only.",
                                        music(() -> c.worldLyrics, v -> c.worldLyrics = v), () -> c.showLyrics),
                                new Row("Mode", "Ambient stays high. Cinematic uses a 3D stage. Studio lets you choose the layout.",
                                        new SegmentedControl<>(List.of(LyricsMode.values()), mode -> mode.label,
                                                () -> c.lyricsMode, v -> {
                                                    c.lyricsMode = v;
                                                    MusicVisualizerClient.applyConfig();
                                                    MusicVisualizerClient.repositionLyrics();
                                                }), () -> c.worldLyrics),
                                new Row("Layout", "Scatter places words apart. Arc curves the line. Script uses staggered handwriting. Fixed pins text to the screen.",
                                        new SegmentedControl<>(List.of(LyricsLayout.values()), layout -> layout.label,
                                                () -> c.lyricsLayout, v -> {
                                                    c.layout(v);
                                                    MusicVisualizerClient.applyConfig();
                                                    MusicVisualizerClient.repositionLyrics();
                                                }), () -> c.showLyrics && c.worldLyrics && c.lyricsMode == LyricsMode.STUDIO),
                                new Row("Portrait framing", "Place new words within the centre 9 × 16 crop for vertical clips.",
                                        music(() -> c.portraitFraming, v -> {
                                            c.portraitFraming = v;
                                            MusicVisualizerClient.repositionLyrics();
                                        }), () -> c.showLyrics && c.worldLyrics && c.lyricsMode == LyricsMode.STUDIO && c.lyricsLayout != LyricsLayout.FIXED),
                                new Row("Reveal", "Single replaces each word. Build keeps earlier words visible. Highlight colours the current word. Line shows the whole phrase.",
                                        new SegmentedControl<>(List.of(LyricsReveal.values()), reveal -> reveal.label,
                                                () -> c.lyricsReveal, v -> { c.lyricsReveal = v; MusicVisualizerClient.applyConfig(); }), () -> c.showLyrics && (c.worldLyrics || c.showHud)),
                                new Row("Style", "Float, Kinetic or Slow fade motion.",
                                        new SegmentedControl<>(List.of(LyricsAnimationStyle.values()), style -> style.label,
                                                () -> c.animationStyle, v -> { c.animationStyle = v; MusicVisualizerClient.applyConfig(); })),
                                new Row("Font", "Duet switches to handwriting on held words and endings. Inter keeps a consistent typeface.",
                                        new CycleControl<>(List.of(LyricsFontStyle.values()), font -> font.label,
                                                () -> c.fontStyle, v -> { c.fontStyle = v; MusicVisualizerClient.applyConfig(); })),
                                new Row("Colors", "Text and accent colour theme.",
                                        new SwatchControl(themes, () -> themeIndex(c), i -> {
                                            c.textColor = hex(MusicVisualizerConfig.THEMES.get(i).text());
                                            c.accentColor = hex(MusicVisualizerConfig.THEMES.get(i).accent());
                                            MusicVisualizerClient.applyConfig();
                                        })),
                                new Row("Glow", "Soft glow around the letters.", music(() -> c.glow, v -> c.glow = v)),
                                new Row("Next line preview", "Shows the upcoming line faintly.", music(() -> c.showNextLine, v -> c.showNextLine = v), () -> c.lyricsMode != LyricsMode.STUDIO && c.lyricsReveal == LyricsReveal.WHOLE_LINE),
                                new Row("Music reaction", "Delicate lettering when quiet, slightly larger when powerful.",
                                        music(() -> c.lyricsReactive, v -> c.lyricsReactive = v)),
                                new Row("Reduce motion", "Static words that only fade.",
                                        music(() -> c.reduceMotion, v -> c.reduceMotion = v)),
                                new Row("Lyrics only in the sky", "Every line floats high up in the sky, wherever you look.",
                                        music(() -> c.lyricsSkyOnly, v -> { c.lyricsSkyOnly = v; MusicVisualizerClient.repositionLyrics(); }), () -> c.lyricsMode != LyricsMode.STUDIO),
                                new Row("Prefer open sky", "When you look up, place lyrics against the open sky.",
                                        music(() -> c.preferSkyLyrics, v -> { c.preferSkyLyrics = v; MusicVisualizerClient.repositionLyrics(); }),
                                        () -> !c.lyricsSkyOnly && c.lyricsMode != LyricsMode.STUDIO),
                                new Row("Placement", "Move the lyrics in front of where you are looking.",
                                        new ButtonControl("Place ahead", false, MusicVisualizerClient::repositionLyrics),
                                        () -> c.showLyrics && c.worldLyrics && (c.lyricsMode != LyricsMode.STUDIO || c.lyricsLayout != LyricsLayout.FIXED))),
                        new Section("Look & timing",
                                new Row("Size", "Scale of the lyric text.", musicSlider(0.5, 2, 0.05, () -> c.textScale, v -> c.textScale = (float) v, "%.2f×")),
                                new Row("Opacity", "Overall lyric opacity.", musicSlider(0.2, 1, 0.05, () -> c.opacity, v -> c.opacity = (float) v, "pct")),
                                new Row("Height", "Vertical placement of the lyrics.",
                                        new SliderControl(-0.9, 0.9, 0.02, () -> c.verticalPosition, v -> {
                                            c.verticalPosition = (float) v;
                                            MusicVisualizerClient.applyConfig();
                                            MusicVisualizerClient.repositionLyrics();
                                        }, v -> fmt("%+.2f", v))),
                                new Row("Animation speed", "Speed of the lyric motion.", musicSlider(0.25, 2.5, 0.05, () -> c.animationSpeed, v -> c.animationSpeed = (float) v, "%.2f×")),
                                new Row("Intensity", "How much the words move.", musicSlider(0, 2, 0.05, () -> c.animationIntensity, v -> c.animationIntensity = (float) v, "pct")),
                                new Row("Timing offset", "Shift lyrics if they run early or late for your player.",
                                        new SliderControl(-5000, 5000, 25, () -> c.timingOffsetMs, v -> {
                                            c.timingOffsetMs = (int) Math.round(v);
                                            MusicVisualizerClient.applyConfig();
                                        }, v -> (v > 0 ? "+" : "") + Math.round(v) + " ms"))),
                        new Section("Reset",
                                new Row("Defaults", "Restore every music setting except the master switch.",
                                        new ButtonControl("Reset music settings", false, () -> {
                                            boolean enabled = c.enabled;
                                            c.copyFrom(new MusicVisualizerConfig());
                                            c.enabled = enabled;
                                            MusicVisualizerClient.applyConfig();
                                            MusicVisualizerClient.repositionLyrics();
                                        }))));
    }

    // ------------------------------------------------------------------ helpers

    /** Flattens rows and row groups for a section. */
    private static Row[] rows(Object... parts) {
        List<Row> out = new java.util.ArrayList<>();
        for (Object part : parts) {
            if (part instanceof Row row) out.add(row);
            else out.addAll(List.of((Row[]) part));
        }
        return out.toArray(Row[]::new);
    }

    /** Colour presets, a rainbow hue slider and saturation for Nebula, Caustics or Lightning; shown only for that style. */
    private static Row[] tintRows(SkySettings s, SkyStyle style, int ownSwatch) {
        float base = switch (style) {
            case NEBULA -> SkySettings.NEBULA_BASE_HUE;
            case LIGHTNING -> SkySettings.LIGHTNING_BASE_HUE;
            default -> SkySettings.CAUSTICS_BASE_HUE;
        };
        java.util.function.DoubleSupplier hue = () -> switch (style) {
            case NEBULA -> s.nebulaHue; case LIGHTNING -> s.lightningHue; default -> s.causticsHue; };
        java.util.function.DoubleSupplier saturation = () -> switch (style) {
            case NEBULA -> s.nebulaSaturation; case LIGHTNING -> s.lightningSaturation; default -> s.causticsSaturation; };
        java.util.function.DoubleConsumer setHue = v -> {
            switch (style) { case NEBULA -> s.nebulaHue = (float) v; case LIGHTNING -> s.lightningHue = (float) v; default -> s.causticsHue = (float) v; } };
        java.util.function.DoubleConsumer setSaturation = v -> {
            switch (style) { case NEBULA -> s.nebulaSaturation = (float) v; case LIGHTNING -> s.lightningSaturation = (float) v; default -> s.causticsSaturation = (float) v; } };
        int[][] swatches = java.util.Arrays.stream(SkyTint.values())
                .map(t -> new int[] {0xFFFFFF, t == SkyTint.ORIGINAL ? ownSwatch : t.swatch}).toArray(int[][]::new);
        BooleanSupplier shown = () -> s.style == style;
        return new Row[] {
                new Row(style.label + " colour", "Original, Gray, Pink, Red, Amber, Green, Blue, Violet or Turquoise. Fine-tune with Hue below.",
                        new SwatchControl(swatches, () -> SkyTint.matching((float) hue.getAsDouble(), (float) saturation.getAsDouble(), base), i -> {
                            SkyTint tint = SkyTint.values()[i];
                            setHue.accept(tint.hueFor(base));
                            setSaturation.accept(tint.saturation);
                        }), shown),
                new Row("Hue", "Any colour: drag along the rainbow.",
                        new SliderControl(0, 360, 1, hue, setHue, v -> fmt("%.0fdeg", v))
                                .track(t -> net.minecraft.util.Mth.hsvToRgb((float) t, 0.75f, 1f) & 0xFFFFFF), shown),
                new Row("Saturation", "Zero is a calm gray sky; above 1 is extra vivid.",
                        new SliderControl(0, 1.5, 0.05, saturation, setSaturation, v -> fmt("%.2f", v)), shown)};
    }

    /** A swatch row of colour presets for each recolourable sky, and the eclipse ring and Inferno eye switches. */
    private static Row[] paletteRows(SkySettings s) {
        var out = new java.util.ArrayList<Row>();
        for (SkyStyle style : SkyStyle.choices()) {
            var presets = SkyPalette.of(style);
            if (presets.size() < 2) continue;
            int[][] swatches = presets.stream().map(p -> new int[] {p.core, p.glow}).toArray(int[][]::new);
            out.add(new Row(style.label + " colours",
                    presets.stream().map(p -> p.label).collect(java.util.stream.Collectors.joining(", ")) + ".",
                    new SwatchControl(swatches, () -> presets.indexOf(s.palette(style)), i -> s.setPalette(presets.get(i))),
                    () -> s.style == style));
        }
        out.add(new Row("Eclipse ring", "A thin tilted ring round the eclipse.",
                toggle(() -> s.eclipseRing, v -> s.eclipseRing = v), () -> s.style == SkyStyle.ECLIPSE));
        out.add(new Row("Vortex eye", "Winds the firestorm into a fiery spiral.",
                toggle(() -> s.infernoVortex, v -> s.infernoVortex = v), () -> s.style == SkyStyle.INFERNO));
        return out.toArray(Row[]::new);
    }

    private static ToggleControl toggle(BooleanSupplier get, Consumer<Boolean> set) { return new ToggleControl(get, set); }

    /** A music setting: applied to the running visualizer immediately. */
    private static ToggleControl music(BooleanSupplier get, Consumer<Boolean> set) {
        return new ToggleControl(get, v -> { set.accept(v); MusicVisualizerClient.applyConfig(); });
    }

    private static SliderControl musicSlider(double min, double max, double step, java.util.function.DoubleSupplier get,
                                             java.util.function.DoubleConsumer set, String format) {
        return new SliderControl(min, max, step, get, v -> { set.accept(v); MusicVisualizerClient.applyConfig(); },
                v -> format.equals("pct") ? Math.round(v * 100) + "%" : fmt(format, v));
    }

    private static String nowPlaying() {
        if (!MusicVisualizerClient.config().enabled) return "Off";
        PlaybackSnapshot snapshot = MusicVisualizerClient.snapshot();
        if (!snapshot.hasTrack()) return snapshot.sourceStatus();
        String artist = snapshot.track().artist().isEmpty() ? "" : " — " + snapshot.track().artist();
        return (snapshot.playing() ? "Now playing · " : "Paused · ") + snapshot.track().title() + artist;
    }

    private static int themeIndex(MusicVisualizerConfig c) {
        for (int i = 0; i < MusicVisualizerConfig.THEMES.size(); i++) {
            var theme = MusicVisualizerConfig.THEMES.get(i);
            if (theme.text() == c.textRgb() && theme.accent() == c.accentRgb()) return i;
        }
        return -1;
    }

    private static String titleCase(Enum<?> value) {
        String name = value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String hex(int rgb) { return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF); }

    private static String fmt(String format, double value) { return String.format(Locale.ROOT, format, value); }
}

