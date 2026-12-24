package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.Motion;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;

/** A pill of choices with a frosted selection that slides to the chosen option. */
public final class SegmentedControl<T> extends GlassControl {
    private static final float PAD = 7, TIGHT_PAD = 3;
    private final List<T> options;
    private final Function<T, String> label;
    private final Supplier<T> get;
    private final Consumer<T> set;
    private float selX = Float.NaN, selW;
    private float[] segmentStart = new float[0], segmentWidth = new float[0];

    public SegmentedControl(List<T> options, Function<T, String> label, Supplier<T> get, Consumer<T> set) {
        this.options = List.copyOf(options);
        this.label = label;
        this.get = get;
        this.set = set;
    }

    @Override public float preferredWidth(Font font) {
        float total = 4;
        for (T option : options) total += font.width(label.apply(option)) + PAD * 2;
        return total;
    }

    @Override public float minimumWidth(Font font) { return preferredWidth(font) - options.size() * 2 * (PAD - TIGHT_PAD); }

    @Override public float preferredHeight() { return 16; }

    /**
     * Tight pills lose padding first and only then letters. The rounded ends take 2 units each and never shrink, so
     * the last choice stays inside.
     */
    private void measure(Font font) {
        if (segmentStart.length != options.size()) { segmentStart = new float[options.size()]; segmentWidth = new float[options.size()]; }
        float words = 0, inner = w - 4;
        for (int i = 0; i < options.size(); i++) words += segmentWidth[i] = font.width(label.apply(options.get(i)));
        float pad = Math.min(PAD * 2, (inner - words) / options.size());
        float squeeze = pad < 2 ? Math.max(0, inner - 2 * options.size()) / Math.max(1, words) : 1;
        pad = Math.max(2, pad);
        float cursor = x + 2;
        for (int i = 0; i < options.size(); i++) {
            segmentStart[i] = cursor;
            cursor += segmentWidth[i] = segmentWidth[i] * squeeze + pad;
        }
    }

    @Override protected void draw(UiContext ui) {
        float ph = 16, py = y + (h - ph) / 2;
        measure(ui.font());
        Glass.rect(ui.g(), x, py, w, ph, ph / 2, ui.c(0x24FFFFFF));
        Glass.outline(ui.g(), x, py, w, ph, ph / 2, ui.c(0x22FFFFFF), ui.c(0x0CFFFFFF));
        T current = get.get();
        int chosen = options.indexOf(current);
        float targetX = chosen < 0 ? x + 2 : segmentStart[chosen], targetW = chosen < 0 ? 0 : segmentWidth[chosen];
        if (Float.isNaN(selX)) { selX = targetX; selW = targetW; }
        selX = Glass.approach(selX, targetX, ui.dt(), Motion.GLIDE);
        selW = Glass.approach(selW, targetW, ui.dt(), Motion.GLIDE);
        Glass.glow(ui.g(), selX, py + 2, selW, ph - 4, 4, ui.c(0x30000000));
        Glass.gradient(ui.g(), selX, py + 2, selW, ph - 4, (ph - 4) / 2, ui.c(0xF4FFFFFF), ui.c(0xE6E4EBF8));
        for (int i = 0; i < options.size(); i++) {
            T option = options.get(i);
            String text = label.apply(option);
            float cursor = segmentStart[i], segment = segmentWidth[i];
            boolean selected = option.equals(current);
            boolean hovered = ui.interactive() && ui.mouseX() >= cursor && ui.mouseX() < cursor + segment && contains(ui.mouseX(), ui.mouseY());
            int color = selected ? UiContext.INK : hovered ? UiContext.TEXT : UiContext.TEXT_DIM;
            ui.centered(ui.fit(text, segment - 1), cursor + segment / 2, py + 4, color);
        }
    }

    @Override public boolean step(int direction) {
        set.accept(options.get(Math.floorMod(options.indexOf(get.get()) + direction, options.size())));
        return true;
    }

    @Override public boolean press() { return step(1); }

    @Override public boolean mouseClicked(double mx, double my) {
        for (int i = 0; i < options.size(); i++) {
            if (mx >= segmentStart[i] && mx < segmentStart[i] + segmentWidth[i]) {
                set.accept(options.get(i));
                press = 1;
                break;
            }
        }
        return true;
    }
}
