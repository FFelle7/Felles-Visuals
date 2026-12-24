package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import net.minecraft.client.gui.Font;

/** A hub control. The screen positions it every frame (GUI units), then draws and routes input to it. */
public abstract class GlassControl {
    public float x, y, w, h;
    protected float hover, press;
    /** The keyboard is on this control's row. */
    public boolean focused;

    public final GlassControl at(float x, float y, float w, float h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        return this;
    }

    public boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    /** Natural width for its content; the row aligns the control to the right. */
    public abstract float preferredWidth(Font font);

    /** The least width that still shows everything; a row gives the control its own line before going below it. */
    public float minimumWidth(Font font) { return preferredWidth(font); }

    public float preferredHeight() { return 14; }

    /** The height for a row this wide; more for a control that wraps its text. */
    public float preferredHeight(Font font, float width) { return preferredHeight(); }

    /** Help for the part of the control in use, shown instead of its row's; empty when there is none. */
    public String hint() { return ""; }

    /** Left or right arrow while the keyboard is on this control; true when it changed something or could have. */
    public boolean step(int direction) { return false; }

    /** Enter while the keyboard is on this control. */
    public boolean press() {
        boolean taken = mouseClicked(x + w / 2, y + h / 2);
        mouseReleased();
        return taken;
    }

    public void render(UiContext ui) {
        hover = Glass.approach(hover, ui.interactive() && contains(ui.mouseX(), ui.mouseY()) ? 1f : 0f, ui.dt(), 16f);
        press = Glass.approach(press, 0f, ui.dt(), 10f);
        draw(ui);
    }

    protected abstract void draw(UiContext ui);

    /** Returns true when the click was consumed; the control then receives drags until release. */
    public boolean mouseClicked(double mx, double my) { return false; }

    public void mouseDragged(double mx, double my) {}

    public void mouseReleased() {}
}
