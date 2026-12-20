package dev.felle.visuals.music.render;

import dev.felle.visuals.music.config.LyricsFontStyle;
import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * Word geometry for one lyric line, built once per line (not per frame). Long lines wrap into up to
 * three balanced rows and shrink to fit the view, so text is never clipped at the screen edges.
 */
final class LineLayout {
    static final float ROW_SPACING = 11f;
    private static final int MAX_ROWS = 3;
    private static final Style SCRIPT = Style.EMPTY.withFont(new FontDescription.Resource(
            Identifier.fromNamespaceAndPath("fellesvisuals", "lyrics_script")));

    private static final Style INTER = Style.EMPTY.withFont(new FontDescription.Resource(
            Identifier.fromNamespaceAndPath("fellesvisuals", "lyrics_inter")));

    static Style style(LyricsFontStyle type) {
        return switch (type) {
            case SCRIPT, DUET -> SCRIPT;
            case INTER -> INTER;
            case REGULAR -> Style.EMPTY;
            case BOLD, UPPERCASE -> Style.EMPTY.withBold(true);
        };
    }

    final LyricLine line;
    final FormattedCharSequence[] text;
    final float[] width, centerX, rowY;
    final WordReveal reveal;
    final Phrasing phrasing;
    final float fit;
    final float maxWidth;
    final float height;
    final float textOffsetY;
    private final LyricsFontStyle fontStyle;

    LineLayout(LyricLine line, Font font, LyricsFontStyle fontStyle, float maxWidth) {
        this.line = line;
        this.fontStyle = fontStyle;
        this.maxWidth = maxWidth;
        List<LyricWord> words = line.words();
        int count = words.size();
        text = new FormattedCharSequence[count];
        width = new float[count];
        centerX = new float[count];
        rowY = new float[count];
        phrasing = new Phrasing(line);
        reveal = phrasing.reveal;
        Style style = style(fontStyle);
        boolean smooth = fontStyle == LyricsFontStyle.SCRIPT || fontStyle == LyricsFontStyle.DUET || fontStyle == LyricsFontStyle.INTER;
        float rowSpacing = smooth ? 15f : ROW_SPACING;
        textOffsetY = smooth ? -5.5f : -4f;
        float space = font.width(FormattedCharSequence.forward(" ", style));
        float total = 0, longest = 0;
        for (int i = 0; i < count; i++) {
            String value = words.get(i).text();
            if (fontStyle == LyricsFontStyle.UPPERCASE) value = value.toUpperCase(Locale.ROOT);
            Style face = fontStyle == LyricsFontStyle.DUET && i < count-1 ? INTER : style;
            text[i] = FormattedCharSequence.forward(value, face);
            width[i] = font.width(text[i]);
            total += width[i] + (i > 0 && !words.get(i).joinsPrevious() ? space : 0);
            longest = Math.max(longest, width[i]);
        }

        // Balanced wrap: the smallest row limit (from an even split upward) that needs no extra rows.
        int rowsNeeded = (int) Math.min(MAX_ROWS, Math.max(1, Math.ceil(total / Math.max(1f, maxWidth))));
        int[] row = new int[count];
        float[] rowWidth = new float[MAX_ROWS];
        float[] offset = new float[count];
        int rows = 1;
        for (float limit = rowsNeeded == 1 ? Float.MAX_VALUE : Math.max(longest, total / rowsNeeded); ; limit *= 1.06f) {
            rows = wrap(words, space, limit, row, rowWidth, offset);
            if (rows <= rowsNeeded || limit >= total) break;
        }
        float widest = 0;
        for (int r = 0; r < rows; r++) widest = Math.max(widest, rowWidth[r]);
        fit = widest > maxWidth ? maxWidth / widest : 1f;
        height = rows * rowSpacing - 2;
        for (int i = 0; i < count; i++) {
            centerX[i] = offset[i] - rowWidth[row[i]] / 2f + width[i] / 2f;
            rowY[i] = row[i] * rowSpacing - (rows - 1) * rowSpacing / 2f;
        }
    }

    /** Greedy wrap at {@code limit}; returns the row count (capped at MAX_ROWS). */
    private int wrap(List<LyricWord> words, float space, float limit, int[] row, float[] rowWidth, float[] offset) {
        java.util.Arrays.fill(rowWidth, 0);
        int current = 0;
        for (int i = 0; i < words.size(); i++) {
            boolean joins = words.get(i).joinsPrevious();
            float gap = rowWidth[current] > 0 && !joins ? space : 0;
            float group = width[i];
            if (!joins) for (int k = i+1; k < words.size() && words.get(k).joinsPrevious(); k++) group += width[k];
            if (rowWidth[current] > 0 && !joins && current < MAX_ROWS - 1 && rowWidth[current] + gap + group > limit) {
                current++;
                gap = 0;
            }
            offset[i] = rowWidth[current] + gap;
            rowWidth[current] = offset[i] + width[i];
            row[i] = current;
        }
        return current + 1;
    }

    boolean matches(LyricLine other, LyricsFontStyle style, float newMaxWidth) {
        return line == other && fontStyle == style && Math.abs(newMaxWidth - maxWidth) <= maxWidth * 0.04f;
    }
}
