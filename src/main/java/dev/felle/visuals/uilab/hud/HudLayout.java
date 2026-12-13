package dev.felle.visuals.uilab.hud;

/**
 * Where widgets sit. A widget hangs from one of nine screen points and keeps its offset from it, so it stays put when
 * the window or GUI scale changes, and text that grows pushes inward instead of off screen. Pure arithmetic.
 */
public final class HudLayout {
    public enum Anchor {
        TOP_LEFT(0, 0), TOP(0.5f, 0), TOP_RIGHT(1, 0),
        LEFT(0, 0.5f), CENTER(0.5f, 0.5f), RIGHT(1, 0.5f),
        BOTTOM_LEFT(0, 1), BOTTOM(0.5f, 1), BOTTOM_RIGHT(1, 1);

        public final float fx, fy;

        Anchor(float fx, float fy) {
            this.fx = fx;
            this.fy = fy;
        }
    }

    private HudLayout() {}

    /** The widget's left (or top) edge from its anchor fraction and offset. */
    public static float position(float screen, float size, float fraction, float offset) {
        return (screen - size) * fraction + offset;
    }

    /** The offset that puts the widget at {@code position}. */
    public static float offset(float screen, float size, float fraction, float position) {
        return position - (screen - size) * fraction;
    }

    /** The anchor for a widget centred at (x, y): the third of the screen it is in. */
    public static Anchor anchorFor(float x, float y, float width, float height) {
        int column = x < width / 3 ? 0 : x > width * 2 / 3 ? 2 : 1;
        int row = y < height / 3 ? 0 : y > height * 2 / 3 ? 2 : 1;
        return Anchor.values()[row * 3 + column];
    }

    /** Where a dragged widget ends up on one axis, and the guide it caught (NaN when none). */
    public record Snap(float position, float guide) {}

    /**
     * Pulls the widget's start, middle or end onto the nearest guide within {@code reach}.
     * {@code guides} may hold the same value twice; the first {@code count} entries are used.
     */
    public static Snap snap(float position, float size, float[] guides, int count, float reach) {
        float best = reach + 1, moved = position, caught = Float.NaN;
        for (int g = 0; g < count; g++) {
            for (int part = 0; part < 3; part++) {
                float edge = position + size * part * 0.5f;
                float distance = Math.abs(guides[g] - edge);
                if (distance < best && distance <= reach) {
                    best = distance;
                    moved = position + guides[g] - edge;
                    caught = guides[g];
                }
            }
        }
        return new Snap(moved, caught);
    }

    /** The nearest grid line; a step of zero means no grid. */
    public static float grid(float position, float step) {
        return step > 0 ? Math.round(position / step) * step : position;
    }

    /** Keeps a widget on screen (as much as fits). */
    public static float clamp(float position, float size, float screen) {
        return Math.max(0, Math.min(position, Math.max(0, screen - size)));
    }
}
