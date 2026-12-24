package dev.felle.visuals.ui;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.Font;

/** Word wrapped text, kept between frames so a label is measured once and not sixty times a second. */
public final class TextLines {
    private record Kept(float width, int most, String[] lines) {}
    private static final int LIMIT = 1024;
    private static final long FONT_CHECK = 200_000_000L;
    private static final Map<String, Kept> KEPT = new HashMap<>();
    private static long checkedAt;
    private static int fontWidth, revision;

    private TextLines() {}

    /** {@code text} in at most {@code most} lines; only text too long for all of them ends in an ellipsis. */
    public static String[] of(Font font, String text, float width, int most) {
        revision(font);
        Kept kept = KEPT.get(text);
        if (kept != null && kept.width() == width && kept.most() == most) return kept.lines();
        if (KEPT.size() >= LIMIT) KEPT.clear();
        String[] lines = ModuleCards.wrap(font, text, width, most);
        KEPT.put(text, new Kept(width, most, lines));
        return lines;
    }

    /** Whether all of {@code text} shows in that space. */
    public static boolean fits(Font font, String text, float width, int most) {
        String[] lines = of(font, text, width, most);
        for (String line : lines) if (font.width(line) > width) return false;
        return !lines[lines.length - 1].endsWith("…") || text.endsWith("…");
    }

    private static final Map<String, Kept> CUTS = new HashMap<>();

    /** As many of the parts between " · ", " | " or double spaces as fit, whole; the first part is never dropped. */
    public static String parts(Font font, String text, float width) { return parts(font, text, width, false); }

    /** Like {@link #parts}, but a first part that is still too long ends after its last whole word. */
    public static String sample(Font font, String text, float width) { return parts(font, text, width, true); }

    private static String parts(Font font, String text, float width, boolean words) {
        revision(font);
        Kept kept = CUTS.get(text);
        if (kept != null && kept.width() == width) return kept.lines()[0];
        String cut = text;
        while (font.width(cut) > width) {
            int at = Math.max(cut.lastIndexOf(" · "), Math.max(cut.lastIndexOf(" | "), cut.lastIndexOf("  ")));
            if (at <= 0 && words) at = cut.lastIndexOf(' ');
            if (at <= 0) break;
            cut = cut.substring(0, at).stripTrailing();
            if (words && cut.endsWith(",")) cut = cut.substring(0, cut.length() - 1);
        }
        if (CUTS.size() >= LIMIT) CUTS.clear();
        CUTS.put(text, new Kept(width, 1, new String[] {cut}));
        return cut;
    }

    /** Changes when the player picks another font, which moves every line break. */
    public static int revision(Font font) {
        long now = System.nanoTime();
        if (checkedAt == 0 || now - checkedAt > FONT_CHECK) {
            checkedAt = now;
            int width = font.width("Wide illustration 0123");
            if (width != fontWidth) {
                fontWidth = width;
                revision++;
                KEPT.clear();
                CUTS.clear();
            }
        }
        return revision;
    }
}
