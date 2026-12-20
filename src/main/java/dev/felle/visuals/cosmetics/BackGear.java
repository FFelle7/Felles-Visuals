package dev.felle.visuals.cosmetics;

/** Stable settings keys for the back slot. Vanguard remains the existing Founder reward. */
public enum BackGear {
    VANGUARD_SHIELD(CosmeticCategory.SHIELD, "Vanguard Shield", -1),
    // Preserve the five original save keys when replacing their meshes and display names.
    DAWNFIRE(CosmeticCategory.SHIELD, "Blackout", 0),
    LEVIATHAN(CosmeticCategory.SHIELD, "Northguard", 1),
    LUNARIA(CosmeticCategory.SHIELD, "Warhawk", 2),
    HOLLOW_FANG(CosmeticCategory.SHIELD, "Vanguard Mk II", 3),
    WORLDROOT(CosmeticCategory.SHIELD, "Red Keep", 4),
    VANILLA_SWORD(CosmeticCategory.BACK_WEAPON, "Diamond Sword", -1);

    private static final BackGear[] ALL = values();
    public final CosmeticCategory slot;
    public final String label;
    final int tile;

    BackGear(CosmeticCategory slot, String label, int tile) {
        this.slot = slot;
        this.label = label;
        this.tile = tile;
    }

    public boolean privatePiece() { return this != VANGUARD_SHIELD; }

    public static BackGear of(String name, CosmeticCategory slot) {
        // Migrate old weapon names to the sole vanilla item.
        if (slot == CosmeticCategory.BACK_WEAPON) return VANILLA_SWORD;
        if (slot != CosmeticCategory.SHIELD) throw new IllegalArgumentException("Not a back slot: " + slot);
        for (BackGear gear : ALL) if (gear.slot == slot && gear.name().equals(name)) return gear;
        return VANGUARD_SHIELD;
    }
}
