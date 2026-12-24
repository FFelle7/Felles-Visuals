package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.HubLook;
import dev.felle.visuals.ui.Motion;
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
        on = on < 0 ? (value ? 1 : 0) : Motion.settle(on, value ? 1 : 0, ui.dt(), 16f);
        float th = 14, ty = y + (h - th) / 2;
        paint(ui, x, ty, on, hover, press);
    }

    /** The one switch every screen draws, 26 x 14: {@code on} glides from 0 to 1. */
    public static void paint(UiContext ui, float x, float y, float on, float hover, float press) {
        int lit = HubLook.get().accent(UiContext.ON) | 0xFF000000;
        int track = Glass.lerp(Glass.lerp(UiContext.OFF, 0xFF667084, hover), Glass.lerp(lit, 0xFFFFFFFF, .18f * hover), on);
        Glass.rect(ui.g(), x, y, 26, 14, 7, ui.c(track));
        if (hover > .01f) Glass.outline(ui.g(), x, y, 26, 14, 7, ui.c(Glass.withAlpha(0xFFFFFF, Math.round(110 * hover))), ui.c(Glass.withAlpha(0xFFFFFF, Math.round(50 * hover))));
        // A dark knob on the bright track and a light one on the dark track: the state reads without the color.
        // It stretches along the way and is round again when it arrives.
        float knob = 10 + press * .8f, reach = 5 * 4 * on * (1 - on), wide = knob + reach;
        Glass.rect(ui.g(), x + 7 + 12 * on - wide / 2, y + 7 - knob / 2, wide, knob, knob / 2, ui.c(Glass.lerp(0xFFE6EBF4, 0xFF162A2C, on)));
    }

    @Override public boolean mouseClicked(double mx, double my) {
        set.accept(!get.getAsBoolean());
        press = 1;
        return true;
    }
}
