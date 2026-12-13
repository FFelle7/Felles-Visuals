package dev.felle.visuals.ui.lab;

import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** A text box in a lab row: the shell places the vanilla edit box over the row and shows it while the row is visible. */
public final class TextFieldControl extends GlassControl {
    private final EditBox box;
    private final float width;

    public TextFieldControl(Font font, String hint, int maxLength, float width) {
        this.width = width;
        box = new EditBox(font, 0, 0, Math.round(width), 14, Component.literal(hint));
        box.setMaxLength(maxLength);
        box.setHint(Component.literal(hint));
    }

    public EditBox box() { return box; }

    public String value() { return box.getValue(); }

    public void clear() { box.setValue(""); }

    @Override public float preferredWidth(Font font) { return width; }

    @Override protected void draw(UiContext ui) {
        box.setX(Math.round(x));
        box.setY(Math.round(y + (h - 14) / 2f));
        box.setWidth(Math.round(w));
    }
}
