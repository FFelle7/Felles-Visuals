package dev.felle.visuals.menu;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;

/** The "Felle's Visuals" wordmark, drawn once with Java2D so it stays smooth at any size. */
final class MenuWordmark {
    private MenuWordmark() {}

    /** "Felle's Visuals" as a soft-lit wordmark: white fading into the accent, with a gentle glow. */
    public static BufferedImage paint(String text, int height, int accent) {
        Font font = pickFont(height);
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D pg = probe.createGraphics();
        pg.setFont(font);
        GlyphVector glyphs = font.createGlyphVector(pg.getFontRenderContext(), text);
        Rectangle2D bounds = glyphs.getVisualBounds();
        pg.dispose();
        int pad = Math.round(height * 0.35f);
        int w = (int) Math.ceil(bounds.getWidth()) + pad * 2, h = (int) Math.ceil(bounds.getHeight()) + pad * 2;
        float ox = pad - (float) bounds.getX(), oy = pad - (float) bounds.getY();

        BufferedImage glow = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gg = glow.createGraphics();
        quality(gg);
        gg.setColor(new Color(accent | 0x70000000, true));
        gg.fill(glyphs.getOutline(ox, oy));
        gg.dispose();
        glow = blurred(glow, Math.max(2, height / 7));

        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        quality(g);
        g.drawImage(glow, 0, 0, null);
        g.setComposite(AlphaComposite.SrcOver.derive(0.25f));
        g.setColor(new Color(0x000000));
        g.fill(glyphs.getOutline(ox, oy + height * 0.04f));
        g.setComposite(AlphaComposite.SrcOver);
        g.setPaint(new GradientPaint(0, oy + (float) bounds.getY(), new Color(0xFFFFFF), 0, oy + (float) bounds.getMaxY(), new Color(mix(0xFFFFFF, accent, 0.55f))));
        g.fill(glyphs.getOutline(ox, oy));
        g.dispose();
        return out;
    }

    private static Font pickFont(int size) {
        for (String name : new String[] {"Segoe UI Semibold", "Montserrat SemiBold", "Helvetica Neue", "Segoe UI"}) {
            Font font = new Font(name, Font.PLAIN, size);
            if (font.getFamily().equalsIgnoreCase(name) || font.getFontName().equalsIgnoreCase(name)) return font;
        }
        return new Font(Font.SANS_SERIF, Font.BOLD, size);
    }

    private static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    /** Separable box blur, three passes (close to gaussian). */
    private static BufferedImage blurred(BufferedImage image, int radius) {
        float[] kernel = new float[radius * 2 + 1];
        java.util.Arrays.fill(kernel, 1f / kernel.length);
        ConvolveOp horizontal = new ConvolveOp(new Kernel(kernel.length, 1, kernel), ConvolveOp.EDGE_NO_OP, null);
        ConvolveOp vertical = new ConvolveOp(new Kernel(1, kernel.length, kernel), ConvolveOp.EDGE_NO_OP, null);
        BufferedImage out = image;
        for (int i = 0; i < 3; i++) out = vertical.filter(horizontal.filter(out, null), null);
        return out;
    }

    static int mix(int a, int b, float t) {
        t = Math.clamp(t, 0f, 1f);
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return r << 16 | g << 8 | bl;
    }
}
