package dev.felle.visuals.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Liquid-glass drawing primitives. Shapes are drawn in physical pixels (the GUI pose is scaled by
 * 1/guiScale), with anti-aliased, linear-filtered corner masks, so edges stay crisp at every GUI scale.
 * Coordinates passed in are GUI units.
 */
public final class Glass {
    public static final Identifier CIRCLE = texture("circle"), RING = texture("ring"), GLOW = texture("glow");
    public static final Identifier ICON_HOME = texture("icon_home"), ICON_SKY = texture("icon_sky"),
            ICON_WEATHER = texture("icon_weather"), ICON_MUSIC = texture("icon_music"),
            ICON_CLOSE = texture("icon_close"), ICON_LEFT = texture("icon_chevron_left"), ICON_RIGHT = texture("icon_chevron_right"),
            ICON_SPARKLE = texture("icon_sparkle"), ICON_PVP = texture("icon_pvp"), ICON_CAPE = texture("icon_cape"), ICON_KILLLAB = texture("icon_killlab"), ICON_AMBIENCE = texture("icon_ambience"), ICON_LIGHTS = texture("icon_lights"),
            ICON_GRID = texture("icon_grid"), ICON_SEARCH = texture("icon_search"), ICON_GEAR = texture("icon_gear"), ICON_MONITOR = texture("icon_monitor"),
            ICON_PLAY = texture("icon_play"), ICON_GLOBE = texture("icon_globe"), ICON_POWER = texture("icon_power"), ICON_BACK = texture("icon_back"), ICON_STAR = texture("icon_star"),
            ICON_CLOUD = texture("icon_cloud"), ICON_WIND = texture("icon_wind"), ICON_DROP = texture("icon_drop"), ICON_PALETTE = texture("icon_palette"),
            ICON_KEYS = texture("icon_keys"), ICON_PROFILES = texture("icon_profiles"), ICON_LAYOUT = texture("icon_layout"), ICON_CHAT = texture("icon_chat"),
            ICON_CLOCK = texture("icon_clock"), ICON_EYE = texture("icon_eye"), ICON_USER = texture("icon_user"), ICON_CAMERA = texture("icon_camera"),
            ICON_BAG = texture("icon_bag"), ICON_GAUGE = texture("icon_gauge"), ICON_SHIELD = texture("icon_shield"), ICON_TARGET = texture("icon_target"),
            ICON_PIN = texture("icon_pin"), ICON_TAG = texture("icon_tag"), ICON_FRIENDS = texture("icon_friends");
    public static final Identifier LOGO = Identifier.fromNamespaceAndPath("fellesvisuals", "icon.png");
    private static final int MASK = 64, HALF = 32;

    private Glass() {}

    private static Identifier texture(String name) {
        return Identifier.fromNamespaceAndPath("fellesvisuals", "textures/gui/glass/" + name + ".png");
    }

    public static float scale() { return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale()); }

    /** Filled rounded rectangle. */
    public static void rect(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, int color) {
        gradient(g, x, y, w, h, r, color, color);
    }

    /** Rounded rectangle with a vertical gradient. */
    public static void gradient(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, int top, int bottom) {
        if (alpha(top) == 0 && alpha(bottom) == 0 || w <= 0 || h <= 0) return;
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s), W = Math.round((x + w) * s) - X, H = Math.round((y + h) * s) - Y;
        int R = Math.max(0, Math.min(Math.round(r * s), Math.min(W, H) / 2));
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        if (R == 0) {
            g.fillGradient(X, Y, X + W, Y + H, top, bottom);
        } else {
            // Corner masks have one tint. Give each cap the same colour across its full
            // width and blend in the continuous centre, avoiding four rectangular seams.
            float blend = top == bottom ? 0f : Math.clamp(2f * R / H - 0.5f, 0f, 0.5f);
            int upper = blend == 0 ? top : lerp(top, bottom, blend);
            int lower = blend == 0 ? bottom : lerp(top, bottom, 1f - blend);
            if (top == bottom && H == 2 * R) {
                // A pill or a dot: one cap for each end instead of four corners.
                if (W == H) g.blit(RenderPipelines.GUI_TEXTURED, CIRCLE, X, Y, 0, 0, W, H, MASK, MASK, MASK, MASK, top);
                else {
                    g.blit(RenderPipelines.GUI_TEXTURED, CIRCLE, X, Y, 0, 0, R, H, HALF, MASK, MASK, MASK, top);
                    g.blit(RenderPipelines.GUI_TEXTURED, CIRCLE, X + W - R, Y, HALF, 0, R, H, HALF, MASK, MASK, MASK, top);
                    g.fill(X + R, Y, X + W - R, Y + H, top);
                }
                g.pose().popMatrix();
                return;
            }
            corner(g, CIRCLE, X, Y, R, 0, 0, upper);
            corner(g, CIRCLE, X + W - R, Y, R, HALF, 0, upper);
            corner(g, CIRCLE, X, Y + H - R, R, 0, HALF, lower);
            corner(g, CIRCLE, X + W - R, Y + H - R, R, HALF, HALF, lower);
            if (W > 2 * R) {
                g.fill(X + R, Y, X + W - R, Y + R, upper);
                g.fill(X + R, Y + H - R, X + W - R, Y + H, lower);
            }
            if (H > 2 * R) g.fillGradient(X, Y + R, X + W, Y + H - R, upper, lower);
        }
        g.pose().popMatrix();
    }

    /** A horizontal gradient pill with anti-aliased circular end caps. */
    public static void gradientPill(GuiGraphicsExtractor g, float x, float y, float w, float h, int left, int right) {
        float s = scale();
        int x0 = Math.round(x * s), y0 = Math.round(y * s);
        int x1 = Math.round((x + w) * s), radius = Math.round(h * s / 2);
        if (radius < 1 || x1 - x0 < 2 * radius) return;
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        corner(g, CIRCLE, x0, y0, radius, 0, 0, left);
        corner(g, CIRCLE, x0, y0 + radius, radius, 0, HALF, left);
        corner(g, CIRCLE, x1 - radius, y0, radius, HALF, 0, right);
        corner(g, CIRCLE, x1 - radius, y0 + radius, radius, HALF, HALF, right);
        g.pose().translate(x0 + radius, y0 + 2 * radius);
        g.pose().rotate(-(float) Math.PI / 2);
        g.fillGradient(0, 0, 2 * radius, x1 - x0 - 2 * radius, left, right);
        g.pose().popMatrix();
    }

    /** One-physical-pixel rounded outline. */
    public static void outline(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, int top, int bottom) {
        if (alpha(top) == 0 && alpha(bottom) == 0) return;
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s), W = Math.round((x + w) * s) - X, H = Math.round((y + h) * s) - Y;
        int R = Math.max(1, Math.min(Math.round(r * s), Math.min(W, H) / 2));
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        corner(g, RING, X, Y, R, 0, 0, top);
        corner(g, RING, X + W - R, Y, R, HALF, 0, top);
        corner(g, RING, X, Y + H - R, R, 0, HALF, bottom);
        corner(g, RING, X + W - R, Y + H - R, R, HALF, HALF, bottom);
        g.fill(X + R, Y, X + W - R, Y + 1, top);
        g.fill(X + R, Y + H - 1, X + W - R, Y + H, bottom);
        if (H > 2 * R) {
            int upper = lerp(top, bottom, R / (float) H), lower = lerp(top, bottom, (H - R) / (float) H);
            g.fillGradient(X, Y + R, X + 1, Y + H - R, upper, lower);
            g.fillGradient(X + W - 1, Y + R, X + W, Y + H - R, upper, lower);
        }
        g.pose().popMatrix();
    }

    /** Soft shadow or glow around a rectangle: {@code spread} GUI units of radial falloff. */
    public static void glow(GuiGraphicsExtractor g, float x, float y, float w, float h, float spread, int color) {
        if (alpha(color) == 0) return;
        // The falloff starts inside the shape, so the glow's square core never peeks out past rounded corners.
        float inset = Math.min(spread, Math.min(w, h) * 0.3f);
        x += inset;
        y += inset;
        w -= inset * 2;
        h -= inset * 2;
        spread += inset;
        float s = scale();
        int G = Math.max(1, Math.round(spread * s));
        int X = Math.round(x * s), Y = Math.round(y * s), W = Math.round((x + w) * s) - X, H = Math.round((y + h) * s) - Y;
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        corner(g, GLOW, X - G, Y - G, G, 0, 0, color);
        corner(g, GLOW, X + W, Y - G, G, HALF, 0, color);
        corner(g, GLOW, X - G, Y + H, G, 0, HALF, color);
        corner(g, GLOW, X + W, Y + H, G, HALF, HALF, color);
        // Edges stretch the mask's centre column/row; the centre is the mask's peak.
        g.blit(RenderPipelines.GUI_TEXTURED, GLOW, X, Y - G, HALF - 1, 0, W, G, 2, HALF, MASK, MASK, color);
        g.blit(RenderPipelines.GUI_TEXTURED, GLOW, X, Y + H, HALF - 1, HALF, W, G, 2, HALF, MASK, MASK, color);
        g.blit(RenderPipelines.GUI_TEXTURED, GLOW, X - G, Y, 0, HALF - 1, G, H, HALF, 2, MASK, MASK, color);
        g.blit(RenderPipelines.GUI_TEXTURED, GLOW, X + W, Y, HALF, HALF - 1, G, H, HALF, 2, MASK, MASK, color);
        g.blit(RenderPipelines.GUI_TEXTURED, GLOW, X, Y, HALF - 1, HALF - 1, W, H, 2, 2, MASK, MASK, color);
        g.pose().popMatrix();
    }

    public static void circle(GuiGraphicsExtractor g, float cx, float cy, float radius, int color) {
        image(g, CIRCLE, cx - radius, cy - radius, radius * 2, radius * 2, color);
    }

    /** A tinted, linear-filtered 64x64 texture (icons, masks) drawn at physical resolution. */
    public static void image(GuiGraphicsExtractor g, Identifier texture, float x, float y, float w, float h, int color) {
        if (alpha(color) == 0) return;
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s), W = Math.round((x + w) * s) - X, H = Math.round((y + h) * s) - Y;
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        g.blit(RenderPipelines.GUI_TEXTURED, texture, X, Y, 0, 0, W, H, MASK, MASK, MASK, MASK, color);
        g.pose().popMatrix();
    }

    /** The mod logo (256x256) clipped to a rounded square. */
    public static void logo(GuiGraphicsExtractor g, float x, float y, float size, int alphaColor) {
        float s = scale();
        int X = Math.round(x * s), Y = Math.round(y * s), S = Math.round((x + size) * s) - X;
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        g.blit(RenderPipelines.GUI_TEXTURED, LOGO, X, Y, 0, 0, S, S, 256, 256, 256, 256, alphaColor);
        g.pose().popMatrix();
    }

    private static void corner(GuiGraphicsExtractor g, Identifier mask, int x, int y, int size, int u, int v, int color) {
        g.blit(RenderPipelines.GUI_TEXTURED, mask, x, y, u, v, size, size, HALF, HALF, MASK, MASK, color);
    }

    // ---- colour helpers

    public static int alpha(int argb) { return argb >>> 24; }

    /** Multiplies the alpha channel by {@code factor} (0..1). */
    public static int fade(int argb, float factor) {
        int a = Math.round(alpha(argb) * Math.clamp(factor, 0f, 1f));
        return a << 24 | (argb & 0xFFFFFF);
    }

    public static int withAlpha(int rgb, int alpha) { return Math.clamp(alpha, 0, 255) << 24 | (rgb & 0xFFFFFF); }

    public static int lerp(int a, int b, float t) {
        t = Math.clamp(t, 0f, 1f);
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int ca = (a >>> shift) & 255, cb = (b >>> shift) & 255;
            out |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return out;
    }

    /** Frame-rate independent exponential approach; at once with Reduced motion. */
    public static float approach(float value, float target, float dt, float speed) {
        if (Motion.still) return target;
        return target + (value - target) * (float) Math.exp(-speed * dt);
    }
}
