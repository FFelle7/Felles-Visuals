package dev.felle.visuals.cosmetics;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Shared library policy, separate from stable shader ids and from files owned by the player. */
public final class CosmeticCatalog {
    private static final Set<String> RETIRED_CAPE_STEMS = Set.of("solar eclipse", "abyssal jellyfish", "swedish flag",
            "pocket pond", "meteor dino", "wide eyed kitten", "crimson comet", "redshift",
            "lara croft", "nevermore", "pale eclipse", "runic veil", "verdant oath",
            "duskwatch", "fallen king", "dune lantern", "soul sand moon", "wisp ring");
    private static final Set<String> RETIRED_THEMES = Set.of("PORTAL_LIQUID", "PORTAL_VORTEX", "PORTAL_RIFT", "PORTAL_STARFIELD", "BLEEDING_HEART", "SAKURA", "NEON", "AURORA", "TIDEPOOL", "EMBER_PETAL");
    private static final Set<String> RETIRED_HATS = Set.of("builtin:crown", "builtin:halo", "builtin:seraph_halo");
    /** Thornrose keeps only its cape. */
    private static final Set<String> RETIRED_WINGS = Set.of("SERAPH", "THORNROSE", "SAKURA", "NEON", "AURORA", "TIDEPOOL", "EMBER_PETAL");
    private static final Set<String> RETIRED_HEADBANDS = Set.of("THORNROSE", "BLEEDING_HEART", "SAKURA", "NEON", "AURORA", "TIDEPOOL", "EMBER_PETAL");
    private static final List<String> BUNDLED_CAPES = List.of("Snow Leopard.gif",
            "Black Velvet.png", "Gilded Oath.png", "Mire Rune.png",
            "Verdant Plain.png", "Glowberry Vine.gif", "Midnight Petal.gif",
            "Night Harbour.gif", "Sakura Gate.gif",
            "Moonlit Road.png");
    /** Official Minecraft capes, most common first. The file prefix keeps them apart from capes players add themselves. */
    private static final String MOJANG_PREFIX = "Mojang - ";
    private static final List<String> MOJANG_CAPES = java.util.stream.Stream.of(
            "Migrator", "Pan", "15th Anniversary", "Common", "Vanilla", "Cherry Blossom",
            "Purple Heart", "Follower's", "Menace", "Aurora", "Copper", "Home",
            "Mojang Office", "Builder", "Founder's", "Yearn", "Zombie Horse", "MCC 15th Year",
            "Hero", "Twisted", "Minecraft Experience", "Moonlight Trail", "Snow Golem", "MineCon 2016",
            "MineCon 2015", "MineCon 2013", "Crafter", "MineCon 2012", "MineCon 2011", "Realms Mapmaker",
            "Mojang", "Mojang Studios", "Translator", "Mojira Moderator", "Mojang (Classic)", "Cobalt",
            "Scrolls", "Translator (Chinese)", "Turtle", "Valentine", "Birthday", "dB",
            "Document", "Millionth Customer", "Oxeye", "Prismarine", "Snowman", "Spade",
            "Translator (Japanese)").map(name -> MOJANG_PREFIX + name + ".png").toList();
    /** Sets whose cape is a bundled image rather than a themed cape of their own style. */
    private static final java.util.Map<String, String> SET_IMAGE_CAPES = java.util.Map.of("BLACK_VELVET", "Black Velvet.png");

    // Hidden until "Enable Imperfection" is on (Settings, Cosmetics). A full set means its tile, wings, headband and cape.
    private static final Set<String> IMPERFECT_SETS = Set.of();
    private static final Set<String> IMPERFECT_WINGS = Set.of("BLEEDING_HEART");
    private static final Set<String> IMPERFECT_HATS = Set.of("builtin:straw", "builtin:horns_silver", "builtin:horns_gold");
    private static final Set<String> IMPERFECT_CAPES = Set.of("Gilded Oath.png", "Verdant Plain.png");

    private CosmeticCatalog() {}

    public static boolean imperfectSet(String style) { return style != null && IMPERFECT_SETS.contains(style); }
    public static boolean imperfectWing(String style) { return imperfectSet(style) || style != null && IMPERFECT_WINGS.contains(style); }
    public static boolean imperfectHat(String id) { return id != null && IMPERFECT_HATS.contains(id); }
    public static boolean imperfectCapeFile(String file) { return file != null && IMPERFECT_CAPES.contains(file); }
    public static boolean mojangCapeFile(String file) { return file != null && file.startsWith(MOJANG_PREFIX); }

    /** Whether these settings keep a wing style out of sight. The choice stays saved, so the toggle restores it. */
    public static boolean concealedWing(dev.felle.visuals.SkySettings s, String style) { return !s.enableImperfection && imperfectWing(style); }
    /** Headbands and themed capes follow their set. */
    public static boolean concealedSet(dev.felle.visuals.SkySettings s, String style) { return !s.enableImperfection && imperfectSet(style); }
    public static boolean concealedHat(dev.felle.visuals.SkySettings s, String id) { return !s.enableImperfection && imperfectHat(id); }
    public static boolean concealedCapeFile(dev.felle.visuals.SkySettings s, String file) {
        return s.hideMojangCapes && mojangCapeFile(file) || !s.enableImperfection && imperfectCapeFile(file);
    }
    /** The cape these settings have selected: a themed one, or else the image file. */
    public static boolean concealedCape(dev.felle.visuals.SkySettings s) {
        return s.capeTheme.isEmpty() ? concealedCapeFile(s, s.capeName) : concealedSet(s, s.capeTheme);
    }

    /** The local image that needs a texture. Keep the saved choice intact while hidden or themed. */
    static String wornImage(dev.felle.visuals.SkySettings s) {
        if (!s.capeEnabled || s.hideCapes || !s.capeTheme.isEmpty() || s.capeName == null
                || concealedCapeFile(s, s.capeName) || retiredCapeFile(s.capeName)) return "";
        return s.capeName;
    }

    public static List<String> bundledCapes() { return BUNDLED_CAPES; }
    public static List<String> mojangCapes() { return MOJANG_CAPES; }
    public static String mojangCapeName(String file) { return file.substring(MOJANG_PREFIX.length(), file.length() - ".png".length()); }

    /** Exact old reserved names only; an explicit '(custom)' import remains independent. */
    public static boolean retiredCapeFile(String name) {
        if (name == null) return false;
        int dot = name.lastIndexOf('.');
        return dot > 0 && RETIRED_CAPE_STEMS.contains(name.substring(0, dot).toLowerCase(Locale.ROOT));
    }

    public static boolean retiredCapeTheme(String theme) { return RETIRED_THEMES.contains(theme == null ? "" : theme); }
    public static boolean retiredHat(String id) { return RETIRED_HATS.contains(id == null ? "" : id); }
    public static boolean retiredWing(String name) { return RETIRED_WINGS.contains(name == null ? "" : name); }
    public static boolean selectableWing(String name) { return !retiredWing(name) && CosmeticStyle.exists(name) && !CosmeticStyle.of(name).capeOnly(); }
    public static boolean retiredHeadband(String name) { return RETIRED_HEADBANDS.contains(name == null ? "" : name); }
    public static boolean selectableHeadband(String name) {
        return !retiredHeadband(name) && CosmeticStyle.exists(name) && CosmeticStyle.of(name).onBody() && !CosmeticStyle.of(name).capeOnly();
    }
    /** The bundled image cape a set wears, or null when the set wears its own themed cape. */
    public static String setCapeFile(String style) { return style == null ? null : SET_IMAGE_CAPES.get(style); }
}
