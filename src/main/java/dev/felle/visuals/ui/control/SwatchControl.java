package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.Font;

/** Colour theme swatches: accent disc with the text colour as a centre dot; the chosen one gets a halo ring. */
public final class SwatchControl extends GlassControl {
    private static final float SIZE = 12, GAP = 5;
    private final int[][] themes; // {textRgb, accentRgb}
    private final IntSupplier selected;
    private final IntConsumer select;

    public SwatchControl(int[][] themes, IntSupplier selected, IntConsumer select) {
        this.themes = themes;
        this.selected = selected;
        this.select = select;
    }

    @Override public float preferredWidth(Font font) { return themes.length * (SIZE + GAP) - GAP + 4; }

    @Override protected void draw(UiContext ui) {
        int chosen = selected.getAsInt();
        float cy = y + h / 2;
        for (int i = 0; i < themes.length; i++) {
            float cx = x + 2 + SIZE / 2 + i * (SIZE + GAP);
            boolean hovered = ui.interactive() && Math.abs(ui.mouseX() - cx) <= SIZE / 2 + 1 && Math.abs(ui.mouseY() - cy) <= SIZE / 2 + 1;
            float r = SIZE / 2 + (hovered ? 0.8f : 0);
            if (i == chosen) Glass.circle(ui.g(), cx, cy, r + 2.4f, ui.c(0xE6FFFFFF));
            if (i == chosen) Glass.circle(ui.g(), cx, cy, r + 1.2f, ui.c(0xFF0E0F10));
            Glass.circle(ui.g(), cx, cy, r, ui.c(0xFF000000 | themes[i][1]));
            Glass.circle(ui.g(), cx, cy, r * 0.32f, ui.c(0xFF000000 | themes[i][0]));
        }
    }

    @Override public boolean mouseClicked(double mx, double my) {
        int index = (int) Math.floor((mx - x - 2 + GAP / 2) / (SIZE + GAP));
        if (index >= 0 && index < themes.length) select.accept(index);
        return true;
    }
}
