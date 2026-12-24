package dev.felle.visuals.ui.lab;

import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;

/** A line of dim text in place of a control, e.g. what was read from a file. */
public final class InfoControl extends GlassControl {
    private final Supplier<String> text;

    public InfoControl(Supplier<String> text) { this.text = text; }

    @Override public float preferredWidth(Font font) { return font.width(text.get()) + 4; }

    @Override public float minimumWidth(Font font) { return Math.min(preferredWidth(font), 120); }

    private int count = 1;

    @Override public float preferredHeight() { return Math.max(14, count * 9 - 2); }

    /** A long answer takes more lines, and its row grows with it. */
    @Override protected void draw(UiContext ui) {
        String[] lines = dev.felle.visuals.ui.TextLines.of(ui.font(), text.get(), w, 9);
        count = lines.length;
        float ly = y + (h - count * 9 + 1) / 2;
        for (String line : lines) {
            ui.text(line, lines.length > 2 ? x : x + w - ui.font().width(line), ly, UiContext.TEXT_DIM);
            ly += 9;
        }
    }
}
