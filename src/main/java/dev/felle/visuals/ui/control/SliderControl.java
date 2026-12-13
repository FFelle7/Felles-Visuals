package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.Font;

/** Value readout plus a thin accent track with a floating knob; drag anywhere on the track. */
public final class SliderControl extends GlassControl {
    private static final float VALUE_WIDTH = 46;
    private final double min, max, step;
    private final DoubleSupplier get;
    private final DoubleConsumer set;
    private final DoubleFunction<String> format;
    private float shown = Float.NaN, grab;
    private java.util.function.DoubleToIntFunction track;
    private boolean dragging;

    public SliderControl(double min, double max, double step, DoubleSupplier get, DoubleConsumer set, DoubleFunction<String> format) {
        this.min = min;
        this.max = max;
        this.step = step;
        this.get = get;
        this.set = set;
        this.format = format;
    }

    /** Paints the track with a colour per position (0..1), e.g. a rainbow for a hue picker. */
    public SliderControl track(java.util.function.DoubleToIntFunction colorAt) {
        this.track = colorAt;
        return this;
    }

    @Override public float preferredWidth(Font font) { return 150; }

    private float trackX() { return x + VALUE_WIDTH + 6; }
    private float trackW() { return Math.max(20, w - VALUE_WIDTH - 12); }

    @Override protected void draw(UiContext ui) {
        double value = Math.clamp(get.getAsDouble(), min, max);
        float t = (float) ((value - min) / (max - min));
        shown = Float.isNaN(shown) ? t : Glass.approach(shown, t, ui.dt(), 22f);
        grab = Glass.approach(grab, dragging ? 1f : 0f, ui.dt(), 16f);
        String readout = format.apply(value);
        ui.text(readout, x + VALUE_WIDTH - ui.font().width(readout), y + (h - 8) / 2, dragging ? UiContext.TEXT : UiContext.TEXT_DIM);
        float tx = trackX(), tw = trackW(), ty = y + h / 2 - 2;
        if (track != null) {
            int segments = 24;
            for (int i = 0; i < segments; i++)
                Glass.rect(ui.g(), tx + tw * i / segments, ty, tw / segments + 0.5f, 4, 0, ui.c(0xFF000000 | track.applyAsInt((i + 0.5) / segments)));
        } else Glass.rect(ui.g(), tx, ty, tw, 4, 2, ui.c(0x2EFFFFFF));
        if (track == null && shown > 0.001f) Glass.rect(ui.g(), tx, ty, Math.max(4, tw * shown), 4, 2, ui.c(ui.accent() | 0xFF000000));
        float knob = 5f + 1.2f * Math.max(hover, grab), cx = tx + tw * shown;
        Glass.glow(ui.g(), cx - knob, y + h / 2 - knob, knob * 2, knob * 2, 4, ui.c(Glass.withAlpha(ui.accent(), (int) (70 * grab))));
        Glass.circle(ui.g(), cx, y + h / 2 + 0.6f, knob + 0.8f, ui.c(0x40000000));
        Glass.circle(ui.g(), cx, y + h / 2, knob, ui.c(0xFFFFFFFF));
    }

    @Override public boolean mouseClicked(double mx, double my) {
        if (mx < trackX() - 6) return false;
        dragging = true;
        mouseDragged(mx, my);
        return true;
    }

    @Override public void mouseDragged(double mx, double my) {
        if (!dragging) return;
        double t = Math.clamp((mx - trackX()) / trackW(), 0, 1);
        double value = min + t * (max - min);
        value = Math.clamp(Math.round((value - min) / step) * step + min, min, max);
        set.accept(value);
    }

    @Override public void mouseReleased() { dragging = false; }
}
