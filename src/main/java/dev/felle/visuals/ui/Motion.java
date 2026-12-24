package dev.felle.visuals.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * How FClient's windows move. Everything eases with {@link Glass#approach}, so one switch, Reduced motion, stops
 * all of it: values then land on their target in the same frame. Nothing here allocates.
 */
public final class Motion {
    /** Speeds for {@link Glass#approach}: a window or page arriving, a selection gliding, a highlight under the pointer. */
    public static final float ARRIVE = 15, GLIDE = 20, HOVER = 18;
    /** How far a page rises into place, and how much smaller a window starts, in GUI units and as a share. */
    public static final float SLIDE = 8, SHRINK = .04f;
    /** Mirrors {@link HubLook#reducedMotion}; {@link Glass#approach} reads it many times a frame. */
    static boolean still;
    private static final long BLUR_HELD = 100_000_000L;
    private static float blur = 1;
    private static long blurSet;

    private Motion() {}

    public static boolean reduced() { return HubLook.get().reducedMotion; }

    /** The next step of a window that is opening: 0 is not there yet, 1 is open. */
    public static float opening(float open, float dt) {
        if (reduced() || !HubLook.get().openingMotion) return 1;
        open = Glass.approach(open, 1, dt, ARRIVE);
        return open > .996f ? 1 : open;
    }

    /** Eases to {@code target} and lands on it, so a resting page draws at whole positions. */
    public static float settle(float value, float target, float dt, float speed) {
        value = Glass.approach(value, target, dt, speed);
        return Math.abs(value - target) < .004f ? target : value;
    }

    /** Scales what follows around the middle of the window; end it with {@code g.pose().popMatrix()}. */
    public static void push(GuiGraphicsExtractor g, float centerX, float centerY, float open) {
        float scale = 1 - SHRINK * (1 - open);
        g.pose().pushMatrix();
        if (open >= 1) return;
        g.pose().translate(centerX, centerY);
        g.pose().scale(scale, scale);
        g.pose().translate(-centerX, -centerY);
    }

    /** The world behind a window blurs as the window arrives. */
    public static void backdrop(float open) {
        blur = open;
        blurSet = System.nanoTime();
    }

    /** Minecraft's menu blur, less while a window of ours is still arriving; other menus keep the player's setting. */
    public static int blurred(int radius) {
        return blur >= 1 || System.nanoTime() - blurSet > BLUR_HELD ? radius : Math.round(radius * blur);
    }
}
