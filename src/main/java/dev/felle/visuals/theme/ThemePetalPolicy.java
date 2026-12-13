package dev.felle.visuals.theme;

/** Pure selection rules for world-wide sakura petals versus arena petals. */
public final class ThemePetalPolicy {
    private ThemePetalPolicy() {}
    public static boolean active(boolean sakuraTheme, boolean overworld, boolean arenaActive) {
        return sakuraTheme ? overworld : arenaActive;
    }
    public static boolean validFloor(boolean sakuraTheme, boolean arenaFloor) { return sakuraTheme || arenaFloor; }
}
