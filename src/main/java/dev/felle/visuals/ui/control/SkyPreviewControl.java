package dev.felle.visuals.ui.control;

import dev.felle.visuals.SkyStyle;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.sky.SkyThumbnails;
import dev.felle.visuals.sky.SkyThumbnails.Moment;
import dev.felle.visuals.ui.Glass;
import net.minecraft.client.gui.Font;

/**
 * A strip of pictures of the selected sky style, drawn by the real sky shader. Skies that follow world time show
 * three: day, golden hour and night. Fixed skies look the same at every hour, so they show one wide picture.
 * Meant for a row with an empty label, which gives it the full card width.
 */
public final class SkyPreviewControl extends GlassControl {
    private static final float TILE_H = 128, GAP = 5, RADIUS = 8;
    private static final Moment[] TIMES = {Moment.DAY, Moment.GOLDEN_HOUR, Moment.NIGHT};
    private static final float[] HOURS = {12, 17.5f, 0};
    private final SkySettings settings;

    public SkyPreviewControl(SkySettings settings) { this.settings = settings; }

    @Override public float preferredWidth(Font font) { return 10_000; }

    @Override public float preferredHeight() { return TILE_H; }

    @Override protected void draw(UiContext ui) {
        SkyStyle current = settings.style;
        if (current.fixedLook()) {
            tile(ui, 0, current, Moment.FIXED, x, y, w, caption(current));
            return;
        }
        float tw = (w - GAP * (TIMES.length - 1)) / TIMES.length;
        for (int i = 0; i < TIMES.length; i++) tile(ui, i, current, TIMES[i], x + i * (tw + GAP), y, tw, TIMES[i].label);
    }

    private void tile(UiContext ui, int slot, SkyStyle sky, Moment moment, float tx, float ty, float tw, String label) {
        int ix = Math.round(tx), iy = Math.round(ty), iw = Math.round(tw), ih = Math.round(TILE_H);
        boolean drawn = SkyThumbnails.draw(ui.g(), slot, sky, moment, ix, iy, iw, ih, ui.fade());
        if (!drawn) {
            Glass.rect(ui.g(), tx, ty, tw, TILE_H, RADIUS, ui.c(0x220A0C14));
            ui.centered("Drawing…", tx + tw / 2, ty + TILE_H / 2 - 4, UiContext.TEXT_FAINT);
        }
        // A soft shade under the caption keeps it readable on a bright day sky.
        Glass.gradient(ui.g(), tx, ty + TILE_H - 16, tw, 16, 0, ui.c(0x00000000), ui.c(0x8A000000));
        ui.text(ui.fit(label, tw - 12), tx + 6, ty + TILE_H - 12, UiContext.TEXT);
        boolean active = settings.fixedTime && !sky.fixedLook() && settings.skyHour == HOURS[slot];
        Glass.outline(ui.g(), tx, ty, tw, TILE_H, RADIUS,
                ui.c(active ? Glass.withAlpha(ui.accent(), 0xE0) : 0x45FFFFFF), ui.c(0x1AFFFFFF));
        if (active) Glass.circle(ui.g(), tx + tw - 9, ty + 9, 3, ui.c(0xFF000000 | ui.accent()));
    }

    @Override public boolean mouseClicked(double mx, double my) {
        if (settings.style.fixedLook() || settings.style.nightOnly()) return false;
        float width = (w - GAP * (TIMES.length - 1)) / TIMES.length;
        int tile = (int) ((mx - x) / (width + GAP));
        if (tile >= HOURS.length || mx >= x + tile * (width + GAP) + width) return false;
        settings.skyHour = HOURS[tile];
        settings.fixedTime = true;
        return true;
    }

    /** What a fixed sky looks like across the day, in a few words. */
    static String caption(SkyStyle sky) {
        return sky.label + " · always night";
    }
}
