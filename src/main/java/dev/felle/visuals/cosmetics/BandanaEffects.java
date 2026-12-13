package dev.felle.visuals.cosmetics;

import static dev.felle.visuals.cosmetics.BandanaRenderer.*;
import static dev.felle.visuals.cosmetics.FxWriter.*;

/** Light on the headband: gem glints, the moon medallion's crescent, flames, starlight and crackling arcs. */
final class BandanaEffects {
    private static final float[] BACK = {0f, 0f, 1f};
    private BandanaEffects() {}

    /** @param aura whether the effects around the band are shown; its ornament and edge trims always are */
    static void emit(FxWriter fx, CosmeticStyle style, int glow, float t, boolean aura) {
        float[] ornament = Vec.of(0f, KNOT_Y, OUTER + 0.04f);
        if (style.id >= 15 && style.id <= 23) {
            int colour = WingEffects.selectedAccent(style);
            if (style == CosmeticStyle.THE_ABYSS) {
                // Soft abyssal lantern glow over the pearl clasp and sparse slowly drifting plankton specks.
                fx.sprite(Vec.of(0f, KNOT_Y, OUTER + 0.022f), 0.048f, 1f, GLOW, 0, 0x26D8EE, 0.16f);
                if (aura) {
                    for (int i = 0; i < 3; i++) {
                        float life = (t * (0.14f + i * 0.03f) + i * 0.37f) % 1f;
                        float[] from = bandPoint(0.16f + i * 0.34f, 0.03f);
                        fx.sprite(Vec.of(from[0] + 0.012f * (float) Math.sin(t + i * 2f), from[1] - 0.10f * life, from[2] + 0.015f),
                            0.0085f, 1f, EMBER, i, i % 2 == 0 ? 0x62F0F6 : colour, 0.62f * (float) Math.sin(Math.PI * life));
                    }
                }
                return;
            }
            // The faceted gem is part of the solid mesh. Keep its light small enough to retain its shape.
            fx.sprite(ornament, 0.036f, 1f, GLOW, 0, colour, 0.075f);
            if (aura && (style == CosmeticStyle.ROSE_QUARTZ || style == CosmeticStyle.BLACK_VELVET)) {
                float gleam = twinkle(t * 0.58f, 7);
                fx.sprite(ornament, 0.023f, 1.35f, style == CosmeticStyle.ROSE_QUARTZ ? SHARD : STAR, 7, colour, gleam*0.68f);
            }
            if (aura && style == CosmeticStyle.TIDEPOOL) {
                for (int i = 0; i < 2; i++) {
                    float life = (t*(0.32f+i*0.04f)+i*0.52f)%1f;
                    float[] from = bandPoint(0.17f+i*0.65f, -0.02f);
                    fx.sprite(Vec.of(from[0],from[1]-0.14f*life,from[2]+0.025f*life),0.011f+0.005f*life,
                        1f,BUBBLE,i,colour,0.67f*(float)Math.sin(Math.PI*life));
                }
            }
            if (aura && style == CosmeticStyle.EMBER_PETAL) {
                for (int i = 0; i < 2; i++) {
                    float life = (t * 0.16f + hash(i, 4, 93)) % 1f;
                    float[] start = bandPoint(0.2f + i * 0.5f, 0.01f);
                    fx.sprite(Vec.of(start[0], start[1] + life * 0.28f, start[2] + 0.012f), 0.008f, 1f, PETAL, i,
                            colour, (float) Math.sin(life * Math.PI) * 0.55f);
                }
            }
            return;
        }
        switch (style) {
            case DIVINE_GOLD -> {
                fx.sprite(ornament, 0.08f, 1.2f, GLOW, 0, 0xFFC24A, 0.28f);
                if (aura) {
                    fx.sprite(ornament, 0.04f, 1.3f, STAR, 0, 0xFFF0C8, 0.45f + 0.55f * twinkle(t, 1));
                    bandSparkles(fx, t, 0xFFE2A0, 3);
                }
            }
            case CELESTIAL_DIAMOND, SPECTRAL_SILVER, BLOODMOON, DARKNESS -> {
                int color = switch (style) {
                    case CELESTIAL_DIAMOND -> 0x9DDBFF;
                    case SPECTRAL_SILVER -> 0xE6E8FF;
                    case BLOODMOON -> 0xCC1224;
                    default -> 0x888994;
                };
                float intensity = style == CosmeticStyle.DARKNESS ? 0.30f : style == CosmeticStyle.BLOODMOON ? 0.22f : 0.28f;
                fx.sprite(ornament, style == CosmeticStyle.BLOODMOON ? 0.056f : 0.08f, 1.2f, GLOW, 0, color, intensity);
                if (aura && style == CosmeticStyle.DARKNESS)
                    trims(fx, 0xC5C7D1, 0.42f);
                if (aura && style != CosmeticStyle.DARKNESS && style != CosmeticStyle.BLOODMOON) {
                    fx.sprite(ornament, 0.04f, 1.3f, STAR, 0, color, 0.45f + 0.55f * twinkle(t, 1));
                    bandSparkles(fx, t, color, 3);
                }
            }
            case ECLIPSE -> {
                fx.sprite(Vec.of(0f, KNOT_Y, OUTER + 0.022f), 0.056f, 1f, GLOW, 0, 0xFFEFCB, 0.16f);
                fx.sprite(Vec.of(0f, KNOT_Y, OUTER + 0.014f), 0.033f, 1f, CRESCENT, 0, 0xFFF4DC, 0.98f);
                if (aura) bandSparkles(fx, t, 0xD2DCF2, 3);
            }
            case PRISMATIC -> {
                fx.sprite(ornament, 0.11f, 1.2f, GLOW, 0, WingEffects.rainbow(t * 0.1f), 0.34f);
                trims(fx, -1, 0.42f);
                if (aura) {
                    fx.sprite(ornament, 0.05f, 1.5f, STAR, 0, 0xFFFFFF, 0.55f + 0.45f * twinkle(t, 2));
                    for (int i = 0; i < 4; i++) {
                        fx.sprite(bandPoint(i * 0.27f + 0.1f, -0.06f), 0.018f, 1.2f, STAR, i, WingEffects.rainbow(i * 0.25f + t * 0.07f), twinkle(t, i + 4));
                    }
                }
            }
            case FIRE -> { if (aura) fire(fx, glow, t); }
            case GALAXY -> { if (aura) galaxy(fx, glow, t); }
            case STORM -> { if (aura) storm(fx, glow, t); }
            case AURORA -> {
                fx.sprite(ornament, 0.09f, 1.2f, GLOW, 0, 0x4CFFB0, 0.3f);
                if (aura) aurora(fx, t);
            }
            case SAKURA -> {
                fx.sprite(ornament, 0.1f, 1.1f, GLOW, 0, 0xFF9AC6, 0.26f);
                if (aura) sakura(fx, t);
            }
            case NEON -> {
                int second = WingEffects.shiftHue(glow, WingEffects.NEON_SHIFT);
                fx.sprite(ornament, 0.09f, 1.2f, GLOW, 0, glow, 0.3f);
                trims(fx, glow, 0.6f);
                if (aura) {
                    float f = (t * 0.4f) % 1f;
                    fx.sprite(bandPoint(f, 0f), 0.03f, 1.2f, STAR, 9, 0xFFFFFF, (float) Math.sin(Math.PI * f) * 0.9f);
                    for (int i = 0; i < 7; i++) {
                        float cycle = (t * (0.35f + 0.25f * hash(i, 1, 61)) + hash(i, 2, 61)) % 1f;
                        float[] start = bandPoint(hash(i, 3, 61), -0.07f);
                        fx.sprite(Vec.of(start[0], start[1] - 0.2f * cycle, start[2]), 0.006f + 0.004f * hash(i, 4, 61), 1f, PIXEL, i,
                            i % 2 == 0 ? glow : second, (float) Math.sin(Math.PI * cycle) * 0.9f);
                    }
                }
            }
            default -> { }
        }
    }

    private static void fire(FxWriter fx, int color, float t) {
        // Even spacing around the rounded square keeps the fire the same scale on a face and at a corner.
        int segments = 40;
        float[][] base = new float[segments+1][], top = new float[segments+1][];
        for (int i = 0; i <= segments; i++) {
            float a = (float)(2 * Math.PI * (i % segments) / segments);
            float cx = (float)Math.cos(a), cz = (float)Math.sin(a);
            float reach = (OUTER + 0.005f) / Math.max(Math.abs(cx), Math.abs(cz));
            float x = cx * reach, z = cz * reach;
            float corner = Math.max(0f, Math.min(Math.abs(x), Math.abs(z)) - (OUTER - CHAMFER));
            x -= Math.copySign(corner * 0.3f, x); z -= Math.copySign(corner * 0.3f, z);
            float y = TOP + bend(x) + 0.009f;
            float height = 0.115f + 0.053f * (0.5f + 0.5f * cz) + 0.019f * (float)Math.sin(3f*a - 1.8f*t);
            base[i] = Vec.of(x, y, z);
            top[i] = Vec.of(x * 1.05f, y - height, z * 1.05f + 0.018f);
        }
        fx.ribbon(base, top, FLAME, 0, color, 0.88f);
        for (int i = 0; i < 4; i++) {
            float life = (t * (0.65f + hash(i, 4, 33) * 0.18f) + hash(i, 1, 33)) % 1f;
            float[] root = bandPoint(hash(i, 2, 34), -0.085f);
            fx.sprite(Vec.of(root[0] * (1f + 0.12f * life), root[1] - 0.24f * life, root[2] + 0.04f * life),
                0.0065f, 1.55f, CINDER, i, color, (float)Math.sin(Math.PI * life) * 0.72f);
        }
    }
    /** A low curtain of northern lights standing on the band round the back of the head. */
    private static void aurora(FxWriter fx, float t) {
        int samples = 14;
        float[][] base = new float[samples + 1][], top = new float[samples + 1][];
        for (int i = 0; i <= samples; i++) {
            float f = i / (float) samples;
            float[] at = bandPoint(0.04f + f * 0.92f, TOP - KNOT_Y);
            float height = 0.018f + (float) Math.sin(Math.PI * f) * (0.11f + 0.052f * (float) Math.sin(f * 9f + t * 0.6f));
            base[i] = at;
            top[i] = Vec.of(at[0] * 1.04f, at[1] - height, at[2] * 1.04f);
        }
        fx.ribbon(base, top, CURTAIN, 5, 0x52D7CC, 0.67f);
        bandSparkles(fx, t, 0xC8FFE6, 4);
    }

    /** Petals let go of the band and tumble down past the shoulders. */
    private static void sakura(FxWriter fx, float t) {
        int[] pinks = {0xFFB3D4, 0xFFD6E7, 0xFF8DBE};
        for (int i = 0; i < 7; i++) {
            float cycle = (t * (0.16f + 0.1f * hash(i, 1, 52)) + hash(i, 2, 52)) % 1f;
            float[] start = bandPoint(hash(i, 3, 52), 0.02f);
            float sway = 0.03f * (float) Math.sin(t * 1.1f + i * 2f);
            fx.sprite(Vec.of(start[0] * 1.08f + sway, start[1] + 0.42f * cycle, start[2] * 1.08f + 0.02f), 0.012f + 0.008f * hash(i, 4, 52), 1f, PETAL, i,
                pinks[i % pinks.length], (float) Math.pow(Math.sin(Math.PI * cycle), 0.6) * 0.95f);
        }
        bandSparkles(fx, t, 0xFFF0F6, 3);
    }

    private static void galaxy(FxWriter fx, int color, float t) {
        int star = WingEffects.mix(color, 0xFFFFFF, 0.65f);
        fx.sprite(Vec.of(0f, KNOT_Y, OUTER + 0.025f), 0.044f, 1f, GLOW, 0, WingEffects.mix(color, 0xF5B8FF, 0.35f), 0.16f);
        bandSparkles(fx, t, star, 4);
        for (int r = 0; r < 2; r++) {
            fx.sprite(Vec.addScaled(tailPoint(CosmeticStyle.GALAXY, r, 0.92f, t), BACK, 0.006f), 0.015f, 1.2f, STAR, r, star, 0.35f + 0.65f * twinkle(t, r + 10));
        }
    }

    private static void storm(FxWriter fx, int color, float t) {
        // Two arcs live at a time, each holding its shape for a short beat before striking elsewhere.
        for (int slot = 0; slot < 3; slot++) {
            float clock = t * 3.2f + slot * 0.37f;
            int beat = (int) Math.floor(clock);
            float life = clock - beat, flash = (float) Math.exp(-life * 3.5f);
            if (hash(beat, slot, 45) < 0.3f) continue;
            float f = hash(beat, slot, 46);
            float[][] arc = new float[7][];
            for (int k = 0; k < arc.length; k++) arc[k] = bandPoint(f + k * 0.028f, (hash(beat, slot * 8 + k, 47) - 0.5f) * 0.1f);
            fx.polyline(arc, 0.024f, BACK, BOLT, slot, color, flash);
        }
        fx.sprite(Vec.of(0f, KNOT_Y, OUTER + 0.08f), 0.24f, 0.6f, GLOW, 0, color, 0.07f);
    }

    /** Glowing lines along the band's top and bottom edges; rgb < 0 cycles the holographic palette. */
    private static void trims(FxWriter fx, int rgb, float alpha) {
        float[][] outline = outline(OUTER + 0.004f);
        for (float y : new float[] {TOP + 0.012f, BOTTOM - 0.012f}) {
            for (int i = 0; i < outline.length; i++) {
                float[] a = outline[i], b = outline[(i + 1) % outline.length];
                float[] face = Vec.normalize(Vec.of(b[1] - a[1], 0f, a[0] - b[0]));
                int colour = rgb >= 0 ? rgb : WingEffects.rainbow(i / (float) outline.length);
                fx.strip(Vec.of(a[0], y + BandanaRenderer.bend(a[0]), a[1]), Vec.of(b[0], y + BandanaRenderer.bend(b[0]), b[1]), 0.012f, 0.012f, face, LINE, i, colour, alpha);
            }
        }
    }

    /** Twinkling points on the back half of the band. */
    private static void bandSparkles(FxWriter fx, float t, int color, int count) {
        for (int i = 0; i < count; i++) {
            fx.sprite(bandPoint(0.08f + i * 0.84f / count, (hash(i, 2, 9) - 0.5f) * 0.08f), 0.014f + 0.012f * hash(i, 3, 9), 1.2f, STAR, i, color, twinkle(t, i * 5 + 3));
        }
    }

    /**
     * A point just off the band's back half: f runs from the right side (0) round the back to the left (1),
     * dy offsets from the band's centre line.
     */
    private static float[] bandPoint(float f, float dy) {
        float angle = (float) Math.PI * (1f - f);
        float x = (float) Math.cos(angle), z = (float) Math.sin(angle);
        float scale = (OUTER + 0.01f) / Math.max(Math.abs(x), Math.abs(z));
        return Vec.of(x * scale, KNOT_Y + dy + BandanaRenderer.bend(x * scale), z * scale);
    }

    private static float twinkle(float t, int i) {
        float s = 0.5f + 0.5f * (float) Math.sin(t * (1.1f + 0.8f * hash(i, 1, 3)) + i * 2.3f);
        return s * s * s;
    }
}
