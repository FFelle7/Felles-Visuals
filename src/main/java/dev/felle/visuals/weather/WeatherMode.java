package dev.felle.visuals.weather;

/** Client-side weather override. Only the local view changes; the server's weather is untouched. */
public enum WeatherMode {
    WORLD("World", "Follow the server's weather"),
    CLEAR("Clear", "Always clear skies"),
    RAIN("Rain", "Always raining (snow in cold biomes)"),
    SNOW("Snow", "Always snowing, everywhere it can rain"),
    THUNDER("Thunderstorm", "Always a storm, with lightning and thunder"),
    BLIZZARD("Blizzard", "Heavy snow in a gale: harder wind and the distance lost in a cold white haze");

    public final String label, description;

    WeatherMode(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public float rain() { return this == CLEAR || this == WORLD ? 0f : 1f; }
    public float thunder() { return this == THUNDER ? 1f : 0f; }
    /** Rain turns into snow in this mode, wherever it would have rained. */
    public boolean snowy() { return this == SNOW || this == BLIZZARD; }
    public WeatherMode next() { return values()[(ordinal() + 1) % values().length]; }

    /** Reads a saved mode: the retired Flurry becomes plain snow, anything unknown follows the world. */
    public static WeatherMode parse(String name) {
        if (name == null) return WORLD;
        if (name.equals("FLURRIES")) return SNOW;
        for (WeatherMode mode : values()) if (mode.name().equals(name)) return mode;
        return WORLD;
    }
}
