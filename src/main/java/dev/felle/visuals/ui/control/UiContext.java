package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Everything a control needs for one frame. {@code fade} (0..1) scales every colour's alpha, so the whole
 * hub can fade in; {@code interactive} is false when the pointer is outside the scrolled viewport.
 */
public record UiContext(GuiGraphicsExtractor g, Font font, double mouseX, double mouseY, float dt, int accent, float fade, boolean interactive) {
    /** The three text strengths. Even the faintest keeps 4.5 : 1 on {@link #CARD} and on the hub window. */
    public static final int TEXT = 0xFFF4F4F5, TEXT_DIM = 0xFFC6C9CF, TEXT_FAINT = 0xFFABAEB5, INK = 0xFF0E0F10;
    /** Panels that hold text: dark glass, so words stay readable over a bright world. */
    public static final int CARD = 0x8C151B26, CARD_LOW = 0x8C10151E, CARD_EDGE = 0x39FFFFFF, CARD_EDGE_LOW = 0x12FFFFFF;
    /** FClient's violet: where you are and what the pointer or keyboard is on. Green stays for what is switched on. */
    public static final int BRAND = 0xFFA99BFF;
    /** Corner radii: cards and popups, then buttons, fields and highlighted rows. Switches and choices are pills. */
    public static final float CARD_RADIUS = 6, BUTTON_RADIUS = 4;
    /** A switch that is on, unless the player picked an accent; and one that is off. */
    public static final int ON = 0xFF89E4CE, OFF = 0xFF505969;
    /** How much of a setting stays when another setting has to be on first. */
    public static final float UNAVAILABLE = .55f;

    public int c(int argb) { return Glass.fade(argb, fade); }

    /** The raised panel that settings, lists and popups share: dark glass, a lit upper edge and a hairline around it. */
    public void card(float x, float y, float w, float h) {
        Glass.gradient(g, x, y, w, h, CARD_RADIUS, c(CARD), c(CARD_LOW));
        Glass.outline(g, x, y, w, h, CARD_RADIUS, c(CARD_EDGE), c(CARD_EDGE_LOW));
        highlight(x, y, w, 0x16FFFFFF);
    }

    /** The lit line just inside the top edge of a raised surface. */
    public void highlight(float x, float y, float w, int color) {
        float line = 1f / Glass.scale();
        Glass.rect(g, x + CARD_RADIUS, y + line, w - CARD_RADIUS * 2, line, 0, c(color));
    }

    public UiContext withFade(float value) { return new UiContext(g, font, mouseX, mouseY, dt, accent, value, interactive); }

    public UiContext withAccent(int value) { return new UiContext(g, font, mouseX, mouseY, dt, value, fade, interactive); }

    public void text(String value, float x, float y, int color) {
        if (value == null) return;
        g.text(font, VisualText.of(value), Math.round(x), Math.round(y), c(color), dev.felle.visuals.uilab.GlassUi.settings().fontShadow);
    }

    public void centered(String value, float cx, float y, int color) {
        text(value, cx - font.width(value) / 2f, y, color);
    }

    public String fit(String value, float width) {
        if (font.width(value) <= width) return value;
        return font.plainSubstrByWidth(value, Math.max(0, Math.round(width) - font.width("…"))) + "…";
    }
}
