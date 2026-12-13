package dev.felle.visuals.menu;

import dev.felle.visuals.SkyStyle;

/**
 * Main-menu scenes: the mod's own sky shaders, live, each with a time of day and effect that suit it. DEFAULT is
 * Minecraft's own spinning panorama, with no sky and no particles.
 */
public enum MenuTheme {
    DEFAULT("Default", "Minecraft's own spinning panorama", 0xFFFFFF, null, MenuTime.DAY, MenuEffect.NONE),
    NEBULA("Nebula", "Violet star clouds and shooting stars", 0xB48CFF, SkyStyle.NEBULA, MenuTime.NIGHT, MenuEffect.STARS),
    ECLIPSE("Eclipse", "A total eclipse with a silver corona", 0xC9D4E8, SkyStyle.ECLIPSE, MenuTime.NIGHT, MenuEffect.MOTES),
    SINGULARITY("Singularity", "A black hole bending the stars around it", 0xFFB060, SkyStyle.SINGULARITY, MenuTime.NIGHT, MenuEffect.STARS),
    SAKURA("Sakura", "Pink horizons and drifting cherry blossoms", 0xFF9EC4, SkyStyle.SAKURA, MenuTime.AFTERNOON, MenuEffect.PETALS);

    public final String label;
    public final String description;
    public final int accent;
    public final SkyStyle sky;
    public final MenuTime time;
    public final MenuEffect effect;

    MenuTheme(String label, String description, int accent, SkyStyle sky, MenuTime time, MenuEffect effect) {
        this.label = label;
        this.description = description;
        this.accent = accent;
        this.sky = sky;
        this.time = time;
        this.effect = effect;
    }

    /** Minecraft's own panorama rather than one of the mod's skies. */
    public boolean panorama() { return sky == null; }

    public MenuTheme next() { return values()[(ordinal() + 1) % values().length]; }

    public MenuTheme previous() { return values()[(ordinal() + values().length - 1) % values().length]; }

    /** Time of day for the menu sky; AUTO takes the scene's own. {@code sunAngle} is radians, pi = midnight. */
    public enum MenuTime {
        AUTO("Auto", 0f), DAWN("Dawn", (float) (Math.PI * 1.54)), DAY("Day", (float) (Math.PI * 0.12)),
        AFTERNOON("Afternoon", (float) (Math.PI * 0.38)), SUNSET("Sunset", (float) (Math.PI * 0.47)), NIGHT("Night", (float) Math.PI);

        public final String label;
        public final float sunAngle;

        MenuTime(String label, float sunAngle) {
            this.label = label;
            this.sunAngle = sunAngle;
        }
    }

    /** What drifts over the sky; AUTO takes the scene's own. */
    public enum MenuEffect {
        AUTO("Auto"), SNOW("Snow"), PETALS("Petals"), STARS("Stars"), MOTES("Glow"), NONE("None");

        public final String label;

        MenuEffect(String label) { this.label = label; }
    }
}
