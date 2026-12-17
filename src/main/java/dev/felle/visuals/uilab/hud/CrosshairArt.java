package dev.felle.visuals.uilab.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Draws the chosen crosshair: a shape or a picture, with outline, opacity, Minecraft's inverting blend, screen-pixel
 * sharpness and the 45° bridging turn. Shared by the HUD and the settings preview. With a {@link Charge} the
 * crosshair doubles as the attack indicator: dim while the attack recharges, filling up to full brightness.
 */
public final class CrosshairArt {
    /** Brightness of the uncharged crosshair (0..1) and how much of it has filled up (0..1). */
    public record Charge(float dim, float fraction) {
        public static final Charge FULL = new Charge(1f, 1f);
        boolean partial() { return fraction < 0.999f; }
    }

    public static final Identifier VANILLA_SPRITE = Identifier.withDefaultNamespace("hud/crosshair");
    private static int[][] shape = new int[0][];
    private static long shapeKey = -1;

    private CrosshairArt() {}

    /**
     * Draws {@code style} centred on ({@code cx}, {@code cy}): the middle of the centre pixel when not crisp, the
     * exact screen centre when crisp. {@code guiScale} turns GUI pixels into screen pixels for crisp drawing.
     */
    public static void draw(GuiGraphicsExtractor g, HudProfile p, HudProfile.CrosshairStyle style, int rgb, float cx, float cy,
                            double guiScale, Charge charge) {
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        if (style == HudProfile.CrosshairStyle.VANILLA) {
            // Minecraft's sprite stays as Minecraft draws it; it is only drawn here to charge up.
            try { vanilla(g, p, 1f, charge); } finally { g.pose().popMatrix(); }
            return;
        }
        if (p.crosshairRotate45) g.pose().rotate((float) Math.toRadians(45));
        float unit = 1f;
        if (p.crosshairCrisp) {
            unit = (float) Math.max(1, guiScale);
            g.pose().scale(1f / unit, 1f / unit);
        }
        try {
            if (style == HudProfile.CrosshairStyle.IMAGE) image(g, p, unit, charge);
            else if (style == HudProfile.CrosshairStyle.VANILLA) vanilla(g, p, unit, charge);
            else shape(g, p, style, rgb, charge);
        } finally {
            g.pose().popMatrix();
        }
    }

    private static void shape(GuiGraphicsExtractor g, HudProfile p, HudProfile.CrosshairStyle style, int rgb, Charge charge) {
        boolean dot = p.crosshairDot && (style == HudProfile.CrosshairStyle.CROSS || style == HudProfile.CrosshairStyle.CIRCLE
                || style == HudProfile.CrosshairStyle.SQUARE || style == HudProfile.CrosshairStyle.X || style == HudProfile.CrosshairStyle.T);
        long key = style.ordinal() | (long) p.crosshairSize << 8 | (long) p.crosshairGap << 16 | (long) p.crosshairThickness << 24
                | (dot ? 1L << 32 : 0);
        if (key != shapeKey) {
            int[][] next = HudCrosshair.shape(style, p.crosshairSize, p.crosshairGap, p.crosshairThickness);
            shape = dot ? HudCrosshair.withDot(next, p.crosshairThickness) : next;
            shapeKey = key;
        }
        int alpha = Math.round(p.crosshairOpacity * 2.55f);
        if (p.crosshairInvert) {
            // Inverting blend: white flips what is behind; grey flips it partly, which reads as a dimmer crosshair.
            fill(g, shape, true, grey(charge.dim()), Integer.MIN_VALUE);
            if (charge.partial()) fill(g, shape, true, 0xFFFFFFFF, threshold(charge.fraction()));
            return;
        }
        if (p.crosshairOutline && p.crosshairOutlineOpacity > 0) {
            int width = p.crosshairOutlineWidth;
            int outline = Math.round(p.crosshairOutlineOpacity * 2.55f * p.crosshairOpacity / 100f) << 24 | p.crosshairOutlineColor;
            for (int[] r : shape) g.fill(r[0] - width, r[1] - width, r[2] + width, r[3] + width, outline);
        }
        if (!charge.partial()) {
            fill(g, shape, false, alpha << 24 | rgb, Integer.MIN_VALUE);
            return;
        }
        fill(g, shape, false, alpha << 24 | scale(rgb, charge.dim()), Integer.MIN_VALUE);
        fill(g, shape, false, alpha << 24 | rgb, threshold(charge.fraction()));
    }

    /** The row from which a shape counts as filled: it fills from the bottom up. */
    private static int threshold(float fraction) {
        int top = Integer.MAX_VALUE, bottom = Integer.MIN_VALUE;
        for (int[] r : shape) { top = Math.min(top, r[1]); bottom = Math.max(bottom, r[3]); }
        return Math.round(bottom - (bottom - top) * Math.clamp(fraction, 0f, 1f));
    }

    private static void fill(GuiGraphicsExtractor g, int[][] rects, boolean invert, int color, int fromRow) {
        for (int[] r : rects) {
            int y0 = Math.max(r[1], fromRow);
            if (y0 >= r[3]) continue;
            if (invert) g.fill(RenderPipelines.GUI_INVERT, r[0], y0, r[2], r[3], color);
            else g.fill(r[0], y0, r[2], r[3], color);
        }
    }

    private static void image(GuiGraphicsExtractor g, HudProfile p, float unit, Charge charge) {
        CrosshairImages.Loaded picture = CrosshairImages.get(p.crosshairImage);
        if (picture == null) {
            vanilla(g, p, unit, charge);
            return;
        }
        int alpha = Math.round(p.crosshairOpacity * 2.55f);
        picture(g, picture, p.crosshairImageSize * unit, alpha, charge, 0, 0);
    }

    /**
     * A picture centred on ({@code x}, {@code y}) whose longer side is {@code size}: dim where it has not charged yet,
     * full brightness where it has, filling from the bottom.
     */
    static void picture(GuiGraphicsExtractor g, CrosshairImages.Loaded picture, float size, int alpha, Charge charge, float x, float y) {
        int tw = picture.width(), th = picture.height();
        int w = Math.max(1, Math.round(size * tw / Math.max(tw, th))), h = Math.max(1, Math.round(size * th / Math.max(tw, th)));
        int left = Math.round(x - w / 2f), top = Math.round(y - h / 2f);
        int bright = alpha << 24 | 0xFFFFFF;
        if (!charge.partial()) {
            g.blit(RenderPipelines.GUI_TEXTURED, picture.id(), left, top, 0, 0, w, h, tw, th, tw, th, bright);
            return;
        }
        g.blit(RenderPipelines.GUI_TEXTURED, picture.id(), left, top, 0, 0, w, h, tw, th, tw, th, alpha << 24 | scale(0xFFFFFF, charge.dim()));
        int filled = Math.round(h * Math.clamp(charge.fraction(), 0f, 1f));
        if (filled <= 0) return;
        float v = th * (h - filled) / (float) h;
        g.blit(RenderPipelines.GUI_TEXTURED, picture.id(), left, top + h - filled, 0, v, w, filled, tw, Math.max(1, Math.round(th - v)), tw, th, bright);
    }

    /** Minecraft's own crosshair sprite, inverting what is behind it, so it can also charge up. */
    private static void vanilla(GuiGraphicsExtractor g, HudProfile p, float unit, Charge charge) {
        int size = Math.round(15 * unit), left = Math.round(-7.5f * unit + (unit > 1f ? 0 : 0.5f)), top = left;
        if (!charge.partial()) {
            g.blitSprite(RenderPipelines.CROSSHAIR, VANILLA_SPRITE, left, top, size, size);
            return;
        }
        g.blitSprite(RenderPipelines.CROSSHAIR, VANILLA_SPRITE, left, top, size, size, grey(charge.dim()));
        int filled = Math.round(size * Math.clamp(charge.fraction(), 0f, 1f));
        if (filled <= 0) return;
        // The sprite counts as size x size texels, so the lower part can be cut at any screen pixel.
        g.blitSprite(RenderPipelines.CROSSHAIR, VANILLA_SPRITE, size, size, 0, size - filled, left, top + size - filled, size, filled, 0xFFFFFFFF);
    }

    static int scale(int rgb, float brightness) {
        float b = Math.clamp(brightness, 0f, 1f);
        int r = Math.round(((rgb >> 16) & 255) * b), gr = Math.round(((rgb >> 8) & 255) * b), bl = Math.round((rgb & 255) * b);
        return r << 16 | gr << 8 | bl;
    }

    private static int grey(float brightness) { return 0xFF000000 | scale(0xFFFFFF, brightness); }
}
