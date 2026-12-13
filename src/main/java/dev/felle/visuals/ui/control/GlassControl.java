package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import net.minecraft.client.gui.Font;

/** A hub control. The screen positions it every frame (GUI units), then draws and routes input to it. */
public abstract class GlassControl {
    public float x, y, w, h;
    protected float hover, press;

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

    public float preferredHeight() { return 14; }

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
