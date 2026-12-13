package dev.felle.visuals.ui.control;

import dev.felle.visuals.SkySettings;
import dev.felle.visuals.motion.MotionBlur;
import dev.felle.visuals.pvp.ArenaStyle;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.weather.WeatherMode;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** One texture per gallery, captured in the development world. No extra world passes in menus. */
public final class SceneGallery<T> extends GlassControl {
    private static final int TILE = 360, GAP = 5;
    private final Identifier atlas;
    private final int across;
    private final List<T> choices;
    private final Function<T, String> label;
    private final Supplier<T> selected;
    private final Consumer<T> set;

    public static SceneGallery<ArenaStyle> ground(SkySettings s) {
        return new SceneGallery<>("ground", 4, List.of(
            ArenaStyle.BOREALIS, ArenaStyle.KINTSUGI, ArenaStyle.DARK_WATER, ArenaStyle.GLASS_MIRROR,
            ArenaStyle.FROZEN_LAKE, ArenaStyle.SAKURA_WATER, ArenaStyle.CLOUD, ArenaStyle.OPEN_SKY,
            ArenaStyle.GILDED_CLOUDS, ArenaStyle.GOLDEN_RINGS, ArenaStyle.LOTUS, ArenaStyle.DUNES),
            style -> style.label, () -> s.arenaStyle, style -> s.arenaStyle = style);
    }

    public static SceneGallery<WeatherMode> weather(SkySettings s) {
        return new SceneGallery<>("weather", 3, List.of(WeatherMode.WORLD, WeatherMode.CLEAR, WeatherMode.RAIN,
            WeatherMode.SNOW, WeatherMode.THUNDER, WeatherMode.BLIZZARD),
            mode -> mode == WeatherMode.THUNDER ? "Storm" : mode.label, () -> s.weather, mode -> s.weather = mode);
    }

    /** Same turn at 200 degrees/s in each tile. */
    public static SceneGallery<String> motion(MotionBlur.Config config) {
        return new SceneGallery<>("motion", 3, MotionBlur.CARDS, Function.identity(),
            () -> config.enabled ? config.preset : null, name -> {
                var preset = MotionBlur.preset(name);
                if (preset == null) return;
                preset.applyTo(config);
                config.enabled = true;
                MotionBlur.save();
            });
    }

    private SceneGallery(String name, int across, List<T> choices, Function<T, String> label,
                         Supplier<T> selected, Consumer<T> set) {
        this.atlas = Identifier.fromNamespaceAndPath("fellesvisuals", "textures/gui/" + name + "_gallery.png");
        this.across = across;
        this.choices = choices;
        this.label = label;
        this.selected = selected;
        this.set = set;
    }

    @Override public float preferredWidth(Font font) { return 600; }
    @Override public float preferredHeight() { return choices.size() == 6 ? 92 : 176; }

    private int columns() { return w >= 390 ? 6 : choices.size() == 6 ? 3 : 4; }
    private float stepX() { return (w + GAP) / columns(); }
    private float stepY() { return (h + GAP) / (choices.size() / columns()); }

    private int index(double mx, double my) {
        if (!contains(mx, my)) return -1;
        int col = (int) ((mx - x) / stepX()), row = (int) ((my - y) / stepY());
        if (mx - x - col * stepX() >= stepX() - GAP || my - y - row * stepY() >= stepY() - GAP) return -1;
        return row * columns() + col;
    }

    @Override protected void draw(UiContext ui) {
        var g = ui.g();
        int cols = columns(), over = ui.interactive() ? index(ui.mouseX(), ui.mouseY()) : -1;
        int width = Math.round(stepX() - GAP), height = Math.round(stepY() - GAP);
        for (int i = 0; i < choices.size(); i++) {
            T choice = choices.get(i);
            int left = Math.round(x + i % cols * stepX()), top = Math.round(y + i / cols * stepY());
            boolean on = choice.equals(selected.get());
            int accent = 0xFF000000 | ui.accent();
            int border = on ? accent : i == over ? 0xA0FFFFFF : 0x2CFFFFFF;
            if (on) Glass.glow(g, left, top, width, height, 5, ui.c(Glass.fade(accent, 0.45f)));
            Glass.rect(g, left, top, width, height, 5, ui.c(0xBE0B101A));
            int pad = 3, iw = width - pad * 2, ih = height - pad * 2;
            if (iw <= 0 || ih <= 0) continue;
            float scale = (on || over == i ? 0.93f : 0.99f) * TILE / Math.max(iw, ih);
            int sw = Math.round(scale * iw), sh = Math.round(scale * ih);
            int u = i % across * TILE + (TILE - sw) / 2;
            int v = i / across * TILE + (TILE - sh) / 2;
            g.blit(RenderPipelines.GUI_TEXTURED, atlas, left + pad, top + pad, u, v, iw, ih, sw, sh,
                across * TILE, choices.size() / across * TILE, ui.c(on || i == over ? 0xFFFFFFFF : 0xFFDDDFEA));
            g.fillGradient(left + pad, top + height - Math.min(ih, 33), left + width - pad, top + height - pad,
                ui.c(0x0008101E), ui.c(0xFA050916));
            Glass.outline(g, left, top, width, height, 5, ui.c(border), ui.c(border));
            String title = label.apply(choice);
            float size = Math.min(1, (width - 10f) / ui.font().width(title));
            g.pose().pushMatrix();
            g.pose().translate(left + width / 2f, top + height - 14);
            g.pose().scale(size, size);
            ui.centered(title, 0, 0, 0xFFFFFFFF);
            g.pose().popMatrix();
            if (on) {
                Glass.circle(g, left + width - 10, top + 10, 4.5f, ui.c(0xED060E1C));
                Glass.circle(g, left + width - 10, top + 10, 2.7f, ui.c(accent));
            }
        }
    }

    @Override public boolean mouseClicked(double mx, double my) {
        int index = index(mx, my);
        if (index < 0 || index >= choices.size()) return false;
        set.accept(choices.get(index));
        return true;
    }
}
