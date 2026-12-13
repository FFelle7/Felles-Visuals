package dev.felle.visuals;

/**
 * Modules taken out of the hub: Kill Lab and hit impacts, Portals, Trim Glow, Lights, World Themes, Ambience,
 * Color Correction and HDR Tuning. Their pages are not listed, so they are switched off on every
 * start; a config saved while they were on can't leave one running with no way to turn it off.
 */
final class RetiredModules {
    private RetiredModules() {}

    /** Sky settings flags; run as soon as the settings are loaded. */
    static void switchOff(SkySettings s) {
        s.ambience = false;
        s.coloredLights = false;
        s.coloredLightGlow = false;
        s.dynamicLights = false;
        s.bloom = false;
    }

    /** Features with their own config files; run once the game has started. */
    static void switchOffOthers() {
        dev.felle.visuals.killlab.KillLab.settings().enabled = false;
        dev.felle.visuals.killlab.HitImpacts.settings().enabled = false;
        var portals = dev.felle.visuals.portal.Portals.settings();
        portals.netherEnabled = false;
        portals.endEnabled = false;
        portals.loadingScreen = false;
        portals.arrival = false;
        portals.entry = dev.felle.visuals.portal.PortalSettings.Entry.VANILLA;
        dev.felle.visuals.trim.TrimGlow.CONFIG.enabled = false;
        // Taking a theme off hands back the sky and colour settings it had replaced.
        dev.felle.visuals.theme.AtmosphereThemes.select(dev.felle.visuals.theme.AtmosphereThemes.Theme.OFF);
        // After the theme hand-back, which can turn the colour grade on again.
        dev.felle.visuals.worldcolor.WorldColors.CONFIG.enabled = false;
        dev.felle.visuals.hdr.HdrSettings.CONFIG.enabled = false;
    }
}
