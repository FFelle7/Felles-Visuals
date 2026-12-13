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

    @Override protected void draw(UiContext ui) {
        String value = ui.fit(text.get(), w);
        ui.text(value, x + w - ui.font().width(value), y + (h - 8) / 2f, UiContext.TEXT_DIM);
    }
}
