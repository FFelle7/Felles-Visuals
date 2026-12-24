package dev.felle.visuals.ui.control;

import dev.felle.visuals.ui.Glass;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.Identifier;

/** An illustrated row of mutually exclusive presets. */
public final class PresetCards<T> extends GlassControl {
    private static final float GAP = 7;
    private final List<T> choices;
    private final Function<T, String> label;
    private final Function<T, Identifier> icon;
    private final Supplier<T> selected;
    private final Consumer<T> select;

    public PresetCards(List<T> choices, Function<T, String> label, Function<T, Identifier> icon,
                       Supplier<T> selected, Consumer<T> select) {
        this.choices = List.copyOf(choices);
        this.label = label;
        this.icon = icon;
        this.selected = selected;
        this.select = select;
    }

    @Override public float preferredWidth(Font font) { return 600; }
    @Override public float preferredHeight() { return 76; }

    private float cardWidth() { return (w - GAP * (choices.size() - 1)) / choices.size(); }

    @Override protected void draw(UiContext ui) {
        float width = cardWidth();
        T active = selected.get();
        for (int i = 0; i < choices.size(); i++) {
            T choice = choices.get(i);
            float left = x + i * (width + GAP);
            boolean on = choice.equals(active);
            boolean over = ui.interactive() && contains(ui.mouseX(), ui.mouseY())
                    && ui.mouseX() >= left && ui.mouseX() < left + width;
            int edge = on ? Glass.withAlpha(ui.accent(), 0xD8) : 0x36FFFFFF;
            Glass.rect(ui.g(), left, y, width, h, UiContext.CARD_RADIUS, ui.c(on ? Glass.withAlpha(ui.accent(), 0x2C) : over ? 0x22FFFFFF : 0x10FFFFFF));
            Glass.outline(ui.g(), left, y, width, h, UiContext.CARD_RADIUS, ui.c(edge), ui.c(0x18FFFFFF));
            float center = left + width / 2;
            Glass.image(ui.g(), icon.apply(choice), center - 11, y + 14, 22, 22, ui.c(on ? 0xFF000000 | ui.accent() : UiContext.TEXT_DIM));
            String[] name = dev.felle.visuals.ui.TextLines.of(ui.font(), label.apply(choice), width - 2, 2);
            float line = name.length > 1 ? y + 46 : y + 49;
            for (String part : name) { ui.centered(part, center, line, UiContext.TEXT); line += 10; }
            if (on) Glass.circle(ui.g(), left + width - 8, y + 8, 2.5f, ui.c(0xFF000000 | ui.accent()));
        }
    }

    @Override public boolean step(int direction) {
        select.accept(choices.get(Math.floorMod(choices.indexOf(selected.get()) + direction, choices.size())));
        return true;
    }

    @Override public boolean press() { return step(1); }

    @Override public boolean mouseClicked(double mx, double my) {
        float width = cardWidth();
        for (int i = 0; i < choices.size(); i++) {
            float left = x + i * (width + GAP);
            if (mx >= left && mx < left + width) {
                select.accept(choices.get(i));
                return true;
            }
        }
        return false;
    }
}
