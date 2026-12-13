package dev.felle.visuals.ui;

import dev.felle.visuals.ui.control.UiContext;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;

/**
 * Module cards for the hub: full cards (icon, name, two lines of description, live status and the on/off switch)
 * for the Home grid.
 */
final class ModuleCards {
    static final float CARD_H = 112, GAP = 11;
    private final float[] hover;
    private final List<Hit> hits = new ArrayList<>();
    String hint = "";

    record Hit(int page, float x, float y, float w, float h) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    ModuleCards(int pages) { hover = new float[pages]; }

    /** Forget last frame's card positions; call once per frame before drawing any cards. */
    void begin() {
        hits.clear();
        hint = "";
    }

    static int columns(float width, float minCard) { return Math.clamp((int) ((width + GAP) / (minCard + GAP)), 1, 4); }

    /** Draws cards for {@code indices}; returns the height used. Only cards inside {@code top..bottom} take clicks. */
    float draw(UiContext ui, List<HubPage> pages, List<Integer> indices, float x, float y, float width, float top, float bottom) {
        int cols = Math.min(3, columns(width, 145));
        float cardW = (width - GAP * (cols - 1)) / cols, cardH = CARD_H;
        int rows = (indices.size() + cols - 1) / cols;
        for (int i = 0; i < indices.size(); i++) {
            int index = indices.get(i);
            float cxp = x + (i % cols) * (cardW + GAP), cyp = y + (i / cols) * (cardH + GAP);
            if (cyp > bottom || cyp + cardH < top) continue;
            boolean over = ui.interactive() && ui.mouseX() >= cxp && ui.mouseX() < cxp + cardW && ui.mouseY() >= cyp && ui.mouseY() < cyp + cardH
                    && ui.mouseY() >= top && ui.mouseY() < bottom;
            hover[index] = Glass.approach(hover[index], over ? 1 : 0, ui.dt(), 14f);
            HubPage page = pages.get(index);
            card(ui, page, hover[index], cxp, cyp, cardW, cardH);
            hits.add(new Hit(index, cxp, Math.max(cyp, top), cardW, Math.min(cyp + cardH, bottom) - Math.max(cyp, top)));
            if (over) hint = page.master() != null && page.master().contains(ui.mouseX(), ui.mouseY())
                    ? "Turn " + page.title() + " on or off." : "Open " + page.title() + " · " + page.subtitle();
        }
        return rows * cardH + Math.max(0, rows - 1) * GAP;
    }

    private static void card(UiContext ui, HubPage page, float hv, float x, float y, float w, float h) {
        int accent = HubLook.get().accent(page.accent());
        float center = x + w / 2;
        Glass.gradient(ui.g(), x, y, w, h, 9, ui.c(Glass.lerp(0x20FFFFFF, 0x36FFFFFF, hv)), ui.c(0x14AABDCF));
        Glass.outline(ui.g(), x, y, w, h, 9, ui.c(Glass.lerp(0x46FFFFFF, Glass.withAlpha(accent, 0xBA), hv)), ui.c(0x16FFFFFF));
        Glass.glow(ui.g(), center - 16, y + 17, 32, 30, 18, ui.c(Glass.withAlpha(accent, 48)));
        Glass.image(ui.g(), page.icon(), center - 17, y + 15, 34, 34, ui.c(Glass.lerp(accent | 0xFF000000, 0xFFFFFFFF, 0.38f)));
        ui.centered(ui.fit(page.title(), w - 16), center, y + 59, UiContext.TEXT);
        String[] lines = wrap(ui.font(), page.subtitle(), w - 16, 2);
        for (int i = 0; i < lines.length; i++) ui.centered(lines[i], center, y + 72 + i * 10, UiContext.TEXT_DIM);
        if (page.master() != null) page.master().at(center - 13, y + h - 19, 26, 14).render(ui);
        else Glass.image(ui.g(), Glass.ICON_RIGHT, center - 5, y + h - 17, 10, 10, ui.c(UiContext.TEXT_DIM));
    }

    /** Greedy word wrap into at most {@code maxLines}; the last line is ellipsised. */
    static String[] wrap(Font font, String text, float width, int maxLines) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        String[] words = text.split(" ");
        for (int i = 0; i < words.length; i++) {
            String candidate = line.isEmpty() ? words[i] : line + " " + words[i];
            if (font.width(candidate) <= width || line.isEmpty()) {
                line.setLength(0);
                line.append(candidate);
                continue;
            }
            if (lines.size() == maxLines - 1) {
                line.append(" ").append(String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length)));
                break;
            }
            lines.add(line.toString());
            line.setLength(0);
            line.append(words[i]);
        }
        if (!line.isEmpty()) lines.add(line.toString());
        String last = lines.getLast();
        if (font.width(last) > width) lines.set(lines.size() - 1, font.plainSubstrByWidth(last, Math.max(0, Math.round(width) - font.width("…"))) + "…");
        return lines.toArray(String[]::new);
    }

    /** The card for {@code page} that was hit, or null. */
    Hit at(double mx, double my) {
        for (Hit hit : hits) if (hit.contains(mx, my)) return hit;
        return null;
    }

    /** Last frame's card for {@code page}, or null when it is not on screen. */
    Hit of(int page) {
        for (Hit hit : hits) if (hit.page() == page) return hit;
        return null;
    }
}
