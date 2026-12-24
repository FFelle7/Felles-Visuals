package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import net.minecraft.client.gui.Font;

/** Pill button: primary buttons are filled with the accent, secondary ones are frosted glass. */
public final class ButtonControl extends GlassControl {
    private final String label;
    private final Runnable action;
    private final boolean primary;

    public ButtonControl(String label, boolean primary, Runnable action) {
        this.label = label;
        this.primary = primary;
        this.action = action;
    }

    @Override public float preferredWidth(Font font) { return font.width(label) + 22; }

    @Override public float preferredHeight() { return 16; }

    @Override protected void draw(UiContext ui) {
        float ph = 16, py = y + (h - ph) / 2, lift = hover * 0.6f - press * 0.6f;
        int accent = ui.accent() | 0xFF000000;
        if (primary) {
            Glass.glow(ui.g(), x, py, w, ph, 5, ui.c(Glass.withAlpha(ui.accent(), (int) (40 + 50 * hover))));
            Glass.gradient(ui.g(), x, py - lift, w, ph, ph / 2, ui.c(Glass.lerp(accent, 0xFFFFFFFF, 0.18f + 0.12f * hover)), ui.c(accent));
            ui.centered(label, x + w / 2, py + 4 - lift, UiContext.INK);
        } else {
            Glass.rect(ui.g(), x, py - lift, w, ph, ph / 2, ui.c(Glass.lerp(0x24FFFFFF, 0x3AFFFFFF, hover)));
            Glass.outline(ui.g(), x, py - lift, w, ph, ph / 2, ui.c(Glass.lerp(0x3CFFFFFF, 0x90FFFFFF, hover)), ui.c(0x10FFFFFF));
            ui.centered(label, x + w / 2, py + 4 - lift, UiContext.TEXT);
        }
    }

    @Override public boolean mouseClicked(double mx, double my) {
        press = 1;
        action.run();
        return true;
    }
}
