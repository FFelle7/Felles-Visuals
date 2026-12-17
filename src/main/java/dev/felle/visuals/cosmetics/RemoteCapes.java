package dev.felle.visuals.cosmetics;

import dev.felle.visuals.SkySettings;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Capes that an integration hands in for other players by account, such as FClient's video capes for its owners:
 * a file in the capes folder (usually {@code .remote/<hash>.mp4}), worn on the cape and elytra and played on loop.
 */
public final class RemoteCapes {
    private static final Map<UUID, SkySettings> WORN = new ConcurrentHashMap<>();

    private RemoteCapes() {}

    /** Shows {@code capeFile} (a name inside the capes folder) on this player's cape for everyone running the mod. */
    public static void wear(UUID player, String capeFile) {
        SkySettings current = WORN.get(player);
        if (current != null && current.capeName.equals(capeFile)) return;
        SkySettings settings = new SkySettings();
        settings.capeEnabled = true;
        settings.capeElytra = true;
        settings.capeAnimate = true;
        settings.capeTheme = "";
        // Set without normalize(), which refuses names with a folder in them.
        settings.capeName = capeFile;
        WORN.put(player, settings);
    }

    public static void remove(UUID player) { WORN.remove(player); }

    public static void retain(java.util.Set<UUID> players) { WORN.keySet().retainAll(players); }

    public static void clear() { WORN.clear(); }

    /** The cape settings this player wears from an integration, or null. */
    public static SkySettings forPlayer(UUID player) { return player == null ? null : WORN.get(player); }
}
