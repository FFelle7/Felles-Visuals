package dev.felle.visuals.cosmetics;

/** The cosmetic looks shared by wings and headband. Ids are mirrored by cosmetic_surface.fsh. */
public enum CosmeticStyle {
    SOLID(0, true),
    FIRE(1, true),
    GALAXY(2, true),
    STORM(3, true),
    DIVINE_GOLD(4, false),
    ECLIPSE(5, false),
    PRISMATIC(6, false),
    CELESTIAL_DIAMOND(7, false),
    SPECTRAL_SILVER(8, false),
    BLOODMOON(9, false),
    DARKNESS(10, false),
    /** Feathered wings; a shape of its own rather than a material for the band or cape. */
    SERAPH(11, false),
    /** Northern lights held in tall dragon wings. */
    AURORA(12, false),
    /** Cherry blossom: rounded petal wings shedding petals. */
    SAKURA(13, false),
    /** Hard-light blades of hex glass and neon; the colour picks the neon. */
    NEON(14, true),
    ROSE_QUARTZ(15, false),
    TIDEPOOL(16, false),
    THE_ABYSS(17, false),
    THORNROSE(18, false),
    BLEEDING_HEART(19, false),
    GHOST_ORCHID(20, false),
    EMBER_PETAL(21, false),
    NIGHTSHADE(22, false),
    /** Black velvet and gold thread; its set wears the bundled Black Velvet image cape. */
    BLACK_VELVET(23, false),
    /** The FClient cape from the trailer: the logo's slanted F, lit in the colour you pick. A cape only. */
    FCLIENT(24, true);

    final int id;
    final boolean recolorable;

    CosmeticStyle(int id, boolean recolorable) {
        this.id = id;
        this.recolorable = recolorable;
    }

    /** A look made only for the cape (the FClient logo cape): no wings, headband or set. */
    public boolean capeOnly() { return this == FCLIENT; }

    /** Whether this look exists for the headband and capes as well as the wings. */
    public boolean onBody() { return this != SERAPH; }

    /** Whether a themed cape of this look exists; a set with an image cape (Black Velvet) has none. */
    public boolean hasThemedCape() { return onBody() && this != SOLID && !CosmeticCatalog.retiredCapeTheme(name()) && CosmeticCatalog.setCapeFile(name()) == null; }

    /** Whether a saved style name still exists; unknown names fall back to the default look. */
    public static boolean exists(String name) {
        if (name == null) return false;
        for (CosmeticStyle style : values()) if (style.name().equals(name)) return true;
        return false;
    }

    public static CosmeticStyle of(String name) {
        if (name == null) return SOLID;
        for (CosmeticStyle style : values()) if (style.name().equals(name)) return style;
        return SOLID;
    }

    /** "Divine Gold" for DIVINE_GOLD: the name shown in menus. */
    public static String label(CosmeticStyle style) {
        if (style == FCLIENT) return "FClient";
        String name = style.name().replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        StringBuilder out = new StringBuilder();
        for (String word : name.split(" ")) out.append(out.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        return out.toString();
    }

    /**
     * The colour a recolourable style wears until one is picked: fire's orange, the galaxy's violet, the storm's
     * electric blue, neon's cyan. Negative for styles without a colour of their own.
     */
    public int signatureColor() {
        return switch (this) {
            case FIRE -> 0xFF5A1E;
            case GALAXY -> 0x8A4DFF;
            case STORM -> 0x4D9DFF;
            case NEON -> 0x19E6FF;
            case FCLIENT -> 0xA884FF;
            default -> -1;
        };
    }

    /** The colour of emitted light: the chosen hue at full brightness, so dark picks still glow. */
    public int glow(int chosen) {
        int r = (chosen >>> 16) & 255, g = (chosen >>> 8) & 255, b = chosen & 255;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        boolean grey = max < 10 || (max - min) / (float) max < 0.15f;
        // Black, grey or white picks give white light: a colourless storm or galaxy, white-hot fire.
        if (grey) return 0xFFFFFF;
        float scale = 255f / max;
        return Math.round(r * scale) << 16 | Math.round(g * scale) << 8 | Math.round(b * scale);
    }

    /** RGB handed to the surface shader: the raw colour for solid cloth, the light colour for glowing styles. */
    int surfaceTint(int chosen) {
        if (this == SOLID) return chosen & 0xFFFFFF;
        return recolorable ? glow(chosen) : 0xFFFFFF;
    }
}
