package dev.felle.visuals.cosmetics;

import java.util.List;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The badges beside a player's name, as the cosmetics library shows them. The host knows which ones the signed-in player
 * has unlocked and tells the other players which one is worn. Without a host there are none.
 */
public final class NameBadges {
    /** {@code hint} says how the badge is earned. */
    public record Badge(String id, String name, String hint, Identifier image) {}

    public interface Host {
        /** In the order to show them; empty while badges are off. */
        List<Badge> unlocked();
        @Nullable Badge worn();
        /** Null takes the badge off. */
        void wear(@Nullable String id);
        /** The name shown over your head. */
        String playerName();
        /** What the player should know about the list, or empty. */
        String notice();
    }

    private static volatile @Nullable Host host;

    private NameBadges() {}

    public static void register(Host value) { host = value; }

    public static boolean available() { return host != null; }

    public static List<Badge> unlocked() { Host h = host; return h == null ? List.of() : h.unlocked(); }

    public static @Nullable Badge worn() { Host h = host; return h == null ? null : h.worn(); }

    public static void wear(@Nullable String id) { Host h = host; if (h != null) h.wear(id); }

    public static String playerName() { Host h = host; return h == null ? "" : h.playerName(); }

    public static String notice() { Host h = host; return h == null ? "" : h.notice(); }

    /** The unlocked badge with this id. */
    public static Badge of(String id) {
        for (Badge badge : unlocked()) if (badge.id().equals(id)) return badge;
        return new Badge(id, "", "", Identifier.fromNamespaceAndPath("minecraft", "missingno"));
    }
}
