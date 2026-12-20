package dev.felle.visuals;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.felle.visuals.cosmetics.CosmeticCategory;
import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Persisted, bounded shader inputs. Independent of Minecraft for configuration tests. */
public final class SkySettings {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public boolean enabled = false;
    public SkyStyle style = SkyStyle.AZURE;
    public AuroraColor auroraColor = AuroraColor.GREEN;
    /** Own colours of the recolourable skies (degrees); the defaults leave them untouched. */
    public static final float NEBULA_BASE_HUE = 265f, CAUSTICS_BASE_HUE = 188f, LIGHTNING_BASE_HUE = 215f;
    public float nebulaHue = NEBULA_BASE_HUE, nebulaSaturation = 1f;
    public float causticsHue = CAUSTICS_BASE_HUE, causticsSaturation = 1f;
    public float lightningHue = LIGHTNING_BASE_HUE, lightningSaturation = 1f;
    /** The colour preset of each recolourable sky: style name to {@link SkyPalette} name; absent means its default. */
    public java.util.Map<String, String> skyPalettes = new java.util.LinkedHashMap<>();
    /** A tilted ring round the eclipse, and the fiery eye of Inferno. */
    public boolean eclipseRing = false, infernoVortex = true;
    public SkyQuality quality = SkyQuality.HIGH;
    /** Sky-only supersampling per axis; 2x renders four sky samples per output pixel. */
    /** 1x by default for performance; 2x/4x supersample only the sky. */
    public int skyResolutionScale = 1;
    public float brightness = 1f;
    public boolean betterShadows = false;
    public dev.felle.visuals.lighting.ShadowQuality shadowQuality = dev.felle.visuals.lighting.ShadowQuality.BALANCED;
    public boolean cloudsEnabled = false;
    /** Skies with no clouds of their own (nebula, galaxy and the other space skies) let Minecraft's clouds drift over them. */
    public boolean spaceClouds = false;
    public float cloudCoverage = 0.55f;
    public float animationSpeed = 1f;
    public boolean showMoon = true;
    /** Holds the sky at {@link #skyHour} and samples the client lighting tracks at that same hour. */
    public boolean fixedTime = false;
    /** Hour of the day, 0 to 24: 0 is midnight, 6 sunrise, 12 noon, 18 sunset. */
    public float skyHour = 0f;
    /** Walking bob moves only the hand; the world (ground and sky) stays still. */
    public boolean steadyView = false;
    /** Client-side weather override; the server's weather is untouched. */
    public dev.felle.visuals.weather.WeatherMode weather = dev.felle.visuals.weather.WeatherMode.WORLD;
    /** Finer rain streaks and soft snowflakes. */
    public boolean premiumPrecipitation = false;
    public boolean neutralRainSplashes = false;
    /** Grey drops springing up where rain lands, and bouncing off entities standing in it. */
    public boolean rainSplashes = false, rainOnEntities = true;
    /** 0 is neutral grey rain, 1 a cool blue cast. */
    public float rainTint = 0f;
    public float rainStreakOpacity = 0.65f, rainStreakWidth = 1f;
    /** Length of each raindrop; 1 is a short natural drop. */
    public float rainDropLength = 1f;
    /** Wet ground reflects the world around it: softly, by viewing angle, and strongest in puddles. */
    public boolean wetReflections = true;
    public float wetReflectionStrength = 0.65f;
    /** A glowing outline around you; every effect below can be combined with the others. */
    public String collectionAura = "";
    public boolean auraEnabled = false, auraFlames = true, auraLightning = false, auraPulse = false, auraEmbers = true, auraOrbit = false, auraGround = false;
    public int auraColor = 0xFF2E4D, auraColor2 = 0xFFB347;
    public float auraSize = 1f, auraIntensity = 1f;
    /**
     * Scales the weather-driven wind; 0.5 is normal. Not a player setting: it is never read from the config, so the
     * wind cannot be left switched off. Visual tests set it directly.
     */
    public float windStrength = 0.5f;
    public boolean windSound = false;
    public float thunderFrequency = 1f, thunderVolume = 1f, thunderFlash = 1f;
    /** Detailed rain coverage, draw distance and clear foreground radius. */
    public float rainAmount = 1f, rainDistance = 12f, rainClearRadius = 2f;
    /** More rain toward the distance, a light veil close by. */
    public boolean rainDenserFar = true;
    /** Strength of passing rain bands and wind-driven vanilla snow. Zero drift uses the original snow path. */
    public float rainBands = 0.72f, snowDrift = 0f;
    /** Rain/snow mist: blocks until the world is fully hidden, and how much sky shows through overhead. */
    public float mistDistance = 200f, mistSky = 0.35f;
    public boolean weatherMist = false;
    /** PvP: iron blocks become a misty, grey water floor. */
    public boolean ironArena = false, arenaRipples = true;
    public float arenaFog = 0.6f;
    /** Registry id of the arena substrate; existing configs keep iron. */
    public String arenaBlock = "minecraft:iron_block";
    /** Multiple floor substrates; null is the legacy single-block format until normalized. */
    public java.util.List<String> arenaBlocks = new java.util.ArrayList<>(java.util.List.of("minecraft:iron_block"));
    public int arenaTint = 0x8AB4FF;
    public float arenaTintStrength = 0f, arenaReflectionStrength = 1f;
    public boolean arenaReflectEntities = true;
    public boolean arenaAllBlocks = false, arenaPetals = true;
    public float arenaPetalDensity = 0.5f, arenaMotion = 0.65f;
    public int arenaReflectionQuality = 2;
    public dev.felle.visuals.pvp.ArenaStyle arenaStyle = dev.felle.visuals.pvp.ArenaStyle.DARK_WATER;
    /** Surface memory: puddles, wet and snowy ground, footprints, impact marks and scorch marks that fade. */
    public boolean surfaceMemory = false, puddles = true, footprints = true, scorchMarks = true;
    public float surfaceDuration = 1f;
    /** Local precipitation and shallow-water material controls. */
    public float puddleCoverage = 0.55f, puddleReflection = 0.7f, puddleRoughness = 0.25f, puddleRipples = 0.7f;
    public float surfaceFillSpeed = 1f, surfaceDrySpeed = 1f, rainSplashAmount = 1f;
    public float stormCloudDepth = 1f;
    /** Cosmetics: a custom cape (PNG in config/fellesvisuals/capes), shown only to you. */
    public boolean capeEnabled = false, capeElytra = true;
    public boolean wingsEnabled = false, bandanaEnabled = false;
    /** Cosmetic slots taken out of the tab and not worn. */
    public boolean viewerHideAllCosmetics, viewerHideAllCapes, viewerHideOwnCape, viewerHideAllWings, viewerHideAllHats, viewerHideAllHeadbands, viewerHideAllAuras;
    public boolean hideWings = false, hideHeadbands = false, hideHats = false, hideAuras = false, hideCapes = false;
    /** The Mojang capes section of the library, hidden on its own. */
    public boolean hideMojangCapes = false;
    /** Shows the cosmetics kept back by default ({@code CosmeticCatalog.imperfect*}). */
    public boolean enableImperfection = false;
    /** Back gear: a shield or a sword, each a {@code BackGear} name. See {@link #wearOnBack}. */
    public boolean shieldEnabled = false, weaponEnabled = false;
    public String shieldStyle = "VANGUARD_SHIELD", weaponStyle = "VANILLA_SWORD";
    /** Put the cosmetic shield away while you hold a real one. */
    public boolean shieldHideWhenHeld = true;
    public boolean hideShields = false, hideBackWeapons = false, viewerHideAllShields, viewerHideAllBackWeapons;
    public int wingsColor = 0x222222, bandanaColor = 0xFFFFFF;
    public String wingsPattern = "SOLID", bandanaPattern = "SOLID";
    /** The aura around a patterned cosmetic (sparkles, moons, orbits, lightning, flames), not the cosmetic itself. */
    public boolean wingsAura = true, bandanaAura = true;
    /** GIF capes: play the animation on loop (off shows the first frame). */
    public boolean capeAnimate = true;
    /** Cloth cloak: capes move like real cloth (all players' capes, in your view). */
    public boolean clothCape = true;
    public float clothSway = 1f;
    /** Natural cloth: weight, bend resistance, motion decay and independent response strengths. */
    public float clothWeight = 1f, clothStiffness = 0.65f, clothDamping = 0.45f;
    public float clothTurnResponse = 0.55f, clothMovementResponse = 1f, clothWindResponse = 1f;
    /** Ambience: heavy fog, mist and sound for the Deep Dark, the Pale Garden and caves. */
    public boolean ambience = false, ambienceDeepDark = true, ambiencePaleGarden = true, ambienceCaves = true, ambienceMist = true, ambienceSounds = true;
    public float ambienceIntensity = 1f;
    /** Nether (ash, embers, heat haze, grading), End (void motes, light ribbons, sounds), overworld day/night. */
    public boolean ambienceNether = true, ambienceEnd = true, ambienceHeat = true, ambienceDayNight = true, ambienceUnderwater = true;
    public boolean ambienceSurface = true, ambienceAurora = true;
    public float ambienceGrade = 1f;
    /** How much the picture sways under water (0 = still). Kept low by default: strong sway makes people queasy. */
    public float underwaterWobble = 0.4f;
    /** Draw the volumetric clouds into a cache a few times a second instead of every frame. */
    public boolean cloudCache = true;
    /** How many times a second a moving light re-meshes the chunks around it (each pass rebuilds a block of chunks). */
    public float dynamicLightRate = 10f;
    public float cloudRefreshRate = 15f;
    /** Coloured lights: block light takes the colour of nearby sources; sources glow in their colour. */
    public boolean coloredLights = false, coloredLightGlow = true;
    public float coloredLightStrength = 1f;
    /** Stars: density, brightness, colour variation, twinkle. Shooting stars: per minute, length, speed, colour preset. */
    public float starDensity = 1f, starBrightness = 1f, starColor = 1f, starTwinkle = 0.15f, meteorFrequency = 2f, meteorLength = 0.18f, meteorSpeed = 0.6f, meteorColor = 0f;
    /** Dynamic lights (like OptiFine): held light items, dropped light items, burning and glowing entities. */
    public boolean dynamicLights = false, dynamicLightsItems = true, dynamicLightsEntities = true;
    public boolean bloom = false;
    public float bloomStrength = 0.8f;
    public String capeName = "";
    /** A themed cape matching a wing/headband style (FIRE, GALAXY, ...) instead of a custom image; empty = image. */
    public String capeTheme = "";
    /** Menu previews only, never saved: the hat a preview tile shows (an id from Hats), or "" for none. */
    public transient String hatPreview = "";
    /** The themed cape last chosen (kept while a custom cape is worn) and its colour for recolourable themes. */
    public String capeThemeChoice = "FIRE";
    public int capeColor = dev.felle.visuals.cosmetics.CosmeticStyle.FIRE.signatureColor();
    /** Selected colourways for wardrobe families. The actual pieces keep their stable names. */
    public java.util.Map<String, String> wardrobeStyles = new java.util.LinkedHashMap<>();
    /** One colour per slot and style. Scalar fields hold the worn colours. */
    public java.util.Map<String, Integer> cosmeticColors = new java.util.LinkedHashMap<>();
    /** Which built-in default colours this file was saved with; older files are moved to the current ones once. */
    public int cosmeticDefaultsVersion = COSMETIC_DEFAULTS;
    private static final int COSMETIC_DEFAULTS = 2;

    public int cosmeticColor(CosmeticCategory category, String cosmetic) {
        Integer chosen = cosmeticColors == null ? null : cosmeticColors.get(category.name() + ":" + cosmetic);
        if (chosen != null) return chosen & 0xFFFFFF;
        int unpicked = defaultColor(category, cosmetic);
        return switch (category) {
            case WINGS -> cosmetic.equals(wingsPattern) ? wingsColor & 0xFFFFFF : unpicked;
            case HEADBAND -> cosmetic.equals(bandanaPattern) ? bandanaColor & 0xFFFFFF : unpicked;
            case CAPE -> cosmetic.equals(capeTheme.isEmpty() ? capeThemeChoice : capeTheme) ? capeColor & 0xFFFFFF : unpicked;
            default -> throw new IllegalArgumentException("Colour is stored separately for " + category);
        };
    }

    /** The colour of a cosmetic nobody has coloured yet: its style's signature colour, else the slot's plain default. */
    private static int defaultColor(CosmeticCategory category, String cosmetic) {
        int signature = dev.felle.visuals.cosmetics.CosmeticStyle.exists(cosmetic)
            ? dev.felle.visuals.cosmetics.CosmeticStyle.of(cosmetic).signatureColor() : -1;
        if (signature >= 0) return signature;
        return switch (category) {
            case WINGS -> 0x222222;
            case HEADBAND -> 0xFFFFFF;
            default -> 0;
        };
    }

    private void upgradeTint(String id, int previous) {
        if (!dev.felle.visuals.cosmetics.CosmeticStyle.exists(id)) return;
        int next = dev.felle.visuals.cosmetics.CosmeticStyle.of(id).signatureColor();
        for (CosmeticCategory slot : java.util.List.of(CosmeticCategory.WINGS, CosmeticCategory.HEADBAND, CosmeticCategory.CAPE)) {
            if (cosmeticColor(slot, id) == previous) setCosmeticColor(slot, id, next);
        }
    }

    /** A set wears one colour: its wings, headband and cape all take it. */
    public void setSetColor(String cosmetic, int rgb) {
        setCosmeticColor(CosmeticCategory.WINGS, cosmetic, rgb);
        setCosmeticColor(CosmeticCategory.HEADBAND, cosmetic, rgb);
        setCosmeticColor(CosmeticCategory.CAPE, cosmetic, rgb);
    }

    /**
     * Settings saved before signature colours existed hold the old white fallbacks for Fire, Galaxy, Storm and Neon
     * (switching styles saved them), which would hide the new defaults. Their colours are reset once.
     */
    private void adoptSignatureColors() {
        String cape = capeTheme.isEmpty() ? capeThemeChoice : capeTheme;
        for (dev.felle.visuals.cosmetics.CosmeticStyle style : dev.felle.visuals.cosmetics.CosmeticStyle.values()) {
            int signature = style.signatureColor();
            if (signature < 0) continue;
            if (cosmeticColors != null) for (CosmeticCategory category : java.util.List.of(CosmeticCategory.WINGS, CosmeticCategory.HEADBAND, CosmeticCategory.CAPE))
                cosmeticColors.remove(category.name() + ":" + style.name());
            if (style.name().equals(wingsPattern)) wingsColor = signature;
            if (style.name().equals(bandanaPattern)) bandanaColor = signature;
            if (style.name().equals(cape)) capeColor = signature;
        }
        cosmeticDefaultsVersion = COSMETIC_DEFAULTS;
    }

    public void setCosmeticColor(CosmeticCategory category, String cosmetic, int rgb) {
        if (cosmeticColors == null) cosmeticColors = new java.util.LinkedHashMap<>();
        rgb &= 0xFFFFFF;
        cosmeticColors.put(category.name() + ":" + cosmetic, rgb);
        switch (category) {
            case WINGS -> { if (cosmetic.equals(wingsPattern)) wingsColor = rgb; }
            case HEADBAND -> { if (cosmetic.equals(bandanaPattern)) bandanaColor = rgb; }
            case CAPE -> { if (cosmetic.equals(capeTheme.isEmpty() ? capeThemeChoice : capeTheme)) capeColor = rgb; }
            default -> throw new IllegalArgumentException("Colour is stored separately for " + category);
        }
    }

    /** Remember the outgoing cosmetic before changing slots, then restore the incoming cosmetic's colour. */
    public void selectCosmeticStyle(CosmeticCategory category, String cosmetic) {
        int next = cosmeticColor(category, cosmetic);
        switch (category) {
            case WINGS -> {
                setCosmeticColor(category, wingsPattern, wingsColor);
                wingsPattern = cosmetic;
                wingsColor = next;
            }
            case HEADBAND -> {
                setCosmeticColor(category, bandanaPattern, bandanaColor);
                bandanaPattern = cosmetic;
                bandanaColor = next;
            }
            case CAPE -> {
                setCosmeticColor(category, capeTheme.isEmpty() ? capeThemeChoice : capeTheme, capeColor);
                capeTheme = capeThemeChoice = cosmetic;
                capeColor = next;
            }
            default -> throw new IllegalArgumentException("Style is stored separately for " + category);
        }
    }

    private void normalizeCosmeticColors() {
        java.util.Map<String, Integer> clean = new java.util.LinkedHashMap<>();
        if (cosmeticColors != null) cosmeticColors.forEach((key, rgb) -> {
            if (key != null && key.matches("(?:WINGS|HEADBAND|CAPE):[A-Z_]+") && rgb != null) clean.put(key, rgb & 0xFFFFFF);
        });
        cosmeticColors = clean;
        // Existing configurations retain the legacy colour on the cosmetic that was selected.
        String cape = capeTheme.isEmpty() ? capeThemeChoice : capeTheme;
        setCosmeticColor(CosmeticCategory.WINGS, wingsPattern, cosmeticColor(CosmeticCategory.WINGS, wingsPattern));
        setCosmeticColor(CosmeticCategory.HEADBAND, bandanaPattern, cosmeticColor(CosmeticCategory.HEADBAND, bandanaPattern));
        setCosmeticColor(CosmeticCategory.CAPE, cape, cosmeticColor(CosmeticCategory.CAPE, cape));
    }

    /** The colour preset {@code style} wears, or null for skies without presets. */
    public SkyPalette palette(SkyStyle style) {
        return SkyPalette.chosen(style, skyPalettes == null ? null : skyPalettes.get(style.name()));
    }

    public void setPalette(SkyPalette palette) {
        if (palette.owner == null) return;
        if (skyPalettes == null) skyPalettes = new java.util.LinkedHashMap<>();
        skyPalettes.put(palette.owner.name(), palette.name());
    }

    /** The shader's palette uniforms for {@code style}. */
    public float[] paletteUniforms(SkyStyle style) { return SkyPalette.uniforms(palette(style), eclipseRing, infernoVortex); }

    /** Hue shift (turns) and saturation for the active style; neutral for styles without a colour choice. */
    public float[] styleTint() {
        return switch (style) {
            case NEBULA -> SkyTint.shaderTint(nebulaHue, nebulaSaturation, NEBULA_BASE_HUE);
            case CAUSTICS -> SkyTint.shaderTint(causticsHue, causticsSaturation, CAUSTICS_BASE_HUE);
            case LIGHTNING -> SkyTint.shaderTint(lightningHue, lightningSaturation, LIGHTNING_BASE_HUE);
            default -> new float[] {0f, 1f};
        };
    }

    /** Preserve the world's day number for multi-day tracks such as the lunar cycle. Tick zero is 06:00. */
    public long visualClockTicks(long worldTicks) {
        if (!enabled || (!fixedTime && !style.nightOnly())) return worldTicks;
        int hourTicks = Math.round((style.nightOnly() ? 0f : skyHour) * 1000f);
        return worldTicks - Math.floorMod(worldTicks, 24000L) + Math.floorMod(hourTicks - 6000, 24000);
    }

    public void normalize() {
        if (arenaBlock == null || !arenaBlock.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) arenaBlock = "minecraft:iron_block";
        if (arenaBlocks == null) arenaBlocks = new java.util.ArrayList<>(java.util.List.of(arenaBlock));
        else arenaBlocks = new java.util.ArrayList<>(arenaBlocks.stream().filter(id -> id != null && id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")).distinct().toList());
        arenaTint &= 0xFFFFFF;
        arenaTintStrength = bound(arenaTintStrength, 0f, 1f, 0f);
        arenaReflectionStrength = bound(arenaReflectionStrength, 0f, 1f, 1f);
        if (arenaStyle == null) arenaStyle = dev.felle.visuals.pvp.ArenaStyle.DARK_WATER;
        if (style == null || !style.selectable()) style = SkyStyle.AZURE;
        if (wardrobeStyles == null) wardrobeStyles = new java.util.LinkedHashMap<>();
        if (collectionAura == null) collectionAura = "";
        if ("ASHEN_OATH".equals(collectionAura) || "PELAGIC".equals(collectionAura)) {
            collectionAura = "";
            auraEnabled = false;
        }
        if (dev.felle.visuals.cosmetics.CosmeticCatalog.retiredHeadband(bandanaPattern)) { bandanaEnabled = false; bandanaPattern = "SOLID"; }
        if (dev.felle.visuals.cosmetics.CosmeticCatalog.retiredWing(wingsPattern)) { wingsEnabled = false; wingsPattern = "SOLID"; }
        if (!dev.felle.visuals.cosmetics.FounderEffects.special(wingsPattern) && !dev.felle.visuals.cosmetics.CosmeticStyle.exists(wingsPattern)) wingsPattern = "SOLID";
        if (!dev.felle.visuals.cosmetics.FounderEffects.FOUNDER.equals(bandanaPattern) && !validBodyStyle(bandanaPattern)) bandanaPattern = "SOLID";
        wingsColor &= 0xFFFFFF; bandanaColor &= 0xFFFFFF;
        if (dev.felle.visuals.cosmetics.CosmeticCatalog.retiredCapeTheme(capeTheme)) { capeEnabled = false; capeTheme = ""; }
        if (!validCapeTheme(capeTheme)) capeTheme = "";
        if (capeThemeChoice == null || capeThemeChoice.isEmpty() || !validCapeTheme(capeThemeChoice)) capeThemeChoice = "FIRE";
        capeColor &= 0xFFFFFF;
        if (cosmeticDefaultsVersion < 1) adoptSignatureColors();
        if (cosmeticDefaultsVersion < 2) {
            // Migrate only the former factory colours. Leave player tints alone.
            upgradeTint("FCLIENT", 0xA884FF);
            upgradeTint("MIST", 0xA7B6DC);
            upgradeTint("RUNE", 0xC2F447);
            upgradeTint("SAKURA_BLOOM", 0xFF86AB);
        }
        cosmeticDefaultsVersion = COSMETIC_DEFAULTS;
        normalizeCosmeticColors();
        if (capeName == null || capeName.contains("/") || capeName.contains("\\") || capeName.contains("..")) capeName = "";
        if (capeName.equals("Snow Leopard.png")) capeName = "Snow Leopard.gif";
        if (dev.felle.visuals.cosmetics.CosmeticCatalog.retiredCapeFile(capeName)) {
            if (capeTheme.isEmpty()) capeEnabled = false;
            capeName = "";
        }
        normalizePalettes();
        normalizeGear();
        if (auroraColor == null) auroraColor = AuroraColor.GREEN;
        if (shadowQuality == null) shadowQuality = dev.felle.visuals.lighting.ShadowQuality.BALANCED;
        if (quality == null) quality = SkyQuality.HIGH;
        if (weather == null) weather = dev.felle.visuals.weather.WeatherMode.WORLD;
        if (skyResolutionScale != 0 && skyResolutionScale != 1 && skyResolutionScale != 2 && skyResolutionScale != 4) skyResolutionScale = 1;
        brightness = bound(brightness, 0.3f, 1.8f, 1f);
        skyHour = bound(skyHour, 0f, 24f, 0f);
        cloudCoverage = bound(cloudCoverage, 0f, 1f, 0.55f);
        animationSpeed = bound(animationSpeed, 0f, 2f, 1f);
        nebulaHue = bound(nebulaHue, 0f, 360f, NEBULA_BASE_HUE);
        nebulaSaturation = bound(nebulaSaturation, 0f, 1.5f, 1f);
        causticsHue = bound(causticsHue, 0f, 360f, CAUSTICS_BASE_HUE);
        causticsSaturation = bound(causticsSaturation, 0f, 1.5f, 1f);
        lightningHue = bound(lightningHue, 0f, 360f, LIGHTNING_BASE_HUE);
        lightningSaturation = bound(lightningSaturation, 0f, 1.5f, 1f);
        windStrength = bound(windStrength, 0f, 1f, 0.5f);
        thunderFrequency = bound(thunderFrequency, 0f, 2f, 1f);
        thunderVolume = bound(thunderVolume, 0f, 2f, 1f);
        thunderFlash = bound(thunderFlash, 0f, 1f, 1f);
        rainStreakOpacity = bound(rainStreakOpacity, 0.1f, 1f, 0.65f);
        rainDropLength = bound(rainDropLength, 0.4f, 2.5f, 1.0f);
        wetReflectionStrength = bound(wetReflectionStrength, 0.0f, 1.0f, 0.65f);
        auraSize = bound(auraSize, 0.5f, 2.0f, 1.0f);
        auraIntensity = bound(auraIntensity, 0.2f, 2.0f, 1.0f);
        auraColor &= 0xFFFFFF; auraColor2 &= 0xFFFFFF;
        rainStreakWidth = bound(rainStreakWidth, 0.35f, 2f, 1f);
        rainAmount = bound(rainAmount, 0.2f, 1.5f, 1f);
        rainBands = bound(rainBands, 0f, 1f, 0.72f);
        snowDrift = bound(snowDrift, 0f, 1f, 0f);
        rainDistance = bound(rainDistance, 4f, 20f, 12f);
        rainClearRadius = bound(rainClearRadius, 0f, 8f, 2f);
        mistDistance = bound(mistDistance, 24f, 320f, 200f);
        mistSky = bound(mistSky, 0f, 1f, 0.35f);
        arenaPetalDensity = bound(arenaPetalDensity, 0f, 1f, 0.5f);
        arenaMotion = bound(arenaMotion, 0f, 1f, 0.65f);
        if (arenaReflectionQuality < 1 || arenaReflectionQuality > 3) arenaReflectionQuality = 2;
        arenaFog = bound(arenaFog, 0f, 1f, 0.6f);
        clothSway = bound(clothSway, 0f, 1.5f, 1f);
        clothWeight = bound(clothWeight, 0.4f, 2f, 1f);
        clothStiffness = bound(clothStiffness, 0f, 1f, 0.65f);
        clothDamping = bound(clothDamping, 0f, 1f, 0.45f);
        clothTurnResponse = bound(clothTurnResponse, 0f, 1.5f, 0.55f);
        clothMovementResponse = bound(clothMovementResponse, 0f, 2f, 1f);
        clothWindResponse = bound(clothWindResponse, 0f, 2f, 1f);
        puddleCoverage = bound(puddleCoverage, 0f, 1f, 0.55f);
        puddleReflection = bound(puddleReflection, 0f, 1f, 0.7f);
        puddleRoughness = bound(puddleRoughness, 0f, 1f, 0.25f);
        puddleRipples = bound(puddleRipples, 0f, 1.5f, 0.7f);
        surfaceFillSpeed = bound(surfaceFillSpeed, 0.25f, 4f, 1f);
        surfaceDrySpeed = bound(surfaceDrySpeed, 0.25f, 4f, 1f);
        rainSplashAmount = bound(rainSplashAmount, 0f, 2f, 1f);
        rainTint = bound(rainTint, 0f, 1f, 0f);
        stormCloudDepth = bound(stormCloudDepth, 0f, 1f, 1f);
        starDensity = bound(starDensity, 0.25f, 3f, 1f);
        starBrightness = bound(starBrightness, 0.25f, 3f, 1f);
        starColor = bound(starColor, 0f, 2f, 1f);
        starTwinkle = bound(starTwinkle, 0f, 1f, 0.15f);
        meteorFrequency = bound(meteorFrequency, 0f, 30f, 2f);
        meteorLength = bound(meteorLength, 0.05f, 0.6f, 0.18f);
        meteorSpeed = bound(meteorSpeed, 0.2f, 2f, 0.6f);
        meteorColor = bound(meteorColor, 0f, 5f, 0f);
        meteorColor = Math.round(meteorColor);
        ambienceIntensity = bound(ambienceIntensity, 0f, 1.5f, 1f);
        ambienceGrade = bound(ambienceGrade, 0f, 1.5f, 1f);
        underwaterWobble = bound(underwaterWobble, 0f, 1f, 0.4f);
        cloudRefreshRate = bound(cloudRefreshRate, 4f, 60f, 15f);
        dynamicLightRate = bound(dynamicLightRate, 2f, 20f, 10f);
        bloomStrength = bound(bloomStrength, 0f, 1.5f, 0.8f);
        coloredLightStrength = bound(coloredLightStrength, 0f, 1.5f, 1f);
        surfaceDuration = bound(surfaceDuration, 0.5f, 3f, 1f);
    }

    /** Keeps only presets that exist and belong to the sky they are stored under. */
    private void normalizePalettes() {
        java.util.Map<String, String> clean = new java.util.LinkedHashMap<>();
        if (skyPalettes != null) skyPalettes.forEach((style, name) -> {
            for (SkyPalette palette : SkyPalette.values())
                if (palette.owner != null && palette.owner.name().equals(style) && palette.name().equals(name)) clean.put(style, name);
        });
        skyPalettes = clean;
    }

    /** The back slot holds one thing, so putting one on takes the other two off. */
    public void wearOnBack(CosmeticCategory slot) {
        capeEnabled = slot == CosmeticCategory.CAPE;
        shieldEnabled = slot == CosmeticCategory.SHIELD;
        weaponEnabled = slot == CosmeticCategory.BACK_WEAPON;
    }

    private void normalizeGear() {
        if (shieldEnabled) weaponEnabled = false;
        if (shieldEnabled || weaponEnabled) capeEnabled = false;
        var shield = dev.felle.visuals.cosmetics.BackGear.of(shieldStyle, CosmeticCategory.SHIELD);
        var weapon = dev.felle.visuals.cosmetics.BackGear.of(weaponStyle, CosmeticCategory.BACK_WEAPON);
        shieldStyle = shield.name();
        weaponStyle = weapon.name();
    }

    /** A style the headband and capes can wear (not the wings-only shapes). */
    private static boolean validBodyStyle(String name) {
        return dev.felle.visuals.cosmetics.CosmeticStyle.exists(name) && dev.felle.visuals.cosmetics.CosmeticStyle.of(name).onBody();
    }

    /** "" (an image cape), a body style other than plain cloth, or one of the portal looks. */
    private static boolean validCapeTheme(String theme) {
        if (theme == null) return false;
        if (dev.felle.visuals.cosmetics.CosmeticCatalog.retiredCapeTheme(theme)) return false;
        if (theme.isEmpty()) return true;
        for (var look : dev.felle.visuals.portal.PortalSettings.Look.values()) if (theme.equals("PORTAL_" + look.name())) return true;
        return validBodyStyle(theme) && dev.felle.visuals.cosmetics.CosmeticStyle.of(theme).hasThemedCape();
    }

    private static float bound(float value, float min, float max, float fallback) {
        float normalized = Float.isFinite(value) ? Math.clamp(value, min, max) : fallback;
        if (!Float.isFinite(value) || normalized != value)
            LOGGER.warning("Out-of-range FellesVisuals numeric setting; recovered to " + normalized);
        return normalized;
    }

    public static SkySettings load(Path file) {
        SkySettings result = new SkySettings();
        try {
            JsonObject json = SettingsFiles.readObject(file);
            if (json == null) return result;
            read(json, "enabled", value -> result.enabled = bool(value));
            read(json, "style", value -> result.style = SkyStyle.valueOf(value.getAsString()));
            read(json, "auroraColor", value -> result.auroraColor = AuroraColor.valueOf(value.getAsString()));
            read(json, "betterShadows", value -> result.betterShadows = bool(value));
            read(json, "shadowQuality", value -> result.shadowQuality = dev.felle.visuals.lighting.ShadowQuality.valueOf(value.getAsString()));
            read(json, "quality", value -> result.quality = SkyQuality.valueOf(value.getAsString()));
            read(json, "skyResolutionScale", value -> result.skyResolutionScale = resolutionScale(value));
            read(json, "brightness", value -> result.brightness = value.getAsFloat());
            read(json, "cloudsEnabled", value -> result.cloudsEnabled = bool(value));
            read(json, "spaceClouds", value -> result.spaceClouds = bool(value));
            read(json, "cloudCoverage", value -> result.cloudCoverage = value.getAsFloat());
            read(json, "animationSpeed", value -> result.animationSpeed = value.getAsFloat());
            read(json, "nebulaHue", value -> result.nebulaHue = value.getAsFloat());
            read(json, "nebulaSaturation", value -> result.nebulaSaturation = value.getAsFloat());
            read(json, "causticsHue", value -> result.causticsHue = value.getAsFloat());
            read(json, "causticsSaturation", value -> result.causticsSaturation = value.getAsFloat());
            read(json, "lightningHue", value -> result.lightningHue = value.getAsFloat());
            read(json, "lightningSaturation", value -> result.lightningSaturation = value.getAsFloat());
            read(json, "skyPalettes", value -> {
                if (!value.isJsonObject()) throw new IllegalArgumentException("Expected sky palettes");
                value.getAsJsonObject().entrySet().forEach(entry -> {
                    JsonElement name = entry.getValue();
                    if (name.isJsonPrimitive() && name.getAsJsonPrimitive().isString()) result.skyPalettes.put(entry.getKey(), name.getAsString());
                });
            });
            read(json, "eclipseRing", value -> result.eclipseRing = bool(value));
            read(json, "infernoVortex", value -> result.infernoVortex = bool(value));
            read(json, "shieldEnabled", value -> result.shieldEnabled = bool(value));
            read(json, "weaponEnabled", value -> result.weaponEnabled = bool(value));
            read(json, "shieldStyle", value -> result.shieldStyle = value.getAsString());
            read(json, "weaponStyle", value -> result.weaponStyle = value.getAsString());
            read(json, "shieldHideWhenHeld", value -> result.shieldHideWhenHeld = bool(value));
            read(json, "hideShields", value -> result.hideShields = bool(value));
            read(json, "hideBackWeapons", value -> result.hideBackWeapons = bool(value));
            read(json, "viewerHideAllShields", value -> result.viewerHideAllShields = bool(value));
            read(json, "viewerHideAllBackWeapons", value -> result.viewerHideAllBackWeapons = bool(value));
            read(json, "showMoon", value -> result.showMoon = bool(value));
            // Older files had an "Always night" switch; the default hour is midnight, so it carries over.
            read(json, "alwaysNight", value -> result.fixedTime = bool(value));
            read(json, "fixedTime", value -> result.fixedTime = bool(value));
            read(json, "skyHour", value -> result.skyHour = value.getAsFloat());
            read(json, "steadyView", value -> result.steadyView = bool(value));
            read(json, "weather", value -> result.weather = dev.felle.visuals.weather.WeatherMode.parse(value.getAsString()));
            read(json, "premiumPrecipitation", value -> result.premiumPrecipitation = bool(value));
            read(json, "windSound", value -> result.windSound = bool(value));
            read(json, "weatherMist", value -> result.weatherMist = bool(value));
            read(json, "thunderFrequency", value -> result.thunderFrequency = value.getAsFloat());
            read(json, "thunderVolume", value -> result.thunderVolume = value.getAsFloat());
            read(json, "thunderFlash", value -> result.thunderFlash = value.getAsFloat());
            read(json, "rainAmount", value -> result.rainAmount = value.getAsFloat());
            read(json, "rainDistance", value -> result.rainDistance = value.getAsFloat());
            read(json, "rainClearRadius", value -> result.rainClearRadius = value.getAsFloat());
            read(json, "rainDenserFar", value -> result.rainDenserFar = bool(value));
            read(json, "rainBands", value -> result.rainBands = value.getAsFloat());
            read(json, "snowDrift", value -> result.snowDrift = value.getAsFloat());
            read(json, "mistDistance", value -> result.mistDistance = value.getAsFloat() == 80f ? 200f : value.getAsFloat());
            read(json, "mistSky", value -> result.mistSky = value.getAsFloat());
            read(json, "arenaBlock", value -> {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Expected block id");
                result.arenaBlock = value.getAsString();
            });
            result.arenaBlocks = null; // Migrate the old single id when the new list is absent or malformed.
            read(json, "arenaBlocks", value -> {
                if (!value.isJsonArray()) throw new IllegalArgumentException("Expected block ids");
                var ids = new java.util.ArrayList<String>();
                for (JsonElement id : value.getAsJsonArray()) if (id.isJsonPrimitive() && id.getAsJsonPrimitive().isString()) ids.add(id.getAsString());
                result.arenaBlocks = ids;
            });
            read(json, "arenaTint", value -> result.arenaTint = value.getAsInt());
            read(json, "arenaTintStrength", value -> result.arenaTintStrength = value.getAsFloat());
            read(json, "arenaReflectionStrength", value -> result.arenaReflectionStrength = value.getAsFloat());
            read(json, "arenaReflectEntities", value -> result.arenaReflectEntities = bool(value));
            read(json, "arenaAllBlocks", value -> result.arenaAllBlocks = bool(value));
            read(json, "arenaPetals", value -> result.arenaPetals = bool(value));
            read(json, "arenaPetalDensity", value -> result.arenaPetalDensity = value.getAsFloat());
            if (!result.arenaPetals) { result.arenaPetalDensity = 0f; result.arenaPetals = true; }
            read(json, "arenaMotion", value -> result.arenaMotion = value.getAsFloat());
            read(json, "arenaReflectionQuality", value -> {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Expected reflection quality");
                int quality = value.getAsInt();
                if (value.getAsDouble() != quality) throw new IllegalArgumentException("Expected whole reflection quality");
                result.arenaReflectionQuality = quality;
            });
            read(json, "arenaStyle", value -> result.arenaStyle = dev.felle.visuals.pvp.ArenaStyle.parse(value.getAsString()));
            read(json, "neutralRainSplashes", value -> result.neutralRainSplashes = bool(value));
            read(json, "rainSplashes", value -> result.rainSplashes = bool(value));
            read(json, "rainOnEntities", value -> result.rainOnEntities = bool(value));
            read(json, "rainTint", value -> result.rainTint = value.getAsFloat());
            read(json, "rainStreakOpacity", value -> result.rainStreakOpacity = value.getAsFloat());
            read(json, "wetReflections", value -> result.wetReflections = bool(value));
            read(json, "collectionAura", value -> result.collectionAura = value.getAsString());
            read(json, "auraEnabled", value -> result.auraEnabled = bool(value));
            read(json, "auraFlames", value -> result.auraFlames = bool(value));
            read(json, "auraLightning", value -> result.auraLightning = bool(value));
            read(json, "auraPulse", value -> result.auraPulse = bool(value));
            read(json, "auraEmbers", value -> result.auraEmbers = bool(value));
            read(json, "auraOrbit", value -> result.auraOrbit = bool(value));
            read(json, "auraGround", value -> result.auraGround = bool(value));
            read(json, "rainDropLength", value -> result.rainDropLength = value.getAsFloat());
            read(json, "wetReflectionStrength", value -> result.wetReflectionStrength = value.getAsFloat());
            read(json, "auraSize", value -> result.auraSize = value.getAsFloat());
            read(json, "auraIntensity", value -> result.auraIntensity = value.getAsFloat());
            read(json, "auraColor", value -> result.auraColor = value.getAsInt());
            read(json, "auraColor2", value -> result.auraColor2 = value.getAsInt());
            read(json, "rainStreakWidth", value -> result.rainStreakWidth = value.getAsFloat());
            read(json, "ironArena", value -> result.ironArena = bool(value));
            read(json, "arenaRipples", value -> result.arenaRipples = bool(value));
            read(json, "arenaFog", value -> result.arenaFog = value.getAsFloat());
            read(json, "surfaceMemory", value -> result.surfaceMemory = bool(value));
            read(json, "puddles", value -> result.puddles = bool(value));
            read(json, "footprints", value -> result.footprints = bool(value));
            read(json, "scorchMarks", value -> result.scorchMarks = bool(value));
            read(json, "surfaceDuration", value -> result.surfaceDuration = value.getAsFloat());
            read(json, "puddleCoverage", value -> result.puddleCoverage = value.getAsFloat());
            read(json, "puddleReflection", value -> result.puddleReflection = value.getAsFloat());
            read(json, "puddleRoughness", value -> result.puddleRoughness = value.getAsFloat());
            read(json, "puddleRipples", value -> result.puddleRipples = value.getAsFloat());
            read(json, "surfaceFillSpeed", value -> result.surfaceFillSpeed = value.getAsFloat());
            read(json, "surfaceDrySpeed", value -> result.surfaceDrySpeed = value.getAsFloat());
            read(json, "rainSplashAmount", value -> result.rainSplashAmount = value.getAsFloat());
            read(json, "stormCloudDepth", value -> result.stormCloudDepth = value.getAsFloat());
            read(json, "wingsEnabled", value -> result.wingsEnabled = bool(value));
            read(json, "bandanaEnabled", value -> result.bandanaEnabled = bool(value));
            read(json, "wingsColor", value -> result.wingsColor = value.getAsInt());
            read(json, "bandanaColor", value -> result.bandanaColor = value.getAsInt());
            read(json, "wingsPattern", value -> result.wingsPattern = value.getAsString());
            read(json, "bandanaPattern", value -> result.bandanaPattern = value.getAsString());
            read(json, "wingsAura", value -> result.wingsAura = bool(value));
            read(json, "hideWings", value -> result.hideWings = bool(value));
            read(json, "hideHeadbands", value -> result.hideHeadbands = bool(value));
            read(json, "hideHats", value -> result.hideHats = bool(value));
            read(json, "hideAuras", value -> result.hideAuras = bool(value));
            read(json, "hideCapes", value -> result.hideCapes = bool(value));
            read(json, "viewerHideAllCosmetics", value -> result.viewerHideAllCosmetics = bool(value));
            read(json, "viewerHideAllCapes", value -> result.viewerHideAllCapes = bool(value));
            read(json, "viewerHideOwnCape", value -> result.viewerHideOwnCape = bool(value));
            read(json, "viewerHideAllWings", value -> result.viewerHideAllWings = bool(value));
            read(json, "viewerHideAllHats", value -> result.viewerHideAllHats = bool(value));
            read(json, "viewerHideAllHeadbands", value -> result.viewerHideAllHeadbands = bool(value));
            read(json, "viewerHideAllAuras", value -> result.viewerHideAllAuras = bool(value));
            read(json, "hideMojangCapes", value -> result.hideMojangCapes = bool(value));
            read(json, "enableImperfection", value -> result.enableImperfection = bool(value));
            read(json, "bandanaAura", value -> result.bandanaAura = bool(value));
            read(json, "capeEnabled", value -> result.capeEnabled = bool(value));
            read(json, "capeElytra", value -> result.capeElytra = bool(value));
            read(json, "capeAnimate", value -> result.capeAnimate = bool(value));
            read(json, "clothCape", value -> result.clothCape = bool(value));
            read(json, "clothSway", value -> result.clothSway = value.getAsFloat());
            read(json, "clothWeight", value -> result.clothWeight = value.getAsFloat());
            read(json, "clothStiffness", value -> result.clothStiffness = value.getAsFloat());
            read(json, "clothDamping", value -> result.clothDamping = value.getAsFloat());
            read(json, "clothTurnResponse", value -> result.clothTurnResponse = value.getAsFloat());
            read(json, "clothMovementResponse", value -> result.clothMovementResponse = value.getAsFloat());
            read(json, "clothWindResponse", value -> result.clothWindResponse = value.getAsFloat());
            read(json, "ambience", value -> result.ambience = bool(value));
            read(json, "ambienceDeepDark", value -> result.ambienceDeepDark = bool(value));
            read(json, "ambiencePaleGarden", value -> result.ambiencePaleGarden = bool(value));
            read(json, "ambienceCaves", value -> result.ambienceCaves = bool(value));
            read(json, "ambienceMist", value -> result.ambienceMist = bool(value));
            read(json, "ambienceSounds", value -> result.ambienceSounds = bool(value));
            read(json, "coloredLights", value -> result.coloredLights = bool(value));
            read(json, "coloredLightGlow", value -> result.coloredLightGlow = bool(value));
            read(json, "ambienceIntensity", value -> result.ambienceIntensity = value.getAsFloat());
            read(json, "ambienceNether", value -> result.ambienceNether = bool(value));
            read(json, "ambienceEnd", value -> result.ambienceEnd = bool(value));
            read(json, "ambienceHeat", value -> result.ambienceHeat = bool(value));
            read(json, "ambienceDayNight", value -> result.ambienceDayNight = bool(value));
            read(json, "ambienceUnderwater", value -> result.ambienceUnderwater = bool(value));
            read(json, "ambienceSurface", value -> result.ambienceSurface = bool(value));
            read(json, "ambienceAurora", value -> result.ambienceAurora = bool(value));
            read(json, "ambienceGrade", value -> result.ambienceGrade = value.getAsFloat());
            read(json, "underwaterWobble", value -> result.underwaterWobble = value.getAsFloat());
            read(json, "cloudCache", value -> result.cloudCache = bool(value));
            read(json, "dynamicLightRate", value -> result.dynamicLightRate = value.getAsFloat());
            read(json, "cloudRefreshRate", value -> result.cloudRefreshRate = value.getAsFloat());
            read(json, "coloredLightStrength", value -> result.coloredLightStrength = value.getAsFloat());
            read(json, "starDensity", value -> result.starDensity = value.getAsFloat());
            read(json, "starBrightness", value -> result.starBrightness = value.getAsFloat());
            read(json, "starColor", value -> result.starColor = value.getAsFloat());
            read(json, "starTwinkle", value -> result.starTwinkle = value.getAsFloat());
            read(json, "meteorFrequency", value -> result.meteorFrequency = value.getAsFloat());
            read(json, "meteorLength", value -> result.meteorLength = value.getAsFloat());
            read(json, "meteorSpeed", value -> result.meteorSpeed = value.getAsFloat());
            read(json, "meteorColor", value -> result.meteorColor = value.getAsFloat());
            read(json, "dynamicLights", value -> result.dynamicLights = bool(value));
            read(json, "bloom", value -> result.bloom = bool(value));
            read(json, "bloomStrength", value -> result.bloomStrength = value.getAsFloat());
            read(json, "dynamicLightsItems", value -> result.dynamicLightsItems = bool(value));
            read(json, "dynamicLightsEntities", value -> result.dynamicLightsEntities = bool(value));
            read(json, "capeName", value -> result.capeName = value.getAsString());
            read(json, "capeTheme", value -> result.capeTheme = value.getAsString());
            read(json, "capeThemeChoice", value -> result.capeThemeChoice = value.getAsString());
            read(json, "capeColor", value -> result.capeColor = value.getAsInt());
            // A file without the marker was saved with the old default colours.
            result.cosmeticDefaultsVersion = 0;
            read(json, "cosmeticDefaultsVersion", value -> result.cosmeticDefaultsVersion = value.getAsInt());
            read(json, "wardrobeStyles", value -> {
                for (var entry : value.getAsJsonObject().entrySet()) {
                    if (entry.getKey().length() > 64 || result.wardrobeStyles.size() >= 64) break;
                    if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsString().length() <= 48)
                        result.wardrobeStyles.put(entry.getKey(), entry.getValue().getAsString());
                }
            });
            read(json, "cosmeticColors", value -> {
                if (!value.isJsonObject()) throw new IllegalArgumentException("Expected cosmetic colours");
                value.getAsJsonObject().entrySet().forEach(entry -> {
                    JsonElement rgb = entry.getValue();
                    if (rgb.isJsonPrimitive() && rgb.getAsJsonPrimitive().isNumber()) {
                        try { result.cosmeticColors.put(entry.getKey(), rgb.getAsBigDecimal().intValueExact() & 0xFFFFFF); }
                        catch (ArithmeticException | NumberFormatException ignored) { /* Recover each colour independently. */ }
                    }
                });
            });
            result.normalize();
        } catch (IOException | RuntimeException error) {
            LOGGER.warning("Could not read sky settings (" + error.getClass().getSimpleName() + "). Using defaults.");
            return new SkySettings();
        }
        return result;
    }

    private static int resolutionScale(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Expected a sky resolution multiplier");
        int result = value.getAsInt();
        if (value.getAsDouble() != result || (result != 0 && result != 1 && result != 2 && result != 4))
            throw new IllegalArgumentException("Expected 0, 1, 2 or 4");
        return result;
    }

    private static boolean bool(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("Expected boolean");
        return value.getAsBoolean();
    }

    private static void read(JsonObject json, String key, java.util.function.Consumer<JsonElement> setter) {
        if (!json.has(key)) return;
        try { setter.accept(json.get(key)); }
        catch (RuntimeException error) { LOGGER.warning("Invalid FellesVisuals setting '" + key + "'; using default"); }
    }

    /** Stage a preset without touching the live settings or their mutable collections. */
    SkySettings copyForPreset() {
        return GSON.fromJson(GSON.toJsonTree(this), SkySettings.class);
    }

    void saveChecked(Path file) throws IOException {
        normalize();
        SettingsFiles.write(file, GSON.toJson(this) + System.lineSeparator());
    }

    public void save(Path file) {
        try {
            saveChecked(file);
        } catch (IOException error) {
            LOGGER.log(Level.WARNING, "Could not save FellesVisuals settings: " + file, error);
        }
    }
}

