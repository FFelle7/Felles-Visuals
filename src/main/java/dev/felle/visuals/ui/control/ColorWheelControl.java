package dev.felle.visuals.ui.control;

import com.mojang.blaze3d.platform.NativeImage;
import dev.felle.visuals.ui.Glass;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * A colour wheel (hue around, saturation outward) with a brightness bar beside it, the hex code and Copy / Paste
 * buttons. Paste accepts "#RRGGBB", "RRGGBB" or the short "#RGB".
 */
public final class ColorWheelControl extends GlassControl {
    private static final Identifier WHEEL = Identifier.fromNamespaceAndPath("fellesvisuals", "gui/color_wheel");
    private static final int TEXTURE = 256;
    private static final float WHEEL_SIZE = 64, BAR_W = 8, GAP = 6, BUTTON_W = 34, BUTTON_H = 13;
    private static boolean wheelMade;

    private final IntSupplier get;
    private final IntConsumer set;
    // Hue and saturation are kept here so they survive picking black (where the colour itself forgets them).
    private float hue, saturation, value = 1f;
    private int last = -1;
    private int dragging; // 0 none, 1 wheel, 2 brightness bar
    private String flash = "";
    private long flashUntil;

    public ColorWheelControl(IntSupplier get, IntConsumer set) {
        this.get = get;
        this.set = set;
    }

    @Override public float preferredWidth(Font font) { return WHEEL_SIZE + GAP + BAR_W + GAP + 2 * BUTTON_W + 4; }

    @Override public float preferredHeight() { return WHEEL_SIZE + 6; }

    private void sync() {
        int rgb = get.getAsInt() & 0xFFFFFF;
        if (rgb == last) return;
        last = rgb;
        float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, b = (rgb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), delta = max - min;
        value = max;
        if (max <= 0f) return;
        saturation = delta / max;
        if (delta <= 0f) return;
        float h = max == r ? (g - b) / delta : max == g ? 2f + (b - r) / delta : 4f + (r - g) / delta;
        hue = ((h / 6f) % 1f + 1f) % 1f;
    }

    private static int hsv(float h, float s, float v) {
        float r = Math.clamp(Math.abs(h * 6f - 3f) - 1f, 0f, 1f);
        float g = Math.clamp(2f - Math.abs(h * 6f - 2f), 0f, 1f);
        float b = Math.clamp(2f - Math.abs(h * 6f - 4f), 0f, 1f);
        r = v * (1f - s + s * r); g = v * (1f - s + s * g); b = v * (1f - s + s * b);
        return Math.round(r * 255f) << 16 | Math.round(g * 255f) << 8 | Math.round(b * 255f);
    }

    private void commit() {
        last = hsv(hue, saturation, value);
        set.accept(last);
    }

    /** The wheel is for the pointer; Enter in its middle would only wash the color out. */
    @Override public boolean press() { return false; }

    private static void makeWheel() {
        if (wheelMade) return;
        wheelMade = true;
        NativeImage image = new NativeImage(TEXTURE, TEXTURE, false);
        float c = TEXTURE / 2f;
        for (int y = 0; y < TEXTURE; y++)
            for (int x = 0; x < TEXTURE; x++) {
                float dx = x + 0.5f - c, dy = y + 0.5f - c, r = (float) Math.sqrt(dx * dx + dy * dy) / c;
                float h = (float) (Math.atan2(dy, dx) / (Math.PI * 2) + 1) % 1f;
                int alpha = Math.round(Math.clamp((1f - r) * c, 0f, 1f) * 255f);
                image.setPixel(x, y, alpha << 24 | hsv(h, Math.min(1f, r), 1f));
            }
        Minecraft.getInstance().getTextureManager().register(WHEEL, new DynamicTexture(() -> "Color wheel", image));
    }

    @Override protected void draw(UiContext ui) {
        makeWheel();
        sync();
        float wx = x, wy = y + (h - WHEEL_SIZE) / 2, radius = WHEEL_SIZE / 2, cx = wx + radius, cy = wy + radius;
        float s = Glass.scale();
        int X = Math.round(wx * s), Y = Math.round(wy * s), S = Math.round((wx + WHEEL_SIZE) * s) - X;
        ui.g().pose().pushMatrix();
        ui.g().pose().scale(1f / s, 1f / s);
        ui.g().blit(RenderPipelines.GUI_TEXTURED, WHEEL, X, Y, 0, 0, S, S, TEXTURE, TEXTURE, TEXTURE, TEXTURE, ui.c(0xFFFFFFFF));
        ui.g().pose().popMatrix();
        // Darken the wheel toward the chosen brightness, never fully, so the hues stay readable at black.
        Glass.circle(ui.g(), cx, cy, radius, ui.c(Math.round((1f - value) * 0.7f * 255f) << 24));
        double angle = hue * Math.PI * 2;
        float mx = cx + (float) Math.cos(angle) * saturation * radius, my = cy + (float) Math.sin(angle) * saturation * radius;
        int current = hsv(hue, saturation, value);
        Glass.circle(ui.g(), mx, my, 3.6f, ui.c(0xFFFFFFFF));
        Glass.circle(ui.g(), mx, my, 2.5f, ui.c(0xFF000000 | current));

        float bx = wx + WHEEL_SIZE + GAP;
        Glass.gradient(ui.g(), bx, wy, BAR_W, WHEEL_SIZE, BAR_W / 2, ui.c(0xFF000000 | hsv(hue, saturation, 1f)), ui.c(0xFF000000));
        Glass.outline(ui.g(), bx, wy, BAR_W, WHEEL_SIZE, BAR_W / 2, ui.c(0x40FFFFFF), ui.c(0x10FFFFFF));
        float ky = wy + (1f - value) * WHEEL_SIZE;
        Glass.rect(ui.g(), bx - 1.5f, ky - 1.5f, BAR_W + 3, 3, 1.5f, ui.c(0xFFFFFFFF));

        float tx = bx + BAR_W + GAP, columnW = 2 * BUTTON_W + 4;
        Glass.rect(ui.g(), tx, wy, columnW, 22, 6, ui.c(0xFF000000 | current));
        Glass.outline(ui.g(), tx, wy, columnW, 22, 6, ui.c(0x50FFFFFF), ui.c(0x18FFFFFF));
        boolean flashing = System.currentTimeMillis() < flashUntil;
        ui.centered(flashing ? flash : hex(current), tx + columnW / 2, wy + 29, UiContext.TEXT);
        button(ui, "Copy", tx, wy + WHEEL_SIZE - BUTTON_H);
        button(ui, "Paste", tx + BUTTON_W + 4, wy + WHEEL_SIZE - BUTTON_H);
    }

    private void button(UiContext ui, String label, float bx, float by) {
        boolean over = ui.interactive() && ui.mouseX() >= bx && ui.mouseX() < bx + BUTTON_W && ui.mouseY() >= by && ui.mouseY() < by + BUTTON_H;
        Glass.rect(ui.g(), bx, by, BUTTON_W, BUTTON_H, BUTTON_H / 2, ui.c(over ? 0x3AFFFFFF : 0x22FFFFFF));
        Glass.outline(ui.g(), bx, by, BUTTON_W, BUTTON_H, BUTTON_H / 2, ui.c(0x30FFFFFF), ui.c(0x10FFFFFF));
        ui.centered(label, bx + BUTTON_W / 2, by + 3, UiContext.TEXT);
    }

    private static String hex(int rgb) { return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF); }

    /** "#RRGGBB", "RRGGBB", "#RGB" or "0xRRGGBB" to a colour, or -1 when it is not one. */
    public static int parseHex(String text) {
        if (text == null) return -1;
        String t = text.strip();
        if (t.startsWith("#")) t = t.substring(1);
        else if (t.toLowerCase(Locale.ROOT).startsWith("0x")) t = t.substring(2);
        if (t.length() == 3) t = "" + t.charAt(0) + t.charAt(0) + t.charAt(1) + t.charAt(1) + t.charAt(2) + t.charAt(2);
        if (!t.matches("[0-9A-Fa-f]{6}")) return -1;
        return Integer.parseInt(t, 16);
    }

    private void say(String message) {
        flash = message;
        flashUntil = System.currentTimeMillis() + 1200;
    }

    @Override public boolean mouseClicked(double px, double py) {
        float wy = y + (h - WHEEL_SIZE) / 2, radius = WHEEL_SIZE / 2;
        float bx = x + WHEEL_SIZE + GAP, tx = bx + BAR_W + GAP, by = wy + WHEEL_SIZE - BUTTON_H;
        if (py >= by && py < by + BUTTON_H) {
            if (px >= tx && px < tx + BUTTON_W) {
                Minecraft.getInstance().keyboardHandler.setClipboard(hex(get.getAsInt()));
                say("Copied");
                return true;
            }
            if (px >= tx + BUTTON_W + 4 && px < tx + 2 * BUTTON_W + 4) {
                int pasted = parseHex(Minecraft.getInstance().keyboardHandler.getClipboard());
                if (pasted < 0) { say("Not a hex code"); return true; }
                set.accept(pasted);
                last = -1;
                sync();
                return true;
            }
        }
        float dx = (float) px - (x + radius), dy = (float) py - (wy + radius);
        if (dx * dx + dy * dy <= (radius + 2) * (radius + 2)) dragging = 1;
        else if (px >= bx - 2 && px < bx + BAR_W + 2 && py >= wy - 2 && py < wy + WHEEL_SIZE + 2) dragging = 2;
        else return false;
        mouseDragged(px, py);
        return true;
    }

    @Override public void mouseDragged(double px, double py) {
        float wy = y + (h - WHEEL_SIZE) / 2, radius = WHEEL_SIZE / 2;
        if (dragging == 1) {
            float dx = (float) px - (x + radius), dy = (float) py - (wy + radius);
            hue = (float) ((Math.atan2(dy, dx) / (Math.PI * 2) + 1) % 1);
            saturation = Math.min(1f, (float) Math.sqrt(dx * dx + dy * dy) / radius);
            // Picking on the wheel at zero brightness would show nothing: bring the light back up.
            if (value < 0.05f) value = 1f;
            commit();
        } else if (dragging == 2) {
            value = Math.clamp(1f - ((float) py - wy) / WHEEL_SIZE, 0f, 1f);
            commit();
        }
    }

    @Override public void mouseReleased() { dragging = 0; }
}
