package dev.felle.visuals.portal;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Travelling through portals: the tunnel (or veil) that fills the screen while you stand in a Nether portal, the
 * loading screen while the next dimension loads, and the same effect clearing from the middle out when you arrive.
 */
public final class PortalTravel {
    private static final float ARRIVAL_SECONDS = 1.3f;
    private static ResourceKey<Level> dimension;
    /** Set while a portal's loading screen shows: the next dimension change is an arrival through a portal. */
    private static boolean travelling, travellingToEnd;
    private static long arrivedAt;
    private static boolean arrivedInEnd;

    private PortalTravel() {}

    public static void tick(Minecraft client) {
        ResourceKey<Level> now = client.level == null ? null : client.level.dimension();
        if (now != null && dimension != null && now != dimension && travelling) {
            arrivedAt = System.nanoTime();
            arrivedInEnd = travellingToEnd;
            travelling = false;
        }
        if (now != null) dimension = now;
    }

    /** Replaces vanilla's purple portal overlay; false leaves vanilla's in place. */
    public static boolean portalOverlay(GuiGraphicsExtractor g, float alpha) {
        PortalSettings s = Portals.settings();
        if (s.entry == PortalSettings.Entry.VANILLA) return false;
        // Vanilla eases the overlay in the same way: slow at first, then all at once.
        float strength = alpha < 1f ? alpha * alpha * alpha * alpha * 0.8f + 0.2f * alpha : 1f;
        Portals.drawOverlay(g, false, s.entry == PortalSettings.Entry.VEIL, 0, 0, g.guiWidth(), g.guiHeight(), strength);
        return true;
    }

    /** Draws the portal's tunnel behind the "loading terrain" text; false leaves vanilla's background. */
    public static boolean loadingBackground(GuiGraphicsExtractor g, boolean end) {
        travelling = true;
        travellingToEnd = end;
        if (!Portals.settings().loadingScreen) return false;
        Portals.drawOverlay(g, end, false, 0, 0, g.guiWidth(), g.guiHeight(), 1f);
        return true;
    }

    /** The arrival: the tunnel clears from the middle of the screen outward. Drawn on the HUD. */
    public static void hud(GuiGraphicsExtractor g) {
        if (arrivedAt == 0 || !Portals.settings().arrival) return;
        float t = (System.nanoTime() - arrivedAt) / 1e9f / ARRIVAL_SECONDS;
        if (t >= 1f) { arrivedAt = 0; return; }
        float strength = 1f - t * t * (3f - 2f * t);
        Portals.drawOverlay(g, arrivedInEnd, Portals.settings().entry == PortalSettings.Entry.VEIL, 0, 0, g.guiWidth(), g.guiHeight(), strength);
    }

    /** For the lab: plays the arrival as if you had just come through. */
    public static void previewArrival(boolean end) {
        arrivedAt = System.nanoTime();
        arrivedInEnd = end;
    }
}
