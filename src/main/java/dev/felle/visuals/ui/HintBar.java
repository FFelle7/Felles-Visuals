package dev.felle.visuals.ui;

import dev.felle.visuals.ui.control.UiContext;

/** The line of help at the foot of a window. A long hint grows upward over the page instead of losing its end. */
public final class HintBar {
    private HintBar() {}

    /** Draws {@code text} with its last line at {@code y}. */
    public static void draw(UiContext ui, String text, float x, float y, float w) {
        String[] lines = TextLines.of(ui.font(), text, w - 2, 4);
        float top = y - (lines.length - 1) * 10;
        if (lines.length > 1) {
            ui.g().nextStratum();
            Glass.rect(ui.g(), x - 4, top - 5, w + 8, lines.length * 10 + 8, UiContext.BUTTON_RADIUS, ui.c(0xF6161622));
            Glass.outline(ui.g(), x - 4, top - 5, w + 8, lines.length * 10 + 8, UiContext.BUTTON_RADIUS, ui.c(UiContext.CARD_EDGE), ui.c(UiContext.CARD_EDGE_LOW));
        }
        for (String line : lines) { ui.text(line, x, top, UiContext.TEXT_DIM); top += 10; }
    }
}
