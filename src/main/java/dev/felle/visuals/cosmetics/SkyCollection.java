package dev.felle.visuals.cosmetics;

import dev.felle.visuals.SkyArt;
import dev.felle.visuals.SkySettings;
import java.util.function.BooleanSupplier;

/** Test pieces are local to the authenticated owner. No settings flag grants access. */
public final class SkyCollection {
    private static volatile BooleanSupplier owner = () -> false;
    private SkyCollection() {}
    public static void registerOwner(BooleanSupplier check) { owner = check; }
    public static boolean allowed() { return owner.getAsBoolean(); }
    public static boolean privateStyle(String name) {
        CosmeticStyle style=CosmeticStyle.of(name);
        return style.celestial() || style.id >= 52 && style.id <= 56;
    }
    public static boolean piece(String name) { return CosmeticStyle.of(name).celestial(); }
    enum Cut { Lotus, Spires, Arch, Halo }
    enum Aura { Lanterns, Comets, Moons, Orrery, Snowfall, Wildfire, Tempest, Constellation }
    record Design(SkyArt sky, Cut cut, Aura aura, int light, int shade, int trim) {}
    private static final String[] LABELS = {
        "Ringed World · Emerald", "Cosmic Vortex · Azure", "Eclipse · Cyan violet", "Singularity · Solar",
        "Ringed World · Frost", "Inferno · Firestorm with eye", "Inferno · Firestorm", "Cosmic Vortex · Prismatic",
        "Eclipse · Solar", null, "Cosmic Vortex · Violet", "Cosmic Vortex · Amethyst",
        "Cosmic Vortex · Golden rift", "Ringed World · Ember", "Ringed World · Turquoise", "Ringed World · Golden",
        "Eclipse · Crimson", "Eclipse · Violet", "Singularity · Nebula", "Singularity · Crimson",
        "Inferno · Brimstone with eye"
    };
    private static final Design[] DESIGNS = {
        new Design(SkyArt.EMERALD, Cut.Lotus, Aura.Lanterns, 0x48ffa2, 0x1f9f92, 0xffe59e),
        new Design(SkyArt.AZURE, Cut.Arch, Aura.Comets, 0x28ccff, 0x405eff, 0xb8faff),
        new Design(SkyArt.CYAN, Cut.Halo, Aura.Moons, 0x73eaff, 0xaa6cff, 0xf0e6ff),
        new Design(SkyArt.GOLDEN_HOLE, Cut.Halo, Aura.Orrery, 0xffb95b, 0x7978ff, 0xfff1be),
        new Design(SkyArt.FROST, Cut.Spires, Aura.Snowfall, 0x93f7ff, 0x6186ff, 0xf6feff),
        new Design(SkyArt.INFERNO, Cut.Spires, Aura.Wildfire, 0xff6a11, 0xff192f, 0xffee83),
        new Design(SkyArt.STORM, Cut.Spires, Aura.Tempest, 0xff3620, 0xa42245, 0xffc266),
        new Design(SkyArt.PRISM, Cut.Lotus, Aura.Lanterns, 0x64fff6, 0xef6dff, 0xfff3aa),
        new Design(SkyArt.SOLAR, Cut.Arch, Aura.Orrery, 0xffad34, 0xff6740, 0xfff9da),
        null, // retired slot 40
        new Design(SkyArt.SPIRAL, Cut.Halo, Aura.Moons, 0xc482ff, 0x6636ff, 0xf6caff),
        new Design(SkyArt.RIFT, Cut.Spires, Aura.Tempest, 0xdf60ff, 0x6843de, 0xffc6ff),
        new Design(SkyArt.FLARE, Cut.Spires, Aura.Constellation, 0xffca59, 0xff883b, 0xfffbd6),
        new Design(SkyArt.EMBER, Cut.Spires, Aura.Wildfire, 0xff8b34, 0xb2223b, 0xffd694),
        new Design(SkyArt.TURQUOISE, Cut.Arch, Aura.Lanterns, 0x5ffff4, 0x229baf, 0xc6ffe5),
        new Design(SkyArt.GOLD, Cut.Arch, Aura.Constellation, 0xfadc78, 0x419e9e, 0xfffce3),
        new Design(SkyArt.CRIMSON, Cut.Spires, Aura.Tempest, 0xff3627, 0x96154b, 0xffa14f),
        new Design(SkyArt.VIOLET, Cut.Lotus, Aura.Moons, 0xc690ff, 0x766ccb, 0xf9edff),
        new Design(SkyArt.BLUE_HOLE, Cut.Halo, Aura.Comets, 0x42eeff, 0x8c5afa, 0xbaf6ff),
        new Design(SkyArt.RED_HOLE, Cut.Halo, Aura.Orrery, 0xff5141, 0x712d95, 0xffd690),
        new Design(SkyArt.BRIMSTONE, Cut.Spires, Aura.Wildfire, 0xff294e, 0xa00b67, 0xffa358),
    };
    static {
        for (int i = 0; i < LABELS.length; i++) if (DESIGNS[i] != null) LABELS[i] += "  ·  " + DESIGNS[i].aura + " aura";
    }
    static Design design(CosmeticStyle style) { return DESIGNS[style.id - 31]; }

    public static String hint(String name) {
        return LABELS[CosmeticStyle.of(name).id - 31];
    }

    public static String auraName(CosmeticStyle style) {
        return CosmeticStyle.label(style) + " · " + design(style).aura;
    }

    public static String match(SkySettings s) {
        if (!allowed() || !SkyArt.supports(s.style)) return "";
        SkyArt sky = SkyArt.forSky(s.style, s.palette(s.style), s.infernoVortex);
        if (sky != null) for (CosmeticStyle style : STYLES) {
            if (style.celestial() && design(style).sky == sky) return style.name();
        }
        return "";
    }
    private static final CosmeticStyle[] STYLES = CosmeticStyle.values();
}
