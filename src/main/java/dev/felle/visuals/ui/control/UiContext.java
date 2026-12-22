package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Everything a control needs for one frame. {@code fade} (0..1) scales every colour's alpha, so the whole
 * hub can fade in; {@code interactive} is false when the pointer is outside the scrolled viewport.
 */
public record UiContext(GuiGraphicsExtractor g, Font font, double mouseX, double mouseY, float dt, int accent, float fade, boolean interactive) {
    public static final int TEXT = 0xFFF4F4F5, TEXT_DIM = 0xFFB0B2B6, TEXT_FAINT = 0xFF7C7F85, INK = 0xFF0E0F10;

    public int c(int argb) { return Glass.fade(argb, fade); }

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
