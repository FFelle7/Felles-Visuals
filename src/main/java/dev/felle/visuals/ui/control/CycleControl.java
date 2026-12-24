package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;

/** Compact chooser for longer lists: ‹ value ›. Clicking the left half goes back, the right half forward. */
public final class CycleControl<T> extends GlassControl {
    private final Supplier<List<T>> options;
    private final Function<T, String> label;
    private final Supplier<T> get;
    private final Consumer<T> set;
    private float nudge;

    public CycleControl(List<T> options, Function<T, String> label, Supplier<T> get, Consumer<T> set) {
        this(constant(List.copyOf(options)), label, get, set);
    }

    /** For lists that change while the screen is open (e.g. saved presets). */
    public CycleControl(Supplier<List<T>> options, Function<T, String> label, Supplier<T> get, Consumer<T> set) {
        this.options = options;
        this.label = label;
        this.get = get;
        this.set = set;
    }

    @Override public float preferredWidth(Font font) {
        float widest = 0;
        for (T option : options.get()) widest = Math.max(widest, font.width(label.apply(option)));
        return widest + 40;
    }

    @Override public float minimumWidth(Font font) { return preferredWidth(font) - 5; }

    private static <T> Supplier<List<T>> constant(List<T> list) { return () -> list; }

    @Override public float preferredHeight() { return 16; }

    @Override protected void draw(UiContext ui) {
        float ph = 16, py = y + (h - ph) / 2;
        nudge = Glass.approach(nudge, 0f, ui.dt(), 14f);
        Glass.rect(ui.g(), x, py, w, ph, ph / 2, ui.c(Glass.lerp(0x24FFFFFF, 0x34FFFFFF, hover)));
        Glass.outline(ui.g(), x, py, w, ph, ph / 2, ui.c(0x26FFFFFF), ui.c(0x0CFFFFFF));
        boolean left = ui.mouseX() < x + w / 2;
        int arrow = UiContext.TEXT_DIM, active = ui.accent() | 0xFF000000;
        Glass.image(ui.g(), Glass.ICON_LEFT, x + 4, py + 3, 10, 10, ui.c(hover > 0.5f && left ? active : arrow));
        Glass.image(ui.g(), Glass.ICON_RIGHT, x + w - 14, py + 3, 10, 10, ui.c(hover > 0.5f && !left ? active : arrow));
        String text = ui.fit(label.apply(get.get()), w - 34);
        ui.centered(text, x + w / 2 + nudge * 3, py + 4, UiContext.TEXT);
    }

    @Override public boolean press() { return step(1); }

    @Override public boolean mouseClicked(double mx, double my) { return step(mx < x + w / 2 ? -1 : 1); }

    @Override public boolean step(int step) {
        List<T> list = options.get();
        if (list.isEmpty()) return true;
        int index = Math.max(0, list.indexOf(get.get()));
        set.accept(list.get(Math.floorMod(index + step, list.size())));
        nudge = step;
        press = 1;
        return true;
    }
}
