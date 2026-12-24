package dev.felle.visuals.ui;

/** Where each page of the hub lives. The module grid is for modules; pages that manage the client have their own place. */
enum HubPlaces {
    /** A card in the module grid. */
    GRID,
    /** A tab of its own at the top of the window. */
    PROFILES, KEYS,
    /** One of the pages of the Friends tab. */
    FRIENDS,
    /** The Fits entry of the locker. */
    LOCKER,
    /** One or more groups on the Settings tab. */
    SETTINGS,
    /** Opened from the module it belongs to, and from search. */
    NESTED;

    static HubPlaces of(String page) {
        return switch (page) {
            case "interface/profiles" -> PROFILES;
            case "interface/bindings" -> KEYS;
            case "interface/fits" -> LOCKER;
            case "friends/list", "friends/requests", "friends/host", "friends/privacy", "friends/blocked" -> FRIENDS;
            case "hud/layout", "interface/ui-animations", "interface/desktop-options" -> SETTINGS;
            case "interface/chat-browser" -> NESTED;
            default -> GRID;
        };
    }

    /** What players call these pages when they search, separated by |. */
    static String words(String page) {
        return switch (page) {
            case "interface/profiles" -> "profiles|mod profiles|presets|setups|share code|save settings";
            case "interface/bindings" -> "keys|key bindings|keybindings|keybinds|binds|controls|hotkeys|shortcuts|conflicts";
            case "interface/fits" -> "fits|cosmetics fits|outfits|wardrobe|saved outfits";
            case "hud/layout" -> "hud layout|snap to edges|grid size|hud theme|show hud";
            case "interface/ui-animations" -> "ui animations|menu animations|animation speed";
            case "interface/desktop-options" -> "window and language|borderless fullscreen|fullscreen|language";
            case "friends/list" -> "friends|friends list|social|online friends|join friend";
            case "friends/requests" -> "friend requests|requests|add friend|friend code|accept friend";
            case "friends/host" -> "invite friends|invites|host world|host my world|play together|e4mc|lan world";
            case "friends/privacy" -> "friends privacy|privacy|appear offline|safety|share my server|friend markers";
            case "friends/blocked" -> "blocked players|block a player|block list|blocked|block|unblock";
            case "interface/chat-browser" -> "chat search|search chat|chat log|copy chat|messages";
            default -> "";
        };
    }

    /** Whether a page or place known by {@code words} answers the search: 2 by its exact name, 1 by the start of a word. */
    static int match(String words, String query) {
        if (query.length() < 2) return 0;
        int best = 0;
        for (int from = 0; from < words.length(); ) {
            int end = words.indexOf('|', from);
            if (end < 0) end = words.length();
            if (end - from == query.length() && words.startsWith(query, from)) return 2;
            for (int at = from; at >= from && at < end; at = words.indexOf(' ', at) + 1) {
                if (at + query.length() <= end && words.startsWith(query, at)) best = 1;
                if (words.indexOf(' ', at) < 0) break;
            }
            from = end + 1;
        }
        return best;
    }
}
