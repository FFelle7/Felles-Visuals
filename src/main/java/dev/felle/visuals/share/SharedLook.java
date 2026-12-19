package dev.felle.visuals.share;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.motion.MotionBlur;
import dev.felle.visuals.stretch.Stretch;
import dev.felle.visuals.uilab.GlassUi;
import dev.felle.visuals.uilab.UiSettings;
import dev.felle.visuals.uilab.hud.HudProfile;
import dev.felle.visuals.uilab.hud.HudRuntime;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Locale;

/**
 * A module whose look can be shared in chat: what it captures, what it is called, and how a received copy is put on.
 * Only the fields listed here travel; quality and performance settings (resolution, caches, shadow quality) stay
 * each player's own, since they depend on the computer.
 */
public enum SharedLook {
    MOTION("mb", "Motion Blur"),
    SKY("sky", "Sky & Atmosphere"),
    WEATHER("weather", "Clouds & Weather"),
    GROUND("ground", "Custom Ground"),
    STRETCH("stretch", "Stretch Resolution"),
    INTERFACE("ui", "Interface"),
    HUD("hud", "HUD layout");

    private static final Gson GSON = new Gson();
    private static final List<String> SKY_FIELDS = List.of("enabled", "style", "brightness", "animationSpeed", "showMoon", "fixedTime", "skyHour",
        "auroraColor", "starDensity", "starBrightness", "starColor", "starTwinkle", "meteorFrequency", "meteorLength", "meteorSpeed", "meteorColor",
        "nebulaHue", "nebulaSaturation", "causticsHue", "causticsSaturation", "lightningHue", "lightningSaturation",
        "skyPalettes", "eclipseRing", "infernoVortex");
    private static final List<String> WEATHER_FIELDS = List.of("weather", "cloudsEnabled", "spaceClouds", "cloudCoverage", "stormCloudDepth",
        "premiumPrecipitation", "neutralRainSplashes", "rainSplashes", "rainOnEntities", "rainTint", "rainStreakOpacity", "rainStreakWidth",
        "rainDropLength", "rainAmount", "rainDistance", "rainClearRadius", "rainDenserFar", "rainSplashAmount", "wetReflections", "wetReflectionStrength",
        "weatherMist", "mistDistance", "mistSky", "windSound", "thunderFrequency", "thunderVolume", "thunderFlash", "rainBands", "snowDrift",
        "surfaceMemory", "puddles", "footprints", "scorchMarks", "surfaceDuration", "puddleCoverage", "puddleReflection", "puddleRoughness",
        "puddleRipples", "surfaceFillSpeed", "surfaceDrySpeed");
    private static final List<String> GROUND_FIELDS = List.of("ironArena", "arenaStyle", "arenaBlock", "arenaBlocks", "arenaAllBlocks", "arenaFog",
        "arenaRipples", "arenaTint", "arenaTintStrength", "arenaReflectionStrength", "arenaReflectEntities", "arenaPetals", "arenaPetalDensity", "arenaMotion");

    public final String id, title;

    SharedLook(String id, String title) {
        this.id = id;
        this.title = title;
    }

    public static SharedLook byId(String id) {
        for (SharedLook look : values()) if (look.id.equals(id)) return look;
        return null;
    }

    /** The name shown in chat: the preset or style in use. */
    public String currentName() {
        SkySettings s = FellesVisualsClient.settings();
        return switch (this) {
            case MOTION -> MotionBlur.CONFIG.preset;
            case SKY -> s.style.label;
            case WEATHER -> s.weather.label;
            case GROUND -> s.arenaStyle.label;
            case STRETCH -> Stretch.preset() != null ? Stretch.preset().name() : Stretch.width() + "x" + Stretch.nativeHeight();
            case INTERFACE -> UiSettings.TEMPLATE_NAMES[Math.clamp(GlassUi.settings().activeTemplate, 0, UiSettings.TEMPLATE_NAMES.length - 1)];
            case HUD -> HudRuntime.profile().widgets.size() + " widgets";
        };
    }

    public JsonObject capture() {
        SkySettings s = FellesVisualsClient.settings();
        return switch (this) {
            case MOTION -> {
                JsonObject all = GSON.toJsonTree(MotionBlur.CONFIG).getAsJsonObject();
                all.remove("enabled");
                yield all;
            }
            case SKY -> fields(s, SKY_FIELDS);
            case WEATHER -> fields(s, WEATHER_FIELDS);
            case GROUND -> fields(s, GROUND_FIELDS);
            case STRETCH -> {
                JsonObject out = new JsonObject();
                out.addProperty("enabled", Stretch.CONFIG.enabled);
                // Screens differ, so the shape travels, not the pixels.
                out.addProperty("aspect", Stretch.width() / (float) Math.max(1, Stretch.nativeHeight()));
                yield out;
            }
            case INTERFACE -> GlassUi.settings().shared();
            case HUD -> GSON.toJsonTree(HudRuntime.profile()).getAsJsonObject();
        };
    }

    /** Puts a received look on and saves it. Throws when the data is unusable; nothing is changed then. */
    public void apply(JsonObject data) {
        SkySettings s = FellesVisualsClient.settings();
        switch (this) {
            case MOTION -> {
                MotionBlur.Config received = GSON.fromJson(data, MotionBlur.Config.class);
                if (received == null) throw new IllegalArgumentException("empty");
                received.normalize();
                MotionBlur.adopt(received);
                MotionBlur.CONFIG.enabled = true;
                MotionBlur.save();
            }
            case SKY -> { setFields(s, SKY_FIELDS, data); s.normalize(); FellesVisualsClient.saveSettings(); }
            case WEATHER -> { setFields(s, WEATHER_FIELDS, data); s.normalize(); FellesVisualsClient.saveSettings(); }
            case GROUND -> { setFields(s, GROUND_FIELDS, data); s.normalize(); FellesVisualsClient.saveSettings(); }
            case STRETCH -> {
                float aspect = data.get("aspect").getAsFloat();
                if (!Float.isFinite(aspect) || aspect <= 0.2f || aspect > 5f) throw new IllegalArgumentException("aspect " + aspect);
                Stretch.refreshNative();
                Stretch.CONFIG.width = Math.clamp(Math.round(Stretch.nativeHeight() * aspect), Stretch.minWidth(), Stretch.nativeWidth());
                Stretch.CONFIG.enabled = !data.has("enabled") || data.get("enabled").getAsBoolean();
                Stretch.save();
            }
            case INTERFACE -> { GlassUi.settings().adoptShared(data); GlassUi.save(); }
            case HUD -> {
                HudProfile profile = HudProfile.fromJson(data.toString());
                if (profile == null) throw new IllegalArgumentException("not a HUD");
                HudRuntime.use(profile);
            }
        }
    }

    private static JsonObject fields(Object target, List<String> names) {
        JsonObject out = new JsonObject();
        for (String name : names) {
            try {
                Field field = target.getClass().getField(name);
                out.add(name, GSON.toJsonTree(field.get(target), field.getGenericType()));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Unknown setting " + name, e);
            }
        }
        return out;
    }

    /** Only the listed fields are ever written; anything else a message carries is ignored. */
    private static void setFields(Object target, List<String> names, JsonObject data) {
        // Read everything first, so a malformed value changes nothing.
        java.util.Map<Field, Object> values = new java.util.LinkedHashMap<>();
        for (String name : names) {
            JsonElement value = data.get(name);
            if (value == null || value.isJsonNull()) continue;
            try {
                Field field = target.getClass().getField(name);
                Object parsed = GSON.fromJson(value, field.getGenericType());
                if (parsed != null) values.put(field, parsed);
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw new IllegalArgumentException("Bad value for " + name.toLowerCase(Locale.ROOT), e);
            }
        }
        values.forEach((field, value) -> {
            try { field.set(target, value); }
            catch (IllegalAccessException e) { throw new IllegalStateException(e); }
        });
    }
}
