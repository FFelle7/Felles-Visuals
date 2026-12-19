package dev.felle.visuals.cosmetics;

import dev.felle.visuals.SkyPalette;
import dev.felle.visuals.SkySettings;
import java.util.List;

/**
 * The back slot's shields and sheathed weapons, worn on the torso and purely cosmetic. One entry is one silhouette;
 * a weapon's colour variety comes from its two colours (metal and glow), the sky presets, or "Match sky".
 * Names are saved in settings and synced, so they never change.
 */
public enum BackGear {
    //                  slot, label,                      metal,    glow
    /** A textured, lit shield with fixed materials: its two colours are unused. */
    VANGUARD_SHIELD(CosmeticCategory.SHIELD, "Vanguard Shield", 0x7C828A, 0x60FF96),
    VORTEX_GREATSWORD(CosmeticCategory.BACK_WEAPON, "Vortex Greatsword", 0x2C4460, 0x35C8FF),
    CELESTIAL_KATANA(CosmeticCategory.BACK_WEAPON, "Celestial Katana", 0x221E34, 0xC9A8FF),
    CRYSTAL_CLAYMORE(CosmeticCategory.BACK_WEAPON, "Crystalline Claymore", 0x5A84BC, 0x9FEAFF);

    /** The presets offered in a piece's popup, one click for both colours. */
    public static final List<SkyPalette> PRESETS = List.of(SkyPalette.RING_EMBER, SkyPalette.RING_EMERALD,
        SkyPalette.RING_GOLDEN, SkyPalette.RING_TURQUOISE, SkyPalette.RING_FROST, SkyPalette.VORTEX_AZURE,
        SkyPalette.ECLIPSE_VIOLET, SkyPalette.ECLIPSE_CRIMSON, SkyPalette.ECLIPSE_SILVER);

    public final CosmeticCategory slot;
    public final String label;
    /** Default colours: the metal of the body or hilt, and the light of its edges and core. */
    public final int metal, glow;

    BackGear(CosmeticCategory slot, String label, int metal, int glow) {
        this.slot = slot;
        this.label = label;
        this.metal = metal;
        this.glow = glow;
    }

    /** The named piece if it belongs to {@code slot}, else that slot's first. */
    public static BackGear of(String name, CosmeticCategory slot) {
        BackGear first = null;
        for (BackGear gear : values()) {
            if (gear.slot != slot) continue;
            if (gear.name().equals(name)) return gear;
            if (first == null) first = gear;
        }
        if (first == null) throw new IllegalArgumentException("Not a back slot: " + slot);
        return first;
    }

    public static boolean exists(String name) {
        for (BackGear gear : values()) if (gear.name().equals(name)) return true;
        return false;
    }

    private String key(boolean glowing) { return name() + (glowing ? ":A" : ":P"); }

    /** The colour chosen for this piece, ignoring "Match sky". */
    public int chosenColor(SkySettings s, boolean glowing) {
        Integer chosen = s.gearColors == null ? null : s.gearColors.get(key(glowing));
        return chosen != null ? chosen & 0xFFFFFF : glowing ? glow : metal;
    }

    /** The colour this piece is drawn in. */
    public int color(SkySettings s, boolean glowing) {
        int[] sky = s.weaponMatchSky && slot == CosmeticCategory.BACK_WEAPON ? SkyPalette.matchColors(s) : null;
        return sky != null ? sky[glowing ? 1 : 0] : chosenColor(s, glowing);
    }

    public void setColor(SkySettings s, boolean glowing, int rgb) {
        if (s.gearColors == null) s.gearColors = new java.util.LinkedHashMap<>();
        s.gearColors.put(key(glowing), rgb & 0xFFFFFF);
        // A hand-picked colour takes over from the sky's.
        s.weaponMatchSky = false;
    }

    /** Both colours from a sky preset: a body shaded from its darker tones and the preset's light. */
    public void wearPreset(SkySettings s, SkyPalette preset) {
        setColor(s, false, SkyPalette.mix(preset.deep, preset.accent, 0.55f));
        setColor(s, true, preset.glow);
    }
}
