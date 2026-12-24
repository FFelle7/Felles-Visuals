package dev.felle.visuals.menu;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

/** A frosted main-menu button. GLASS is the regular one, PRIMARY carries the scene accent, CHIP is a small pill. */
public final class MenuButton extends GlassControl {
    public enum Style { GLASS, PRIMARY, CHIP }

    private final Supplier<String> label;
    private final Identifier icon;
    private final Style style;
    private final Runnable action;
    private final BooleanSupplier active;

    public MenuButton(Supplier<String> label, Identifier icon, Style style, BooleanSupplier active, Runnable action) {
        this.label = label;
        this.icon = icon;
        this.style = style;
        this.active = active;
        this.action = action;
    }

    public MenuButton(String label, Style style, Runnable action) { this(() -> label, null, style, () -> true, action); }

    public static MenuButton icon(Identifier icon, Runnable action) { return new MenuButton(() -> "", icon, Style.CHIP, () -> true, action); }

    public boolean enabled() { return active.getAsBoolean(); }

    @Override public float preferredWidth(Font font) {
        String text = label.get();
        return text.isEmpty() ? h : font.width(text) + (icon != null ? 30 : 20);
    }

    @Override protected void draw(UiContext ui) {
        switch (MenuSettings.get().buttonStyle) {
            case SOLID -> drawFlat(ui, false);
            case OUTLINED -> drawFlat(ui, true);
            case DEFAULT -> drawDefault(ui);
            default -> drawGlass(ui);
        }
    }

    private static final Identifier BUTTON = Identifier.withDefaultNamespace("widget/button"),
        BUTTON_HIGHLIGHTED = Identifier.withDefaultNamespace("widget/button_highlighted"),
        BUTTON_DISABLED = Identifier.withDefaultNamespace("widget/button_disabled");

    /** Minecraft's own button: its stone sprite, and a white label with a shadow (grey when disabled). */
    private void drawDefault(UiContext ui) {
        boolean on = active.getAsBoolean();
        Identifier sprite = !on ? BUTTON_DISABLED : hover > 0.5f ? BUTTON_HIGHLIGHTED : BUTTON;
        int bx = Math.round(x), by = Math.round(y), bw = Math.round(w), bh = Math.round(h);
        ui.g().blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, sprite, bx, by, bw, bh, ui.c(0xFFFFFFFF));
        int color = ui.c(on ? 0xFFFFFFFF : 0xFFA0A0A0);
        String text = label.get();
        if (text.isEmpty() && icon != null) {
            float iconSize = Math.min(10, h - 8);
            Glass.image(ui.g(), icon, x + (w - iconSize) / 2, y + (h - iconSize) / 2, iconSize, iconSize, color);
            return;
        }
        String fitted = ui.fit(text, w - 8);
        ui.g().text(ui.font(), fitted, Math.round(x + (w - ui.font().width(fitted)) / 2), by + (bh - 8) / 2, color, true);
    }

    /**
     * Solid: dark, nearly opaque buttons with a soft shadow and no edge; the primary one a lighter grey. Outlined:
     * translucent glass with a thin bright edge and a faint highlight along the top; the primary one brighter glass.
     */
    private void drawFlat(UiContext ui, boolean outlined) {
        boolean on = active.getAsBoolean();
        float hv = on ? hover : 0, r = style == Style.CHIP ? h / 2 : Math.min(8, h / 2.6f);
        float by = y - (hv * 0.5f - press * 0.5f);
        boolean primary = style == Style.PRIMARY;
        var g = ui.g();
        if (outlined) {
            Glass.glow(g, x, by + 2, w, h, 8, ui.c(0x30000000));
            int top = primary ? Glass.lerp(0x5CFFFFFF, 0x78FFFFFF, hv) : Glass.lerp(0x26FFFFFF, 0x3CFFFFFF, hv);
            int bottom = primary ? Glass.lerp(0x40FFFFFF, 0x5AFFFFFF, hv) : Glass.lerp(0x12FFFFFF, 0x24FFFFFF, hv);
            Glass.gradient(g, x, by, w, h, r, ui.c(top), ui.c(bottom));
            Glass.gradient(g, x, by, w, h * 0.45f, r, ui.c(0x1CFFFFFF), ui.c(0x00FFFFFF));
            Glass.outline(g, x, by, w, h, r, ui.c(Glass.lerp(0xB0FFFFFF, 0xF0FFFFFF, hv)), ui.c(0x50FFFFFF));
        } else {
            Glass.glow(g, x, by + 3, w, h, 10, ui.c(0x60000000));
            int top = primary ? Glass.lerp(0xF2858A94, 0xF29BA0AA, hv) : Glass.lerp(0xF2262A33, 0xF2323743, hv);
            int bottom = primary ? Glass.lerp(0xF2737882, 0xF2898E98, hv) : Glass.lerp(0xF21C1F27, 0xF2272B35, hv);
            Glass.gradient(g, x, by, w, h, r, ui.c(top), ui.c(bottom));
        }
        int color = on ? 0xFFFFFFFF : UiContext.TEXT_FAINT;
        label(ui, by, color, color);
    }

    /** The label and icon, centred; shared by every style. */
    private void label(UiContext ui, float by, int color, int iconColor) {
        String text = label.get();
        float iconSize = Math.min(10, h - 8);
        if (text.isEmpty() && icon != null) {
            Glass.image(ui.g(), icon, x + (w - iconSize) / 2, by + (h - iconSize) / 2, iconSize, iconSize, ui.c(iconColor));
            return;
        }
        String fitted = ui.fit(text, w - (icon != null ? 26 : 10));
        float textW = ui.font().width(fitted) + (icon != null ? iconSize + 5 : 0);
        float tx = x + (w - textW) / 2;
        if (icon != null) {
            Glass.image(ui.g(), icon, tx, by + (h - iconSize) / 2, iconSize, iconSize, ui.c(iconColor));
            tx += iconSize + 5;
        }
        ui.text(fitted, tx, by + (h - 8) / 2 + 0.5f, color);
    }

    private void drawGlass(UiContext ui) {
        boolean on = active.getAsBoolean();
        float hv = on ? hover : 0, r = style == Style.CHIP ? h / 2 : Math.min(8, h / 2.6f);
        float lift = hv * 0.6f - press * 0.6f, by = y - lift;
        int accent = ui.accent();
        if (hv > 0.01f) Glass.glow(ui.g(), x, by, w, h, 7, ui.c(Glass.withAlpha(accent, Math.round(55 * hv))));
        int top, bottom;
        if (style == Style.PRIMARY) {
            top = Glass.lerp(Glass.lerp(0xFF1D2130, 0xFF000000 | accent, 0.45f), Glass.lerp(0xFF1D2130, 0xFF000000 | accent, 0.6f), hv);
            bottom = Glass.lerp(Glass.lerp(0xFF141722, 0xFF000000 | accent, 0.3f), Glass.lerp(0xFF141722, 0xFF000000 | accent, 0.45f), hv);
        } else {
            top = Glass.lerp(0xFF1D2130, 0xFF2A3045, hv);
            bottom = Glass.lerp(0xFF141722, 0xFF1D2232, hv);
        }
        Glass.gradient(ui.g(), x, by, w, h, r, ui.c(top), ui.c(bottom));
        Glass.gradient(ui.g(), x, by, w, h * 0.5f, r, ui.c(0x16FFFFFF), ui.c(0x00FFFFFF));
        int rim = style == Style.PRIMARY ? Glass.withAlpha(accent, 0xC0) : Glass.lerp(0x34FFFFFF, Glass.withAlpha(accent, 0xB0), hv);
        Glass.outline(ui.g(), x, by, w, h, r, ui.c(rim), ui.c(0x0CFFFFFF));
        int color = on ? Glass.lerp(UiContext.TEXT_DIM, UiContext.TEXT, style == Style.PRIMARY ? 1 : 0.55f + 0.45f * hv) : UiContext.TEXT_FAINT;
        String text = label.get();
        float iconSize = Math.min(10, h - 8);
        if (text.isEmpty() && icon != null) {
            Glass.image(ui.g(), icon, x + (w - iconSize) / 2, by + (h - iconSize) / 2, iconSize, iconSize, ui.c(color));
            return;
        }
        String fitted = ui.fit(text, w - (icon != null ? 26 : 10));
        float textW = ui.font().width(fitted) + (icon != null ? iconSize + 5 : 0);
        float tx = x + (w - textW) / 2;
        if (icon != null) {
            Glass.image(ui.g(), icon, tx, by + (h - iconSize) / 2, iconSize, iconSize, ui.c(style == Style.PRIMARY ? 0xFFFFFFFF : 0xFF000000 | accent));
            tx += iconSize + 5;
        }
        ui.text(fitted, tx, by + (h - 8) / 2 + 0.5f, color);
    }

    @Override public boolean mouseClicked(double mx, double my) {
        if (!active.getAsBoolean()) return false;
        press = 1;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
        action.run();
        return true;
    }
}
