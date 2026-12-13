package dev.felle.visuals.motion;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;

/**
 * The motion response curve: how much blur each camera speed gets. Drag a point up or down; the line between
 * points is the same smooth blend the game uses.
 */
final class CurveControl extends GlassControl {
    private static final float PAD_X = 12, LABEL_H = 11;
    private final Supplier<float[]> curve;
    private final Runnable changed;
    private int dragging = -1;

    CurveControl(Supplier<float[]> curve, Runnable changed) {
        this.curve = curve;
        this.changed = changed;
    }

    @Override public float preferredWidth(Font font) { return 240; }

    @Override public float preferredHeight() { return 74; }

    private float pointX(int i) { return x + PAD_X + (w - 2 * PAD_X) * i / 4f; }

    private float plotTop() { return y + 4; }

    private float plotHeight() { return h - 8 - LABEL_H; }

    @Override protected void draw(UiContext ui) {
        float[] c = curve.get();
        float top = plotTop(), ph = plotHeight();
        Glass.rect(ui.g(), x, y, w, h - LABEL_H, 8, ui.c(0x14FFFFFF));
        for (int i = 1; i < 4; i++) Glass.rect(ui.g(), x + 6, top + ph * i / 4f, w - 12, 1f / Glass.scale(), 0, ui.c(0x10FFFFFF));
        // The curve itself: dense dots along the same blend the game evaluates.
        int accent = ui.accent();
        for (int k = 0; k <= 80; k++) {
            float speed = MotionBlur.CURVE_SPEEDS[4] * k / 80f;
            float px = curveX(speed), py = top + ph * (1f - MotionBlur.curveAt(c, speed));
            Glass.circle(ui.g(), px, py, 1.2f, ui.c(Glass.withAlpha(accent, 0xD0)));
        }
        for (int i = 0; i < 5; i++) {
            float px = pointX(i), py = top + ph * (1f - c[i]);
            boolean hot = dragging == i || ui.interactive() && Math.abs(ui.mouseX() - px) < 8 && Math.abs(ui.mouseY() - py) < 8;
            Glass.glow(ui.g(), px - 6, py - 6, 12, 12, 4, ui.c(Glass.withAlpha(accent, hot ? 120 : 50)));
            Glass.circle(ui.g(), px, py, hot ? 4.2f : 3.4f, ui.c(0xFFF4F6FA));
            ui.centered(MotionBlur.CURVE_LABELS[i], px, y + h - LABEL_H + 2, UiContext.TEXT_FAINT);
        }
    }

    /** The point positions are evenly spaced; speeds between them map linearly within each span. */
    private float curveX(float speed) {
        float[] s = MotionBlur.CURVE_SPEEDS;
        for (int i = 0; i + 1 < s.length; i++) {
            if (speed <= s[i + 1]) return pointX(i) + (pointX(i + 1) - pointX(i)) * (speed - s[i]) / (s[i + 1] - s[i]);
        }
        return pointX(4);
    }

    @Override public boolean mouseClicked(double mx, double my) {
        int nearest = 0;
        for (int i = 1; i < 5; i++) if (Math.abs(mx - pointX(i)) < Math.abs(mx - pointX(nearest))) nearest = i;
        dragging = nearest;
        press = 1;
        mouseDragged(mx, my);
        return true;
    }

    @Override public void mouseDragged(double mx, double my) {
        if (dragging < 0) return;
        float[] c = curve.get();
        c[dragging] = Math.clamp(1f - (float) (my - plotTop()) / plotHeight(), 0f, 1f);
        changed.run();
    }

    @Override public void mouseReleased() { dragging = -1; }
}
