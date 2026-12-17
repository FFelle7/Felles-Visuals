package dev.felle.visuals.uilab.hud;

import java.util.ArrayList;
import java.util.List;

/**
 * The shapes drawn at the middle of the screen, as pixel rectangles {x0, y0, x1, y1} relative to the centre pixel
 * (end exclusive). All are symmetric about that pixel. Pure arithmetic.
 */
public final class HudCrosshair {
    /** How long a hit marker stays. */
    public static final long MARKER_MILLIS = 250;

    private HudCrosshair() {}

    /** {@code size} is the arm length or the ring radius; the dot is only as large as {@code thickness}. */
    public static int[][] shape(HudProfile.CrosshairStyle style, int size, int gap, int thickness) {
        int wide = thickness | 1, from = -(wide / 2), to = wide / 2 + 1;
        return switch (style) {
            case VANILLA -> new int[0][];
            case DOT -> new int[][] {{from, from, to, to}};
            case CROSS -> gap <= 0
                    ? new int[][] {{-size, from, size + 1, to}, {from, -size, to, size + 1}}
                    : new int[][] {
                            {gap + 1, from, gap + 1 + size, to}, {-gap - size, from, -gap, to},
                            {from, gap + 1, to, gap + 1 + size}, {from, -gap - size, to, -gap}};
            case CIRCLE -> ring(size, thickness);
            case CROSS_DOT -> join(shape(HudProfile.CrosshairStyle.CROSS, size, Math.max(gap, thickness), thickness),
                    shape(HudProfile.CrosshairStyle.DOT, size, gap, thickness));
            case X -> diagonals(size, gap, thickness, true);
            case T -> gap <= 0
                    ? new int[][] {{-size, from, size + 1, to}, {from, to, to, size + 1}}
                    : new int[][] {{gap + 1, from, gap + 1 + size, to}, {-gap - size, from, -gap, to}, {from, gap + 1, to, gap + 1 + size}};
            case SQUARE -> new int[][] {
                    {-size, -size, size + 1, -size + wide}, {-size, size + 1 - wide, size + 1, size + 1},
                    {-size, -size + wide, -size + wide, size + 1 - wide}, {size + 1 - wide, -size + wide, size + 1, size + 1 - wide}};
            case CHEVRON -> diagonals(size, gap, thickness, false);
            case IMAGE -> new int[0][];
        };
    }

    /** A dot added to the middle of a shape that has an open centre. */
    public static int[][] withDot(int[][] shape, int thickness) {
        return join(shape, shape(HudProfile.CrosshairStyle.DOT, 1, 0, thickness));
    }

    private static int[][] join(int[][] a, int[][] b) {
        int[][] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** Four diagonal arms (an X), or only the two lower ones (an upward arrow), as squares along each arm. */
    private static int[][] diagonals(int size, int gap, int thickness, boolean all) {
        List<int[]> runs = new ArrayList<>();
        int wide = thickness | 1, half = wide / 2;
        for (int i = gap + 1; i <= gap + size; i++) {
            for (int[] d : new int[][] {{-1, 1}, {1, 1}, {-1, -1}, {1, -1}}) {
                if (!all && d[1] < 0) continue;
                int x = d[0] * i, y = d[1] * i;
                runs.add(new int[] {x - half, y - half, x - half + wide, y - half + wide});
            }
        }
        return runs.toArray(int[][]::new);
    }

    /** The ring as horizontal runs, so it costs a few fills rather than one per pixel. */
    private static int[][] ring(int radius, int thickness) {
        List<int[]> runs = new ArrayList<>();
        float inner = radius - thickness / 2f, outer = radius + thickness / 2f;
        int reach = radius + thickness;
        for (int y = -reach; y <= reach; y++) {
            int start = Integer.MIN_VALUE;
            for (int x = -reach; x <= reach + 1; x++) {
                double distance = Math.sqrt((double) x * x + (double) y * y);
                boolean on = x <= reach && distance >= inner && distance <= outer;
                if (on && start == Integer.MIN_VALUE) start = x;
                if (!on && start != Integer.MIN_VALUE) {
                    runs.add(new int[] {start, y, x, y + 1});
                    start = Integer.MIN_VALUE;
                }
            }
        }
        return runs.toArray(int[][]::new);
    }

    /** Four open corners of a square reaching {@code half} pixels from the centre, each {@code arm} long. */
    public static int[][] brackets(int half, int arm) {
        int low = -half, high = half + 1, inLow = -half + arm, inHigh = half - arm + 1;
        return new int[][] {
                {low, low, inLow, low + 1}, {low, low, low + 1, inLow},
                {inHigh, low, high, low + 1}, {high - 1, low, high, inLow},
                {low, high - 1, inLow, high}, {low, inHigh, low + 1, high},
                {inHigh, high - 1, high, high}, {high - 1, inHigh, high, high}};
    }

    /** Opacity of the hit marker this long after a confirmed hit. */
    public static int markerAlpha(long elapsedMillis) {
        if (elapsedMillis < 0 || elapsedMillis >= MARKER_MILLIS) return 0;
        return (int) (255 * (MARKER_MILLIS - elapsedMillis) / MARKER_MILLIS);
    }
}
