package dev.felle.visuals;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * A rung of the graphics ladder for FellesVisuals: sky, shadows, reflections, weather and lighting. Low takes the heavy
 * effects out; Ultra has everything on at its best. Values are the text the settings parse, keyed by setting name.
 * FellesOptimizations has the same four rungs for Minecraft's and Sodium's own options.
 */
public enum GraphicsTier {
    LOW("Low"), MEDIUM("Medium"), HIGH("High"), ULTRA("Ultra");

    public final String label;

    GraphicsTier(String label) { this.label = label; }

    public static GraphicsTier fromName(String name) {
        if (name == null) return null;
        for (GraphicsTier tier : values()) if (tier.label.equalsIgnoreCase(name.strip())) return tier;
        return null;
    }

    public Map<String, String> settings() {
        Map<String, String> out = new LinkedHashMap<>();
        for (String[] row : TABLE) out.put(row[0], row[1 + ordinal()]);
        return out;
    }

    public String lower() { return name().toLowerCase(Locale.ROOT); }

    //                        setting                     LOW        MEDIUM     HIGH       ULTRA
    private static final String[][] TABLE = {
        {"enabled",               "false",   "true",    "true",    "true"},
        {"quality",               "BALANCED", "BALANCED", "HIGH",  "ULTRA"},
        {"cloudsEnabled",         "false",   "true",    "true",    "true"},
        {"cloudCache",            "true",    "true",    "true",    "true"},
        {"cloudRefreshRate",      "8",       "10",      "15",      "30"},
        {"betterShadows",         "false",   "true",    "true",    "true"},
        {"shadowQuality",         "FAST",    "FAST",    "BALANCED", "HIGH"},
        {"wetReflections",        "false",   "false",   "true",    "true"},
        {"surfaceMemory",         "false",   "true",    "true",    "true"},
        {"puddles",               "false",   "false",   "true",    "true"},
        {"footprints",            "false",   "false",   "true",    "true"},
        {"scorchMarks",           "false",   "false",   "true",    "true"},
        {"premiumPrecipitation",  "false",   "true",    "true",    "true"},
        {"rainSplashes",          "false",   "false",   "true",    "true"},
        {"rainOnEntities",        "false",   "false",   "true",    "true"},
        {"ambience",              "false",   "true",    "true",    "true"},
        {"coloredLights",         "false",   "true",    "true",    "true"},
        {"coloredLightGlow",      "false",   "false",   "true",    "true"},
        {"dynamicLights",         "false",   "false",   "true",    "true"},
        {"arenaReflectEntities",  "false",   "false",   "true",    "true"},
        {"arenaReflectionQuality", "1",      "1",       "2",       "3"},
    };
}
