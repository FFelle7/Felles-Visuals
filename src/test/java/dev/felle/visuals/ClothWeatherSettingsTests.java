package dev.felle.visuals;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

/** Persistence and migration contract for the cloth/weather controls, without a running game. */
public final class ClothWeatherSettingsTests {
    private static final String[] CONTROLS = {
        "clothWeight", "clothStiffness", "clothDamping", "clothTurnResponse", "clothMovementResponse", "clothWindResponse",
        "puddleCoverage", "puddleReflection", "puddleRoughness", "puddleRipples", "surfaceFillSpeed", "surfaceDrySpeed",
        "rainSplashAmount", "stormCloudDepth"
    };

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "cloth-weather-settings-");
        Path file = directory.resolve("settings.json");
        try {
            SkySettings defaults = new SkySettings();
            for (String name : new String[]{"viewerHideAllCosmetics", "viewerHideAllCapes", "viewerHideOwnCape", "viewerHideAllWings",
                    "viewerHideAllHats", "viewerHideAllHeadbands", "viewerHideAllAuras"}) {
                Field field = SkySettings.class.getField(name);
                SkySettings viewer = new SkySettings();
                require(!field.getBoolean(viewer), "visible by default " + name);
                field.setBoolean(viewer, true);
                viewer.save(file);
                require(field.getBoolean(SkySettings.load(file)), "visibility survives restart " + name);
            }
            for (String name : CONTROLS) {
                Field field = SkySettings.class.getField(name);
                require(Float.isFinite(field.getFloat(defaults)), "finite default: " + name);
                SkySettings original = new SkySettings();
                field.setFloat(original, field.getFloat(defaults) * 0.85f);
                original.save(file);
                require(field.getFloat(SkySettings.load(file)) == field.getFloat(original), "restart persistence: " + name);
                Files.writeString(file, "{\"" + name + "\":\"NaN\",\"enabled\":false}");
                SkySettings recovered = SkySettings.load(file);
                require(field.getFloat(recovered) == field.getFloat(defaults), "invalid value fallback: " + name);
                require(!recovered.enabled, "preserve unrelated settings");
                field.setFloat(original, -1000f);
                original.normalize();
                require(field.getFloat(original) >= 0f, "lower bound: " + name);
                field.setFloat(original, Float.POSITIVE_INFINITY);
                original.normalize();
                require(field.getFloat(original) == field.getFloat(defaults), "infinite input: " + name);
            }
            Files.writeString(file, "{\"clothSway\":0.7,\"rainAmount\":0.4,\"surfaceDuration\":2}");
            SkySettings migrated = SkySettings.load(file);
            require(migrated.clothSway == 0.7f && migrated.rainAmount == 0.4f && migrated.surfaceDuration == 2f, "legacy preferences survive");
            for (String name : CONTROLS)
                require(SkySettings.class.getField(name).getFloat(migrated) == SkySettings.class.getField(name).getFloat(defaults), "legacy default: " + name);
            System.out.println("Cloth/weather settings: " + CONTROLS.length + " controls persisted, bounded and migrated");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
