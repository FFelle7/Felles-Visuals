package dev.felle.visuals.ui.lab;

import dev.felle.visuals.cosmetics.hat.HatFormats;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import dev.felle.visuals.cosmetics.hat.Hats;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;

/** Hat tiles in a grid, the worn one lit in the accent colour, and a last tile that uploads a model. */
final class HatGalleryControl extends GlassControl {
    private static final int COLUMNS = 3;
    private static final float TILE_H = 30, GAP = 5;
    private final Supplier<String> selected;
    private final Consumer<String> select;
    private final Runnable upload;
    private float[] lit = new float[0];

    HatGalleryControl(Supplier<String> selected, Consumer<String> select, Runnable upload) {
        this.selected = selected;
        this.select = select;
        this.upload = upload;
    }

    @Override public float preferredWidth(Font font) { return 240; }

    @Override public float preferredHeight() {
        int tiles = Hats.all().size() + 1;
        int rows = (tiles + COLUMNS - 1) / COLUMNS;
        return rows * TILE_H + (rows - 1) * GAP;
    }

    private float tileW() { return (w - GAP * (COLUMNS - 1)) / COLUMNS; }

    @Override protected void draw(UiContext ui) {
        List<String> hats = Hats.all();
        if (lit.length != hats.size()) lit = new float[hats.size()];
        float tw = tileW();
        for (int i = 0; i <= hats.size(); i++) {
            float tx = x + (i % COLUMNS) * (tw + GAP), ty = y + (i / COLUMNS) * (TILE_H + GAP);
            boolean over = ui.interactive() && ui.mouseX() >= tx && ui.mouseX() < tx + tw && ui.mouseY() >= ty && ui.mouseY() < ty + TILE_H;
            if (i == hats.size()) { drawUpload(ui, tx, ty, tw, over); continue; }
            String id = hats.get(i);
            lit[i] = Glass.approach(lit[i], id.equals(selected.get()) ? 1f : 0f, ui.dt(), 12f);
            int accent = ui.accent();
            Glass.rect(ui.g(), tx, ty, tw, TILE_H, 9, ui.c(Glass.lerp(over ? 0x26FFFFFF : 0x16FFFFFF, Glass.withAlpha(accent, 0x40), lit[i])));
            Glass.outline(ui.g(), tx, ty, tw, TILE_H, 9, ui.c(Glass.lerp(0x24FFFFFF, Glass.withAlpha(accent, 0xC0), lit[i])), ui.c(0x0AFFFFFF));
            if (lit[i] > 0.01f) Glass.glow(ui.g(), tx, ty, tw, TILE_H, 6, ui.c(Glass.withAlpha(accent, Math.round(40 * lit[i]))));
            boolean builtIn = HatSettings.builtIn(id);
            int dot = HatSettings.recolourable(id) ? 0xFF000000 | Hats.settings().color(id)
                : HatSettings.GOLD_HORNS.equals(id) ? 0xFFF2C14E : HatSettings.SILVER_HORNS.equals(id) ? 0xFFE6EAF0 : 0xFFB0B2B6;
            Glass.circle(ui.g(), tx + 11, ty + TILE_H / 2, 3.5f, ui.c(dot));
            ui.text(ui.fit(Hats.name(id), tw - 24), tx + 20, ty + 6, UiContext.TEXT);
            ui.text(ui.fit(builtIn ? "Built-in" : HatFormats.label(id), tw - 24), tx + 20, ty + 17, UiContext.TEXT_FAINT);
        }
    }

    private void drawUpload(UiContext ui, float tx, float ty, float tw, boolean over) {
        Glass.rect(ui.g(), tx, ty, tw, TILE_H, 9, ui.c(over ? 0x22FFFFFF : 0x0CFFFFFF));
        Glass.outline(ui.g(), tx, ty, tw, TILE_H, 9, ui.c(over ? 0x60FFFFFF : 0x30FFFFFF), ui.c(0x10FFFFFF));
        ui.centered("+ Upload", tx + tw / 2, ty + 6, over ? UiContext.TEXT : UiContext.TEXT_DIM);
        ui.centered(ui.fit("your own model", tw - 6), tx + tw / 2, ty + 17, UiContext.TEXT_FAINT);
    }

    @Override public boolean mouseClicked(double mx, double my) {
        List<String> hats = Hats.all();
        float tw = tileW();
        int column = (int) ((mx - x) / (tw + GAP)), row = (int) ((my - y) / (TILE_H + GAP));
        if (column < 0 || column >= COLUMNS || mx - x - column * (tw + GAP) > tw || my - y - row * (TILE_H + GAP) > TILE_H) return true;
        int index = row * COLUMNS + column;
        press = 1;
        if (index == hats.size()) upload.run();
        else if (index < hats.size()) select.accept(hats.get(index));
        return true;
    }
}
