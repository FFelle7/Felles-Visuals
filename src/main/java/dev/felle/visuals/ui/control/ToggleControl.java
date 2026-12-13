package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;

/** iOS-style switch: the knob glides and the track fills with the page accent. */
public final class ToggleControl extends GlassControl {
    private final BooleanSupplier get;
    private final Consumer<Boolean> set;
    private float on = -1;

    public ToggleControl(BooleanSupplier get, Consumer<Boolean> set) {
        this.get = get;
        this.set = set;
    }

    public boolean value() { return get.getAsBoolean(); }

    @Override public float preferredWidth(Font font) { return 26; }

    @Override protected void draw(UiContext ui) {
        boolean value = get.getAsBoolean();
        on = on < 0 ? (value ? 1 : 0) : Glass.approach(on, value ? 1 : 0, ui.dt(), 18f);
        float th = 14, ty = y + (h - th) / 2;
        int off = Glass.lerp(0x30FFFFFF, 0x44FFFFFF, hover);
        int track = Glass.lerp(off, ui.accent() | 0xFF000000, on);
        if (on > 0.02f) Glass.glow(ui.g(), x, ty, w, th, 5, ui.c(Glass.withAlpha(ui.accent(), (int) (60 * on * (0.6f + 0.4f * hover)))));
        Glass.rect(ui.g(), x, ty, w, th, th / 2, ui.c(track));
        Glass.outline(ui.g(), x, ty, w, th, th / 2, ui.c(0x30FFFFFF), ui.c(0x10FFFFFF));
        float knob = 5f + press * 0.6f, cx = x + 7 + (w - 14) * on;
        Glass.circle(ui.g(), cx, ty + th / 2 + 0.6f, knob + 0.8f, ui.c(0x40000000));
        Glass.circle(ui.g(), cx, ty + th / 2, knob, ui.c(0xFFFFFFFF));
    }

    @Override public boolean mouseClicked(double mx, double my) {
        set.accept(!get.getAsBoolean());
        press = 1;
        return true;
    }
}
