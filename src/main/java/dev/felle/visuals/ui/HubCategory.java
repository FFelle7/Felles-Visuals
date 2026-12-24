package dev.felle.visuals.ui;

import java.util.Locale;
import net.minecraft.resources.Identifier;

/** Module groups in the hub. New modules land in {@link #VISUALS} until they are given a group here. */
enum HubCategory {
    ALL("All", Glass.ICON_GRID),
    VISUALS("Visuals", Glass.ICON_SPARKLE),
    ENVIRONMENT("Environment", Glass.ICON_WEATHER),
    GAMEPLAY("Gameplay", Glass.ICON_PVP),
    INTERFACE("Interface", Glass.ICON_MONITOR),
    AUDIO("Audio", Glass.ICON_MUSIC);

    final String label;
    final Identifier icon;

    HubCategory(String label, Identifier icon) {
        this.label = label;
        this.icon = icon;
    }

    static HubCategory of(HubPage page) {
        return switch (page.id()) {
            case "sky", "weather", "shaders" -> ENVIRONMENT;
            case "pvp" -> GAMEPLAY;
            case "interface", "hud" -> INTERFACE;
            case "music", "radio" -> AUDIO;
            default -> VISUALS;
        };
    }

    boolean contains(HubPage page) { return this == ALL || of(page) == this; }

    static boolean matchesCard(HubPage page, String query) {
        if (query.isBlank()) return true;
        String q = query.toLowerCase(Locale.ROOT).trim();
        return has(page.title(), q) || has(page.subtitle(), q) || has(of(page).label, q);
    }

    /** Matches a module by name, description, group, or any of its settings. */
    static boolean matches(HubPage page, String query) {
        if (matchesCard(page, query)) return true;
        return matchesSetting(page, query);
    }

    static boolean matchesSetting(HubPage page, String query) {
        String q = query.toLowerCase(Locale.ROOT).trim();
        for (HubPage.Section section : page.sections()) {
            if (has(section.title(), q)) return true;
            for (HubPage.Row row : section.rows()) if (has(row.label(), q)) return true;
        }
        return false;
    }

    private static boolean has(String text, String query) { return text.toLowerCase(Locale.ROOT).contains(query); }
}
