package dev.felle.visuals.pvp;

/** Seamless arena materials for the selected floor blocks. Saved by name: renamed styles keep an alias in {@link #parse}. */
public enum ArenaStyle {
    DARK_WATER("Dark water", null),
    /** A seamless sea of clouds under a glassy surface, coloured by the sky above it. */
    CLOUD("Cloud", "CLOUD"),
    GLASS_MIRROR("Mirror glass", "GLASS_MIRROR"),
    SAKURA_WATER("Sakura water", "SAKURA"),
    /** The floor shows only the sky, as if you stood over nothing; the blocks stay, so it hides what is beneath. */
    OPEN_SKY("Open sky", "OPEN_SKY"),
    /** Layered clear ice over a slow current: cracks, bubbles and the water shift apart by depth. */
    FROZEN_LAKE("Frozen lake", "FROZEN_LAKE"),
    /** The cloud sea with gold ornaments set into the floor: rings, a meander band and scrolling clouds. */
    GILDED_CLOUDS("Gilded clouds", "GILDED_CLOUDS"),
    /** Dark violet glass with thin gold rings spreading from under the player. */
    GOLDEN_RINGS("Golden rings", "GOLDEN_RINGS"),
    /** Glass over large translucent petals with glowing iridescent veins and small lotus flowers. */
    LOTUS("Lotus", "LOTUS"),
    /** Rolling glass dunes with glowing ridges and fine ripples. */
    DUNES("Dunes", "DUNES"),
    BOREALIS("Borealis", "BOREALIS"),
    KINTSUGI("Kintsugi", "KINTSUGI");

    public final String label;
    /** The shader define that selects this material; null for the default water path. */
    public final String define;
    ArenaStyle(String label, String define) { this.label = label; this.define = define; }

    /** The saved name, including names of styles that have since been renamed; unknown names give Dark water. */
    public static ArenaStyle parse(String name) {
        if (name == null) return DARK_WATER;
        if (name.equals("CLOUD_MIRROR")) return CLOUD;
        for (ArenaStyle style : values()) if (style.name().equals(name)) return style;
        return DARK_WATER;
    }

    /** Whether players and mobs standing on it are mirrored in it. */
    public boolean reflectsEntities() { return this != OPEN_SKY; }
}
