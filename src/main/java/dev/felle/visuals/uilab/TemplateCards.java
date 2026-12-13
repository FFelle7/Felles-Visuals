package dev.felle.visuals.uilab;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * The same menu and hotbar in every card, so two styles can be compared at a glance.
 * The selected miniature uses the current edits, including unsaved edits from the lab.
 */
public final class TemplateCards extends GlassControl {
    private static final float CARD_H = 42, LABEL_H = 14, GAP = 5;
    private static final int COLUMNS = 4;
    private final UiSettings settings;
    private final IntConsumer select;
    private final UiSettings[] looks = new UiSettings[UiSettings.TEMPLATE_NAMES.length];
    private final com.google.gson.JsonObject[] seen = new com.google.gson.JsonObject[UiSettings.TEMPLATE_NAMES.length];
    private int hovered = -1;

    /** {@code select} receives the clicked template's index. */
    public TemplateCards(UiSettings settings, IntConsumer select) {
        this.settings = settings;
        this.select = select;
    }

    @Override public float preferredWidth(Font font) { return 10_000; }

    @Override public float preferredHeight() { return rows() * (CARD_H + LABEL_H) + GAP * (rows() - 1); }

    private static int rows() { return (UiSettings.TEMPLATE_NAMES.length + COLUMNS - 1) / COLUMNS; }

    /** The card under the pointer in the last frame, or -1. */
    public int hovered() { return hovered; }

    /** The look a card paints with: the active card shows the live settings, the others their saved template. */
    public UiSettings look(int index) {
        if (index == settings.activeTemplate) return settings;
        com.google.gson.JsonObject template = settings.templates.get(index);
        if (looks[index] == null || seen[index] != template) {
            UiSettings look = UiSettings.fresh();
            look.copyFrom(settings);
            look.apply(UiSettings.startingLook(index));
            look.apply(template);
            look.enabled = true;
            looks[index] = look;
            seen[index] = template;
        }
        return looks[index];
    }

    private float cardWidth() { return (w - GAP * (COLUMNS - 1)) / COLUMNS; }

    /** The card at a point, or -1. */
    private int at(double mx, double my) {
        float cw = cardWidth();
        for (int i = 0; i < UiSettings.TEMPLATE_NAMES.length; i++) {
            float cx = x + (i % COLUMNS) * (cw + GAP), cy = y + (i / COLUMNS) * (CARD_H + LABEL_H + GAP);
            if (mx >= cx && mx < cx + cw && my >= cy && my < cy + CARD_H + LABEL_H) return i;
        }
        return -1;
    }

    @Override protected void draw(UiContext ui) {
        float cw = cardWidth();
        hovered = ui.interactive() ? at(ui.mouseX(), ui.mouseY()) : -1;
        for (int i = 0; i < UiSettings.TEMPLATE_NAMES.length; i++) {
            float cx = x + (i % COLUMNS) * (cw + GAP), cy = y + (i / COLUMNS) * (CARD_H + LABEL_H + GAP);
            boolean active = i == settings.activeTemplate, over = i == hovered;
            int accent = look(i).accentColor();
            if (active || over) Glass.glow(ui.g(), cx, cy, cw, CARD_H, 5, ui.c(Glass.withAlpha(accent, active ? 95 : 45)));
            card(ui, i, cx, cy, cw, CARD_H);
            int edge = active ? Glass.withAlpha(accent, 0xFF) : over ? 0xA0FFFFFF : 0x36FFFFFF;
            Glass.outline(ui.g(), cx, cy, cw, CARD_H, 6, ui.c(edge), ui.c(active ? edge : 0x18FFFFFF));
            if (active) {
                Glass.circle(ui.g(), cx + cw - 6, cy + 6, 3.8f, ui.c(0xE00D1323));
                Glass.circle(ui.g(), cx + cw - 6, cy + 6, 2.2f, ui.c(edge));
            }
            // The longer names shrink to the card rather than losing their ends.
            String name = UiSettings.TEMPLATE_NAMES[i];
            float fit = Math.min(1f, (cw + GAP - 1) / ui.font().width(name));
            ui.g().pose().pushMatrix();
            ui.g().pose().translate(cx + cw / 2, cy + CARD_H + 3);
            ui.g().pose().scale(fit, fit);
            ui.centered(name, 0, 0, active || over ? UiContext.TEXT : UiContext.TEXT_DIM);
            ui.g().pose().popMatrix();
        }
    }

    private void card(UiContext ui, int index, float cx, float cy, float cw, float ch) {
        GuiGraphicsExtractor g = ui.g();
        Glass.gradient(g, cx, cy, cw, ch, 6, ui.c(0xFF354D86), ui.c(0xFFF29F82));
        g.enableScissor(Math.round(cx), Math.round(cy), Math.round(cx + cw), Math.round(cy + ch));
        UiSettings look = look(index);
        float scale = Math.min(cw / 215f, ch / 132f);
        g.pose().pushMatrix();
        g.pose().translate(cx + cw / 2, cy + ch / 2);
        g.pose().scale(scale, scale);
        GlassUi.paintAs(look, () -> {
            menu(g, ui.font());
            float fit = Math.min(1f, 190f / ((168 + 8 * look.slotGap) * look.hotbarScale));
            g.pose().translate(0, 52 + look.hotbarLift * look.hotbarScale * fit);
            g.pose().scale(fit, fit);
            GlassUi.hotbarFrame(g, 0, 0);
        });
        g.pose().popMatrix();
        g.disableScissor();
    }

    private static void menu(GuiGraphicsExtractor g, Font font) {
        String[] labels = {"Back to Game", "Options..."};
        for (int i = 0; i < labels.length; i++) {
            int by = -44 + i * 26;
            GlassUi.button(g, -70, by, 140, 20, false, true, 1f);
            g.text(font, Component.literal(labels[i]), -font.width(labels[i]) / 2, by + 6, 0xFFFFFFFF, true);
        }
        Glass.gradientPill(g, -49, 12, 98, 4, Glass.withAlpha(GlassUi.settings().accentColor(), 255), 0xAAFFFFFF);
    }

    @Override public boolean mouseClicked(double mx, double my) {
        int index = at(mx, my);
        if (index < 0) return false;
        select.accept(index);
        return true;
    }
}
