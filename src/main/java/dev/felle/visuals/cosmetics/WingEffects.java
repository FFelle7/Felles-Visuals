package dev.felle.visuals.cosmetics;

import static dev.felle.visuals.cosmetics.FxWriter.*;
import static dev.felle.visuals.cosmetics.WingSkeleton.*;

/**
 * Light around the wings, attached to the flapping skeleton: blooms that bleed past bright membranes,
 * twinkling stars, crescents, flame tongues and embers, orbit rings and branching lightning.
 * Everything is a function of time, so there is no particle state to keep.
 */
final class WingEffects {
    private static final float TAU = (float) (Math.PI * 2);
    private static final WingSkeleton REST = WingSkeleton.rest();
    private WingEffects() {}

    /** @param aura whether the effects around the wings are shown; off keeps the wings, their smoothed edges and the emblem */
    static void emit(FxWriter fx, CosmeticStyle style, int glow, int tint, WingSkeleton wing, float t, float backZ, boolean aura) {
        if (style.celestial()) {
            if (aura) {
                var d = SkyCollection.design(style);
                int core = mix(d.trim(), 0xFFFFFF, 0.45f);
                for (int side = -1; side <= 1; side += 2) {
                    float[] n = normal(wing, side);
                    // Delicate hairline glow along the classic BAT leading arch.
                    fx.polyline(leading(wing, side, 0.010f), 0.008f, n, LINE, 0, core, 0.34f);
                    float[] tip = Vec.mirror(wing.point(TIP), side);
                    float[] wrist = Vec.mirror(wing.point(WRIST), side);
                    float pulse = 0.70f + 0.30f * (float) Math.sin(t * 3.0f);
                    fx.sprite(tip, 0.072f, 1.38f, STAR, 1, core, pulse);
                    fx.sprite(wrist, 0.135f, 1f, GLOW, 2, d.light(), 0.44f);
                    fx.sprite(wrist, 0.052f, 1.25f, SHARD, 3, d.trim(), 0.92f);
                    int sparkShape = switch (d.aura()) {
                        case Snowfall -> SHARD;
                        case Wildfire -> EMBER;
                        case Moons -> CRESCENT;
                        default -> STAR;
                    };
                    for (int j = 0; j < 4; j++) {
                        float u = (t * 0.34f + j / 4f) % 1f;
                        float[] p = Vec.mirror(wing.scallop(j % 3, u), side);
                        float fade = (float) Math.sin(Math.PI * u);
                        fx.sprite(p, 0.034f, 1.2f, sparkShape, j, j % 2 == 0 ? d.trim() : d.light(), fade * 0.92f);
                    }
                }
            }
            return;
        }
        for (int side : new int[] {1, -1}) {
            if (style != CosmeticStyle.BLACK_VELVET) edges(fx, wing, side, style, tint);
            if (!aura) continue;
            switch (style) {
                case DIVINE_GOLD -> metal(fx, wing, side, t, style, 0xFFC24A, 0xFFE6A8, 0xFFF4D8);
                case CELESTIAL_DIAMOND -> metal(fx, wing, side, t, style, 0x62BEFF, 0xDCF5FF, 0xFFFFFF);
                case SPECTRAL_SILVER -> metal(fx, wing, side, t, style, 0xBEC7E1, 0xF4F5FF, 0xFFFFFF);
                case BLOODMOON -> bloodmoon(fx, wing, side, t);
                case DARKNESS -> darkness(fx, wing, side, t);
                case ECLIPSE -> eclipse(fx, wing, side, t);
                case PRISMATIC -> prismatic(fx, wing, side, t);
                case FIRE -> fire(fx, wing, side, t, glow);
                case GALAXY -> galaxy(fx, wing, side, t, glow);
                case STORM -> storm(fx, wing, side, t, glow);
                case AURORA -> aurora(fx, wing, side, t);
                case SAKURA -> sakura(fx, wing, side, t);
                case NEON -> neon(fx, wing, side, t, glow);
                case ROSE_QUARTZ, TIDEPOOL, THE_ABYSS, THORNROSE, BLEEDING_HEART, GHOST_ORCHID, EMBER_PETAL, NIGHTSHADE, BLACK_VELVET -> selectedSet(fx, wing, side, style, t);
                default -> { }
            }
        }
        int emblem = switch (style) {
            case DIVINE_GOLD -> 0xFFC85A;
            case CELESTIAL_DIAMOND -> 0xA9E7FF;
            case SPECTRAL_SILVER -> 0xE6E8FF;
            case BLOODMOON -> 0xFF4251;
            case DARKNESS -> 0x8D909B;
            case ECLIPSE -> 0xE6ECFF;
            case PRISMATIC -> 0xFFA36E;
            case AURORA -> 0x7CFFC8;
            case SAKURA -> 0xFFC2DC;
            case NEON -> glow;
            default -> -1;
        };
        // A small star embossed on the back between the wings.
        if (emblem >= 0) fx.sprite(Vec.of(0f, 0.125f, backZ + 0.006f), 0.020f, 1.55f, STAR, 0, emblem, 0.65f);
    }

    /**
     * Minecraft draws without multisampling, so polygon outlines stair-step. A soft strip in the surface's own
     * colour over the scalloped edge and the leading finger's silhouette blends them into the background.
     */
    private static void edges(FxWriter fx, WingSkeleton w, int side, CosmeticStyle style, int tint) {
        int[] colours = switch (style) {
            case DIVINE_GOLD -> new int[] {0xD49B34, 0x6E4914};
            case CELESTIAL_DIAMOND -> new int[] {0x62B8FF, 0x2A528A};
            case SPECTRAL_SILVER -> new int[] {0xB8C0D8, 0x52586C};
            case BLOODMOON -> new int[] {0x4A050D, 0x6E0A16};
            case DARKNESS -> new int[] {0x12121C, 0x6E7494};
            case ECLIPSE -> new int[] {0x141824, 0x1E2434};
            case PRISMATIC -> new int[] {0x9D66EA, 0x6D94FF};
            case FIRE -> new int[] {mix(tint, 0x240804, 0.42f), mix(tint, 0x120605, 0.65f)};
            case GALAXY -> new int[] {mix(tint, 0x3A1A66, 0.35f), mix(tint, 0x5A2A96, 0.3f)};
            case STORM -> new int[] {mix(tint, 0x0A0E1B, 0.62f), mix(tint, 0x0A0D18, 0.78f)};
            case SOLID, SERAPH -> new int[] {mix(tint, 0, 0.12f), mix(tint, 0, 0.58f)};
            case AURORA -> new int[] {0x14463F, 0x1B2A4A};
            case SAKURA -> new int[] {0xFF9CC6, 0xF6CBDD};
            case NEON -> new int[] {mix(tint, 0x0A0A12, 0.55f), mix(shiftHue(tint, NEON_SHIFT), 0x0A0A12, 0.55f)};
            case ROSE_QUARTZ -> new int[] {0xE8A6B9, 0xBA788E};
            case TIDEPOOL -> new int[] {0x48BCAA, 0x276A77};
            case THE_ABYSS -> new int[] {0x137F94, 0x103240};
            case THORNROSE -> new int[] {0xE0182F, 0x9C1226};
            case BLEEDING_HEART -> new int[] {0xA0192B, 0x5C0B1B};
            case GHOST_ORCHID -> new int[] {0xA8ABAA, 0x888B8D};
            case EMBER_PETAL -> new int[] {0xAC341C, 0x6A1721};
            case NIGHTSHADE -> new int[] {0x7328A0, 0x451366};
            case BLACK_VELVET -> new int[] {0xB8902E, 0x6E5520};
            // A cape-only look: never on wings, listed for completeness.
            default -> new int[] {tint, tint};
            case FCLIENT -> new int[] {mix(tint, 0x0A0A18, 0.5f), mix(tint, 0x1A1030, 0.5f)};
        };
        float[] n = normal(w, side);
        fx.polyline(trailing(w, side, 0.003f), 0.0055f, n, EDGE, 0, colours[0], 0.9f);
        if (style == CosmeticStyle.GALAXY || WingsRenderer.isSculpted(style)) {
            // Sculpted ribs are slimmer than the default bar; hug the leading bone directly so no offset line floats above the arch.
            fx.polyline(leading(w, side, 0.006f), 0.005f, n, EDGE, 0, colours[1], 0.85f);
            return;
        }
        float[][] silhouette = new float[17][];
        for (int i = 0; i <= 16; i++) silhouette[i] = Vec.mirror(Vec.addScaled(WingsRenderer.leadingSilhouette(w, i / 16f), w.planeNormal, 0.012f), side);
        fx.polyline(silhouette, 0.0055f, n, EDGE, 0, colours[1], 0.9f);
    }

    private static void metal(FxWriter fx, WingSkeleton w, int side, float t, CosmeticStyle style, int accent, int pale, int brightest) {
        float[] n = normal(w, side);
        // Clean backlit filigree rims without muddy glow washout over the panels.
        float[][] edge = trailing(w, side, 0.010f);
        fx.polyline(edge, 0.022f, n, LINE, 0, accent, 0.28f);
        fx.polyline(edge, 0.0065f, n, LINE, 0, pale, 0.42f);
        float[][] top = leading(w, side, 0.013f);
        fx.polyline(top, 0.016f, n, LINE, 0, accent, 0.22f);
        fx.polyline(top, 0.0055f, n, LINE, 0, brightest, 0.34f);

        // A crisp specular glint glides gracefully along the leading arch.
        float sweep = fract(t * (style == CosmeticStyle.SPECTRAL_SILVER ? 0.28f : 0.22f) + (side > 0 ? 0f : 0.48f));
        fx.sprite(Vec.mirror(Vec.addScaled(w.leadingEdge(0.08f + 0.90f * sweep), w.planeNormal, 0.022f), side),
            0.034f, 1.15f, STAR, 2, brightest, 0.72f * (float) Math.sin(Math.PI * sweep));

        if (style == CosmeticStyle.CELESTIAL_DIAMOND) {
            // Crisp floating cut-diamond shards and pinpoint diamond fire.
            float[][] shards = {{1.14f, 0.14f}, {0.96f, 0.38f}, {0.78f, -0.09f}, {0.48f, -0.18f}, {0.62f, 0.52f}, {1.22f, 0.28f}};
            for (int i = 0; i < shards.length; i++) {
                float bob = 0.014f * (float) Math.sin(t * 0.85f + i * 1.5f);
                float size = 0.019f + 0.016f * hash(i, 3, side + 4);
                boolean star = i % 3 == 0;
                fx.sprite(at(w, side, shards[i][0], shards[i][1] + bob, 0.07f), size, star ? 1.35f : 1.55f,
                    star ? STAR : SHARD, i, star ? brightest : pale, 0.14f + 0.76f * twinkle(t, i * 5 + side * 11));
            }
            dust(fx, w, side, t, pale, 4, 0.14f);
        } else if (style == CosmeticStyle.SPECTRAL_SILVER) {
            // Ethereal moonlit sterling motes drifting softly off the scalloped tips.
            float[][] stars = {{1.16f, 0.14f}, {0.94f, -0.05f}, {0.58f, -0.18f}, {0.82f, 0.48f}, {0.42f, 0.52f}};
            for (int i = 0; i < stars.length; i++) {
                float bob = 0.012f * (float) Math.sin(t * 0.65f + i * 1.9f);
                fx.sprite(at(w, side, stars[i][0], stars[i][1] + bob, 0.06f), 0.018f + 0.014f * hash(i, 4, side + 6), 1.25f,
                    STAR, i, brightest, 0.12f + 0.72f * twinkle(t, i * 7 + side * 5));
            }
            for (int i = 0; i < 6; i++) {
                int seed = i + (side > 0 ? 13 : 41);
                float life = fract(t * (0.14f + 0.05f * hash(seed, 2, 19)) + hash(seed, 1, 29));
                float fade = (float) Math.sin(Math.PI * life);
                float[] hem = w.scallop(i % 3, 0.18f + 0.66f * hash(seed, 3, 37));
                float sway = 0.022f * (float) Math.sin(3.4f * life + seed);
                float[] p = Vec.mirror(Vec.of(hem[0] + sway, hem[1] - 0.15f * life, hem[2] + 0.03f + 0.02f * life), side);
                fx.sprite(p, 0.008f + 0.004f * (1f - life), 1f, EMBER, seed, i % 2 == 0 ? brightest : accent, fade * 0.62f);
            }
        } else {
            // Divine Gold: sanctuary four-point stars and fine rising gold-leaf motes.
            float[][] stars = {{1.15f, 0.13f}, {0.98f, 0.37f}, {0.82f, -0.08f}, {0.48f, -0.19f}, {0.64f, 0.52f}};
            for (int i = 0; i < stars.length; i++) {
                float bob = 0.014f * (float) Math.sin(t * 0.75f + i * 1.4f);
                float size = 0.020f + 0.016f * hash(i, 3, side + 2);
                fx.sprite(at(w, side, stars[i][0], stars[i][1] + bob, 0.07f), size, 1.3f,
                    STAR, i, i % 2 == 0 ? brightest : pale, 0.15f + 0.78f * twinkle(t, i * 3 + side * 17));
            }
            dust(fx, w, side, t, accent, 6, 0.15f);
        }
    }

    /** A handful of surface-attached accents; these sets never grow the large light clouds of older looks. */
    private static void selectedSet(FxWriter fx, WingSkeleton w, int side, CosmeticStyle style, float t) {
        int color = selectedAccent(style);
        // Thornrose: a thin red light along the scalloped edge and the leading finger, as if lit from behind.
        if (style == CosmeticStyle.THORNROSE) luminousRim(fx, w, side, 0xFF2038, 0.5f);
        if (style == CosmeticStyle.ROSE_QUARTZ) {
            // Soft pearlescent blush rim along the scallops plus delicate floating quartz shards & warm champagne glints.
            float[] n = normal(w, side);
            float[][] edge = trailing(w, side, 0.009f);
            fx.polyline(edge, 0.020f, n, LINE, 0, 0xF2B2C4, 0.22f);
            fx.polyline(edge, 0.006f, n, LINE, 0, 0xFFF0F5, 0.30f);
            float[][] shards = {{1.10f, 0.15f}, {0.90f, 0.38f}, {0.72f, -0.07f}, {0.50f, 0.48f}, {0.42f, -0.15f}};
            for (int i = 0; i < shards.length; i++) {
                float bob = 0.012f * (float) Math.sin(t * 0.7f + i * 1.7f);
                boolean star = i % 2 == 1;
                fx.sprite(at(w, side, shards[i][0], shards[i][1] + bob, 0.06f), star ? 0.016f : 0.018f, star ? 1.25f : 1.4f,
                    star ? STAR : SHARD, i, star ? 0xFFF2EE : 0xF8C8D6, 0.16f + 0.68f * twinkle(t, i * 4 + side * 9));
            }
            return;
        }
        if (style == CosmeticStyle.THE_ABYSS) {
            // Delicate backlit bioluminescent aqua rim along the scalloped lower edge, echoing the jellyfish cape.
            float[] n = normal(w, side);
            float[][] edge = trailing(w, side, 0.010f);
            fx.polyline(edge, 0.024f, n, LINE, 0, 0x109EC4, 0.24f);
            fx.polyline(edge, 0.007f, n, LINE, 0, 0x3ADCF0, 0.16f);
            for (int i = 0; i < 5; i++) {
                int seed = i + (side > 0 ? 4 : 23);
                float life = fract(t * (0.13f + 0.05f * hash(seed, 3, 70)) + hash(seed, 1, 76));
                float fade = (float) Math.sin(life * Math.PI);
                float[] hem = w.scallop(i % 3, 0.18f + 0.68f * hash(seed, 4, 82));
                float sway = 0.024f * (float) Math.sin(3.5f * life + seed);
                float[] p = Vec.mirror(Vec.of(hem[0] + sway, hem[1] - 0.14f * life, hem[2] + 0.035f + 0.025f * life), side);
                fx.sprite(p, 0.0085f + 0.0045f * hash(seed, 5, 82), 1f, EMBER, seed, i % 2 == 0 ? 0x5EF0F5 : 0x18B8DC, fade * 0.68f);
            }
            return;
        }
        if (style == CosmeticStyle.BLEEDING_HEART) {
            float[] n = normal(w, side);
            for (int i = 0; i < 2; i++) {
                float life = fract(t * 0.24f + hash(i, side + 3, 71));
                float[] at = Vec.mirror(Vec.addScaled(w.point(i == 0 ? TIP : F2), w.planeNormal, 0.018f), side);
                at[1] += 0.02f + 0.30f * life * life;
                fx.strip(Vec.add(at, Vec.of(0, -0.024f - life * 0.015f, 0)), at, 0.003f, 0.010f, n, DROP, i,
                        color, (1f - smooth01((life - 0.7f) / 0.3f)) * 0.72f);
            }
            return;
        }
        if (style == CosmeticStyle.EMBER_PETAL) {
            for (int i = 0; i < 4; i++) {
                float life = fract(t * (0.14f + hash(i, 3, 72) * 0.06f) + hash(i, side + 4, 73));
                float[] at = at(w, side, 0.32f + 0.78f * hash(i, 6, 74) + (life - 0.5f) * 0.12f,
                        0.1f + life * 0.42f, 0.035f);
                fx.sprite(at, 0.012f + hash(i, 3, 75) * 0.009f, 1f, PETAL, i, i % 2 == 0 ? 0xE65B26 : 0xA7282B,
                        (float) Math.sin(life * Math.PI) * 0.70f);
            }
            return;
        }
        // Small details belong to the material. Quartz catches a travelling highlight, bubbles rise,
        // bioluminescence pulses in place and the floral sets shed a few different kinds of pollen.
        for (int i = 0; i < 4; i++) {
            int seed = i + (side > 0 ? 2 : 19);
            float life = fract(t*(0.17f + 0.07f*hash(seed,3,70)) + hash(seed,1,76));
            float fade = (float)Math.sin(life*Math.PI);
            float span = 0.24f + 0.76f*hash(seed,4,82);
            float y = 0.08f + 0.23f*hash(seed,5,82);
            switch (style) {
                case TIDEPOOL -> fx.sprite(at(w,side,span + 0.023f*(float)Math.sin(5f*life+seed),y-0.20f*life,0.055f),
                    0.011f+0.014f*life,1f,BUBBLE,seed,color,fade*0.85f);
                case ROSE_QUARTZ -> fx.sprite(at(w,side,span,y,0.04f),0.016f+0.009f*fade,1.3f,SHARD,seed,
                    mix(color,0xFFF2EC,0.35f),0.72f*fade*fade*fade*fade);
                case THE_ABYSS -> { }
                case NIGHTSHADE, GHOST_ORCHID -> {
                    float sway = 0.035f*(float)Math.sin(5f*life+seed);
                    fx.sprite(at(w,side,span+sway,y+(style == CosmeticStyle.NIGHTSHADE ? 0.13f : -0.19f)*life,0.055f+0.035f*life),
                        style == CosmeticStyle.GHOST_ORCHID ? 0.018f : 0.012f,1.1f,
                        style == CosmeticStyle.GHOST_ORCHID ? PETAL : EMBER,seed,color,fade*0.60f);
                }
                case BLACK_VELVET -> {
                    if (i == 0) fx.sprite(Vec.mirror(w.leadingEdge(0.60f+0.34f*life), side),
                        0.017f,1.1f,STAR,seed,color,0.72f*fade*fade*fade);
                }
                default -> { }
            }
        }
    }
    static int selectedAccent(CosmeticStyle style) {
        return switch (style) {
            case ROSE_QUARTZ -> 0xEDB5C4;
            case TIDEPOOL -> 0x78EEDC;
            case THE_ABYSS -> 0x1ABAD8;
            case THORNROSE -> 0xE0203C;
            case BLEEDING_HEART -> 0xE81935;
            case GHOST_ORCHID -> 0xE0E2D9;
            case EMBER_PETAL -> 0xDD4B2B;
            case NIGHTSHADE -> 0x9B41CE;
            case BLACK_VELVET -> 0xD4A84A;
            default -> 0xFFFFFF;
        };
    }

    /** Restrained backlit garnet rims, subtle dark crimson mist, and slow-forming drops from the outer tips. */
    private static void bloodmoon(FxWriter fx, WingSkeleton w, int side, float t) {
        float[] n = normal(w, side);
        float[][] edge = trailing(w, side, 0.012f);
        fx.polyline(edge, 0.026f, n, LINE, 0, 0x7A0410, 0.26f);
        fx.polyline(edge, 0.008f, n, LINE, 0, 0xA80614, 0.20f);
        float[][] top = new float[17][];
        for (int i = 0; i <= 16; i++) top[i] = Vec.mirror(Vec.addScaled(WingsRenderer.leadingSilhouette(w, i / 16f), w.planeNormal, 0.013f), side);
        fx.polyline(top, 0.014f, n, LINE, 0, 0x900614, 0.22f);
        for (int i = 0; i < 2; i++) {
            float bob = (float) Math.sin(t * 0.45f + i * 2.1f) * 0.03f;
            float strength = 0.032f + 0.015f * (float) Math.sin(t * 0.6f + i * 1.3f);
            fx.sprite(at(w, side, 0.34f + 0.30f * i, 0.24f + bob, 0.05f), 0.20f, 1f, GLOW, i, 0x7A000E, strength);
        }
        int[] tips = {TIP, F1, F2};
        for (int i = 0; i < 3; i++) drop(fx, Vec.mirror(Vec.addScaled(w.point(tips[i]), w.planeNormal, 0.012f), side), n, t, i * 11 + (side + 1) * 17);
    }

    /** A restrained drop that swells at {@code from}, releases and fades cleanly before reaching the legs. */
    private static void drop(FxWriter fx, float[] from, float[] n, float t, int seed) {
        float life = fract(t * (0.20f + 0.09f * hash(seed, 2, 3)) + hash(seed, 7, 5));
        float swell = Math.min(1f, life / 0.58f), fall = Math.max(0f, (life - 0.58f) / 0.42f);
        float size = 0.006f + 0.0085f * swell;
        float headY = from[1] + 0.010f + size + 0.62f * fall * fall;
        float length = size * (1.7f + 3.4f * fall);
        float[] head = Vec.of(from[0], headY, from[2]), tail = Vec.of(from[0], headY - length, from[2]);
        fx.strip(tail, head, 0.002f, size, n, DROP, seed, 0x980412, 0.85f * (1f - smooth01((fall - 0.55f) / 0.45f)));
    }

    /** Ink-black shadow tendrils, a razor-thin cold event-horizon rim, and faint starlight drawn inward. */
    private static void darkness(FxWriter fx, WingSkeleton w, int side, float t) {
        float[] n = normal(w, side);
        float[][] edge = trailing(w, side, 0.009f);
        fx.polyline(edge, 0.016f, n, LINE, 0, 0x7A84B8, 0.20f);
        fx.polyline(edge, 0.005f, n, LINE, 0, 0xD2DAFF, 0.32f);
        float[][] top = leading(w, side, 0.012f);
        fx.polyline(top, 0.006f, n, LINE, 0, 0xB8C2F0, 0.24f);
        // Shadow wisps curl cleanly off all three moving scallops while tiny starlight motes spiral inward.
        for (int i = 0; i < 9; i++) {
            int seed = i + (side < 0 ? 17 : 0);
            float life = fract(t * (0.21f + 0.06f * hash(seed, 4, 3)) + hash(seed, 9, 2));
            float[] hem = w.scallop(i % 3, 0.12f + 0.74f * hash(seed, 12, 5));
            float[] at = Vec.lerp(hem, w.point(HUB), life * 0.26f);
            at = Vec.addScaled(at, w.planeNormal, 0.009f + life * 0.012f);
            float fade = (float) Math.sin(Math.PI * life);
            fx.sprite(Vec.mirror(at, side), 0.034f + life * 0.044f, 0.78f, SMOKE, seed, 0x0B0814, fade * 0.76f);
            if (i % 2 == 0) {
                float pull = 0.08f + life * 0.80f;
                float[] mote = Vec.lerp(hem, w.point(HUB), pull);
                mote[1] -= 0.025f * (float) Math.sin(Math.PI * pull);
                fx.sprite(Vec.mirror(Vec.addScaled(mote, w.planeNormal, 0.014f), side), 0.009f,
                    1f, EMBER, seed, 0xC8D2FF, fade * 0.78f);
            }
        }
    }

    private static float smooth01(float x) { x = Math.clamp(x, 0f, 1f); return x * x * (3f - 2f * x); }
    private static float fract(float x) { return x - (float) Math.floor(x); }

    /** Two narrow layers make only the metal edging glow, without lighting the membrane. */
    private static void luminousRim(FxWriter fx, WingSkeleton w, int side, int color, float alpha) {
        float[] n = normal(w, side);
        float[][] edge = trailing(w, side, 0.018f);
        fx.polyline(edge, 0.024f, n, LINE, 0, color, alpha * 0.45f);
        fx.polyline(edge, 0.009f, n, LINE, 0, color, alpha);
        float[][] rim = new float[17][];
        for (int i = 0; i <= 16; i++) rim[i] = Vec.mirror(Vec.addScaled(WingsRenderer.leadingSilhouette(w, i / 16f), w.planeNormal, 0.018f), side);
        fx.polyline(rim, 0.012f, n, LINE, 0, color, alpha);
    }

    private static void eclipse(FxWriter fx, WingSkeleton w, int side, float t) {
        int moon = 0xFFEFCB, silver = 0xD9E1F6;
        float[] n = normal(w, side);
        fx.sprite(at(w, side, 0.56f, 0.14f, 0.07f), 0.2f, 1f, GLOW, 0, moon, 0.2f);
        fx.polyline(leading(w, side, 0.03f), 0.02f, n, LINE, 0, silver, 0.1f);
        fx.polyline(trailing(w, side, 0.01f), 0.016f, n, LINE, 0, silver, 0.08f);
        float[][] moons = {{1.2f, 0.05f, 0.05f}, {0.96f, -0.15f, 0.038f}, {0.8f, 0.56f, 0.044f}};
        for (int i = 0; i < moons.length; i++) {
            float bob = 0.02f * (float) Math.sin(t * 0.7f + i * 2f + side);
            float[] at = at(w, side, moons[i][0], moons[i][1] + bob, 0.08f);
            fx.sprite(at, moons[i][2], 1f, CRESCENT, side > 0 ? 0 : 1, moon, 0.75f + 0.25f * (float) Math.sin(t * 1.1f + i));
        }
        float[][] stars = {{1.16f, 0.3f}, {0.68f, -0.12f}, {0.42f, 0.6f}, {1.33f, 0.18f}, {0.95f, 0.5f}, {0.2f, 0.55f}, {0.8f, 0.01f}};
        for (int i = 0; i < stars.length; i++) {
            fx.sprite(at(w, side, stars[i][0], stars[i][1], 0.09f), 0.022f + 0.028f * hash(i, 4, side + 3), 1.1f, STAR, i, silver, 0.1f + 0.9f * twinkle(t, i * 5 + side));
        }
    }

    private static void prismatic(FxWriter fx, WingSkeleton w, int side, float t) {
        float[] n = normal(w, side);
        // Clean, razor-sharp dichroic iridescent rim hugging the scallops and leading arch (no muddy washout clouds).
        float[][] edge = trailing(w, side, 0.010f);
        for (int k = 0; k + 1 < edge.length; k++) {
            int hue = rainbow(k / (float) edge.length + t * 0.07f);
            fx.strip(edge[k], edge[k + 1], 0.018f, 0.018f, n, LINE, 0, hue, 0.30f);
            fx.strip(edge[k], edge[k + 1], 0.0055f, 0.0055f, n, LINE, 0, mix(hue, 0xFFFFFF, 0.45f), 0.46f);
        }
        float[][] top = leading(w, side, 0.013f);
        for (int k = 0; k + 1 < top.length; k++) {
            int hue = rainbow(0.45f + k / (float) top.length + t * 0.07f);
            fx.strip(top[k], top[k + 1], 0.013f, 0.013f, n, LINE, 0, hue, 0.26f);
        }
        // A sharp prism glint glides along the leading crystal rib.
        float f = (t * 0.28f + (side > 0 ? 0f : 0.5f)) % 1f;
        fx.sprite(Vec.mirror(Vec.addScaled(w.leadingEdge(0.06f + 0.90f * f), w.planeNormal, 0.022f), side),
            0.038f, 1.3f, STAR, 2, 0xFFFFFF, 0.85f * (float) Math.sin(Math.PI * f));
        float[][] jewels = {{1.14f, 0.12f}, {0.96f, 0.38f}, {0.78f, -0.09f}, {0.48f, -0.18f}, {0.58f, 0.52f}, {1.22f, 0.28f}};
        for (int i = 0; i < jewels.length; i++) {
            float bob = 0.012f * (float) Math.sin(t * 0.8f + i * 1.6f);
            boolean shard = i % 2 == 0;
            float size = 0.017f + 0.015f * hash(i, 8, side + 4);
            int hue = mix(rainbow(i * 0.21f + t * 0.06f), 0xFFFFFF, shard ? 0.25f : 0.45f);
            fx.sprite(at(w, side, jewels[i][0], jewels[i][1] + bob, 0.07f), size, shard ? 1.45f : 1.3f,
                shard ? SHARD : STAR, i, hue, 0.14f + 0.78f * twinkle(t, i * 3 + side * 7));
        }
    }

    private static void fire(FxWriter fx, WingSkeleton w, int side, float t, int color) {
        float[] n = normal(w, side);
        int hot = mix(color, 0xFFF5CC, 0.56f);
        int deep = mix(color, 0x5A0A04, 0.45f);
        // Dual-layer sculpted swept-back flames: deeper outer crimson-amber tongues cradling a hotter gold inner core.
        int segments = 20;
        float[][] base = new float[segments + 1][], top = new float[segments + 1][], innerTop = new float[segments + 1][];
        for (int i = 0; i <= segments; i++) {
            float f = i / (float) segments;
            float[] spar = w.leadingEdge(0.04f + 0.96f * f);
            float[] root = Vec.addScaled(spar, w.planeNormal, 0.012f);
            float fan = (float) Math.pow(Math.sin(Math.PI * f), 1.12);
            float gust = (float) Math.sin(5.4f * f - 2.1f * t + side);
            float height = (0.030f + 0.23f * fan) * (1f + 0.18f * gust);
            base[i] = Vec.mirror(root, side);
            top[i] = Vec.mirror(Vec.of(root[0] + height * (0.36f + 0.44f * f + 0.12f * gust),
                root[1] - height * 0.94f, root[2] + height * 0.15f), side);
            float ih = height * 0.54f;
            innerTop[i] = Vec.mirror(Vec.of(root[0] + ih * (0.30f + 0.36f * f),
                root[1] - ih * 0.92f, root[2] + 0.022f + ih * 0.10f), side);
        }
        fx.ribbon(base, top, FLAME, side > 0 ? 3 : 7, deep, 0.72f);
        fx.ribbon(base, top, FLAME, side > 0 ? 5 : 9, color, 0.92f);
        fx.ribbon(base, innerTop, FLAME, side > 0 ? 11 : 17, hot, 0.85f);
        // Razor-crisp glowing molten rim along the scalloped hem and trailing tips.
        float[][] edge = trailing(w, side, 0.009f);
        fx.polyline(edge, 0.024f, n, LINE, 0, color, 0.38f);
        fx.polyline(edge, 0.007f, n, LINE, 0, hot, 0.58f);
        float sweep = fract(t * 0.30f + (side > 0 ? 0f : 0.48f));
        fx.sprite(Vec.mirror(Vec.addScaled(w.leadingEdge(0.08f + 0.88f * sweep), w.planeNormal, 0.025f), side),
            0.042f, 1.25f, GLOW, 2, hot, 0.58f * (float) Math.sin(Math.PI * sweep));
        for (int i = 0; i < 14; i++) {
            int seed = i + (side > 0 ? 11 : 37);
            float life = fract(t * (0.50f + 0.30f * hash(seed, 1, 2)) + hash(seed, 2, 5));
            float[] root = i < 8 ? w.leadingEdge(0.12f + 0.84f * hash(seed, 3, 7))
                : w.scallop(i % 3, 0.15f + 0.70f * hash(seed, 3, 11));
            float drift = life * (0.09f + 0.07f * (float) Math.sin(5.2f * life + seed));
            float[] p = Vec.mirror(Vec.of(root[0] + drift, root[1] - 0.04f - life * (0.26f + 0.24f * hash(seed, 4, 2)),
                root[2] + 0.03f + life * 0.07f), side);
            float fade = smooth01(life / 0.10f) * (1f - smooth01((life - 0.45f) / 0.55f));
            fx.sprite(p, 0.0075f + 0.0040f * (1f - life), 1.6f, i % 4 == 0 ? EMBER : CINDER, seed,
                i % 3 == 0 ? hot : color, fade);
            if (i % 4 == 0) fx.sprite(p, 0.020f, 1f, GLOW, seed, color, fade * 0.35f);
        }
    }
    private static void galaxy(FxWriter fx, WingSkeleton w, int side, float t, int color) {
        // Restrained cosmic mist hugging the upper wing arch, a delicate luminous edge and a few crisp pinprick stars.
        float[] n = normal(w, side);
        int soft = mix(color, 0xF5B8FF, 0.42f), star = mix(color, 0xFFFFFF, 0.68f);
        float[][] top = leading(w, side, 0.014f);
        fx.polyline(top, 0.028f, n, LINE, 0, soft, 0.15f);
        fx.polyline(top, 0.007f, n, LINE, 0, star, 0.34f);
        float[][] edge = trailing(w, side, 0.009f);
        fx.polyline(edge, 0.022f, n, LINE, 0, color, 0.14f);
        fx.polyline(edge, 0.006f, n, LINE, 0, soft, 0.24f);
        // Ethereal nebula haze tucked behind the upper crest.
        fx.sprite(at(w, side, 0.56f, -0.14f, 0.03f), 0.24f, 0.55f, GLOW, 0, soft, 0.09f);
        fx.sprite(at(w, side, 0.96f, -0.02f, 0.04f), 0.22f, 0.55f, GLOW, 1, color, 0.08f);
        fx.sprite(at(w, side, 0.68f, 0.15f, 0.06f), 0.14f, 0.8f, GLOW, 2, star, 0.07f);
        // A sparse dusting of crisp, small stars along the upper arch and outer tips.
        float[][] stars = {{1.24f, 0.12f, 0.028f}, {1.06f, -0.04f, 0.020f}, {0.84f, -0.16f, 0.022f}, {0.48f, -0.22f, 0.024f}, {0.86f, 0.42f, 0.018f}};
        for (int i = 0; i < stars.length; i++) {
            fx.sprite(at(w, side, stars[i][0], stars[i][1], 0.06f), stars[i][2], 1.25f, STAR, i, star, 0.20f + 0.72f * twinkle(t, i * 5 + side * 3));
        }
        // Subtle fine stardust specks near the arched rim.
        for (int i = 0; i < 6; i++) {
            float cycle = fract(t * (0.09f + 0.04f * hash(i, 2, side + 8)) + hash(i, 5, side + 2));
            float along = 0.25f + 0.72f * hash(i, 6, side + 8);
            float[] arch = w.leadingEdge(along);
            float[] p = Vec.mirror(Vec.of(arch[0] + 0.03f * (float) Math.sin(t + i), arch[1] - 0.03f - cycle * 0.12f, arch[2] + 0.03f), side);
            fx.sprite(p, 0.007f, 1f, EMBER, i, soft, (float) Math.sin(Math.PI * cycle) * 0.65f);
        }
    }

    /**
     * Northern lights standing on the wing: two curtains of rays rise from the leading edge and sway, the rims
     * carry a thin line of the same light, and a few stars and motes hang in the dark around it.
     */
    private static void aurora(FxWriter fx, WingSkeleton w, int side, float t) {
        float[] n = normal(w, side);
        int mint = 0x48E8AE, violet = 0x987CEA;
        for (int layer = 0; layer < 2; layer++) {
            int samples = 18;
            float[][] base = new float[samples + 1][], top = new float[samples + 1][];
            for (int i = 0; i <= samples; i++) {
                float f = i / (float) samples;
                float[] at = w.leadingEdge(0.035f + 0.93f * f);
                float taper = (float) Math.sin(Math.PI * f);
                float wave = (float) Math.sin(7.6f * f + 0.72f * t + 2.1f * layer + side * 0.32f);
                float height = taper * (0.27f + 0.11f * wave) * (1.0f - 0.24f * layer);
                float[] foot = Vec.addScaled(at, w.planeNormal, 0.006f + layer * 0.014f);
                base[i] = Vec.mirror(foot, side);
                top[i] = Vec.mirror(Vec.add(foot, Vec.of(taper * wave * 0.065f, -height,
                    taper * (0.04f + 0.08f * layer))), side);
            }
            fx.ribbon(base, top, CURTAIN, layer * 7 + (side > 0 ? 0 : 3), layer == 0 ? mint : violet, layer == 0 ? 0.76f : 0.58f);
        }
        fx.polyline(trailing(w, side, 0.006f), 0.013f, n, LINE, 0, mint, 0.33f);
        for (int i = 0; i < 4; i++) {
            float[] edge = w.leadingEdge((i + 0.5f) / 4f);
            edge[1] -= 0.028f + 0.12f * hash(i, side + 2, 31);
            fx.sprite(Vec.mirror(edge, side), 0.021f, 1.18f, STAR, i, 0xD3DCFF, twinkle(t, i * 7 + side) * 0.76f);
        }
    }

    /** Blossom in a breeze: a soft pink glow in the lobes, pale rims, and petals that tumble down out of the wings. */
    private static void sakura(FxWriter fx, WingSkeleton w, int side, float t) {
        float[] n = normal(w, side);
        fx.sprite(at(w, side, 0.7f, -0.1f, 0.1f), 0.6f, 0.9f, GLOW, 0, 0xFF8FC0, 0.11f);
        fx.sprite(at(w, side, 0.45f, 0.5f, 0.08f), 0.4f, 1f, GLOW, 0, 0xFFB0D2, 0.09f);
        fx.polyline(trailing(w, side, 0.014f), 0.03f, n, LINE, 0, 0xFF9CCB, 0.4f);
        fx.polyline(trailing(w, side, 0.014f), 0.008f, n, LINE, 0, 0xFFF2F8, 0.6f);
        float[][] rim = new float[17][];
        for (int i = 0; i <= 16; i++) rim[i] = Vec.mirror(Vec.addScaled(WingsRenderer.leadingSilhouette(w, i / 16f), w.planeNormal, 0.016f), side);
        fx.polyline(rim, 0.02f, n, LINE, 0, 0xFFE3EF, 0.45f);
        int[] pinks = {0xFFB3D4, 0xFFD6E7, 0xFF8DBE, 0xFFF0F6};
        for (int i = 0; i < 18; i++) {
            float speed = 0.1f + 0.07f * hash(i, 2, side + 14);
            float cycle = (t * speed + hash(i, 3, side + 14)) % 1f;
            float x = 0.18f + 1.0f * hash(i, 4, side + 14) + 0.07f * (float) Math.sin(t * 0.9f + i * 1.7f) + 0.18f * cycle;
            float y = -0.42f + 0.8f * hash(i, 5, side + 14) + cycle * 0.95f;
            float size = 0.022f + 0.02f * hash(i, 6, side + 14);
            fx.sprite(at(w, side, x, y, 0.08f + 0.1f * hash(i, 7, side + 14)), size, 1f, PETAL, i + (side > 0 ? 0 : 40), pinks[i % pinks.length],
                (float) Math.pow(Math.sin(Math.PI * cycle), 0.6) * 0.95f);
        }
        float[][] glints = {{1.12f, -0.2f}, {0.92f, 0.42f}, {0.5f, 0.95f}, {0.3f, -0.5f}, {1.2f, 0.1f}, {0.7f, -0.6f}};
        for (int i = 0; i < glints.length; i++) {
            fx.sprite(at(w, side, glints[i][0], glints[i][1], 0.1f), 0.018f + 0.022f * hash(i, 8, side + 4), 1.4f, STAR, i, 0xFFF4F9, 0.1f + 0.9f * twinkle(t, i * 7 + side * 3));
        }
    }

    /** How far round the colour wheel a neon wing's second tube sits from the chosen one. */
    static final float NEON_SHIFT = 0.36f;

    /** Hard light: laser-thin outlines in two neon colours, a glint racing along the blade and data bits lifting off it. */
    private static void neon(FxWriter fx, WingSkeleton w, int side, float t, int color) {
        float[] n = normal(w, side);
        int second = shiftHue(color, NEON_SHIFT);
        float[][] edge = trailing(w, side, 0.016f);
        fx.polyline(edge, 0.045f, n, LINE, 0, second, 0.3f);
        fx.polyline(edge, 0.011f, n, LINE, 0, mix(second, 0xFFFFFF, 0.35f), 0.95f);
        float[][] rim = new float[17][];
        for (int i = 0; i <= 16; i++) rim[i] = Vec.mirror(Vec.addScaled(WingsRenderer.leadingSilhouette(w, i / 16f), w.planeNormal, 0.018f), side);
        fx.polyline(rim, 0.04f, n, LINE, 0, color, 0.3f);
        fx.polyline(rim, 0.011f, n, LINE, 0, mix(color, 0xFFFFFF, 0.35f), 0.95f);
        float f = (t * 0.45f + (side > 0 ? 0f : 0.5f)) % 1f;
        fx.sprite(Vec.mirror(Vec.addScaled(w.leadingEdge(f), w.planeNormal, 0.035f), side), 0.07f, 1.2f, STAR, 2, 0xFFFFFF, (float) Math.sin(Math.PI * f));
        fx.sprite(Vec.mirror(Vec.addScaled(w.leadingEdge(1.05f), w.planeNormal, 0.03f), side), 0.05f, 1.4f, STAR, 1, mix(color, 0xFFFFFF, 0.5f), 0.4f + 0.6f * twinkle(t, 4));
        fx.sprite(at(w, side, 0.75f, 0.05f, 0.1f), 0.6f, 0.7f, GLOW, 0, color, 0.07f);
        fx.sprite(at(w, side, 0.5f, 0.35f, 0.08f), 0.4f, 0.8f, GLOW, 0, second, 0.06f);
        for (int i = 0; i < 16; i++) {
            float cycle = (t * (0.22f + 0.2f * hash(i, 2, side + 21)) + hash(i, 3, side + 21)) % 1f;
            float x = 0.2f + 1.05f * hash(i, 4, side + 21), y = 0.5f - 0.9f * hash(i, 5, side + 21) - cycle * 0.5f;
            fx.sprite(at(w, side, x, y, 0.09f), 0.008f + 0.008f * hash(i, 6, side + 21), 1f, PIXEL, i, i % 2 == 0 ? color : second, (float) Math.sin(Math.PI * cycle) * 0.9f);
        }
    }

    /** Turns a colour round the colour wheel by {@code turns}; greys stay grey. */
    static int shiftHue(int rgb, float turns) {
        float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), delta = max - min;
        if (delta < 0.02f) return rgb & 0xFFFFFF;
        float hue = max == r ? ((g - b) / delta + 6f) % 6f : max == g ? (b - r) / delta + 2f : (r - g) / delta + 4f;
        hue = ((hue / 6f + turns) % 1f + 1f) % 1f * 6f;
        float chroma = delta, x = chroma * (1f - Math.abs(hue % 2f - 1f));
        float[] c = hue < 1 ? new float[] {chroma, x, 0} : hue < 2 ? new float[] {x, chroma, 0} : hue < 3 ? new float[] {0, chroma, x}
            : hue < 4 ? new float[] {0, x, chroma} : hue < 5 ? new float[] {x, 0, chroma} : new float[] {chroma, 0, x};
        return Math.round((c[0] + min) * 255f) << 16 | Math.round((c[1] + min) * 255f) << 8 | Math.round((c[2] + min) * 255f);
    }

    /**
     * Crisp, high-voltage arcs snapping cleanly from the wing's arch and tips over a thin ion rim.
     */
    private static void storm(FxWriter fx, WingSkeleton w, int side, float t, int color) {
        float[] n = normal(w, side);
        int core = mix(color, 0xFFFFFF, 0.82f);
        // Subtle electric ion edging so the dark thunderhead wings read crisply against any sky.
        float[][] edge = trailing(w, side, 0.009f);
        fx.polyline(edge, 0.018f, n, LINE, 0, color, 0.24f);
        fx.polyline(edge, 0.0055f, n, LINE, 0, core, 0.36f);
        float[][] top = leading(w, side, 0.012f);
        fx.polyline(top, 0.012f, n, LINE, 0, color, 0.22f);
        for (int slot = 0; slot < 5; slot++) {
            float clock = t * (1.5f + 0.6f * hash(slot, 1, side + 30)) + hash(slot, 2, side + 30);
            int beat = (int) Math.floor(clock);
            if (hash(beat, slot, side + 31) < 0.24f) continue;
            float flash = (float) Math.exp(-(clock - beat) * 2.8f);
            int seed = beat * 97 + slot * 13 + (side > 0 ? 0 : 7);
            float[] start = outlinePoint(hash(seed, 1, 5));
            float angle = (float) Math.atan2(start[1] - 0.16f, start[0] - 0.45f) + (hash(seed, 2, 5) - 0.5f) * 0.85f;
            float length = 0.12f + 0.11f * hash(seed, 3, 5);
            float[][] main = Lightning.strike(start[0], start[1], angle, length, 4, 0.46f, seed);
            bolt(fx, w, side, main, 0.028f, n, color, core, flash);
            for (int f = 0; f < 2; f++) {
                float[] from = main[4 + f * 5];
                float forkAngle = angle + (hash(seed, f, 6) > 0.5f ? 1f : -1f) * (0.42f + 0.48f * hash(seed, f, 7));
                float[][] fork = Lightning.strike(from[0], from[1], forkAngle, length * (0.30f + 0.22f * hash(seed, f, 8)), 3, 0.50f, seed + f + 1);
                bolt(fx, w, side, fork, 0.019f, n, color, core, flash * 0.78f);
            }
        }
        // Sparse crisp static sparks dancing near the wingtips.
        for (int i = 0; i < 4; i++) {
            float cycle = fract(t * (0.42f + 0.20f * hash(i, 2, side + 40)) + hash(i, 5, side + 40));
            float[] tip = w.leadingEdge(0.35f + 0.65f * hash(i, 6, side + 40));
            float[] p = Vec.mirror(Vec.of(tip[0] + 0.03f * (float) Math.sin(t * 4f + i), tip[1] - 0.02f - 0.08f * cycle, tip[2] + 0.03f), side);
            fx.sprite(p, 0.010f, 1.3f, STAR, i, core, (float) Math.sin(Math.PI * cycle) * 0.80f);
        }
    }

    /** A point on the rest wing's outline: along the leading edge, then round the scallops. */
    private static float[] outlinePoint(float f) {
        if (f < 0.4f) return REST.leadingEdge(0.15f + f / 0.4f * 0.85f);
        float g = (f - 0.4f) / 0.6f * 3f;
        int scallop = Math.min(2, (int) g);
        return REST.scallop(scallop, g - scallop);
    }

    /**
     * One lightning channel: a wide soft halo in the storm's colour, then a thin white-hot core over it,
     * both tapering toward the tip. Segments overlap slightly so joints never show gaps.
     */
    private static void bolt(FxWriter fx, WingSkeleton w, int side, float[][] rest, float width, float[] n, int color, int core, float flash) {
        float[][] placed = onWing(w, side, rest);
        int last = placed.length - 1;
        for (int k = 0; k < last; k++) {
            float wa = width * (1f - 0.6f * k / last), wb = width * (1f - 0.6f * (k + 1) / last);
            float[] dir = Vec.normalize(Vec.sub(placed[k + 1], placed[k]));
            float[] a = Vec.addScaled(placed[k], dir, -wa * 0.25f), b = Vec.addScaled(placed[k + 1], dir, wb * 0.25f);
            fx.strip(a, b, wa, wb, n, BOLT, 0, color, flash * 0.75f);
            fx.strip(a, b, wa * 0.24f, wb * 0.24f, n, LINE, 0, core, flash);
        }
    }

    private static float[][] onWing(WingSkeleton w, int side, float[][] rest) {
        float[][] placed = new float[rest.length][];
        for (int i = 0; i < rest.length; i++) placed[i] = at(w, side, rest[i][0], rest[i][1], 0.06f);
        return placed;
    }

    /** Fine motes rising slowly out of the wing and fading. */
    private static void dust(FxWriter fx, WingSkeleton w, int side, float t, int color, int count, float speed) {
        for (int i = 0; i < count; i++) {
            float cycle = (t * speed + hash(i, 5, side + 2)) % 1f;
            float x = 0.2f + 0.9f * hash(i, 6, side + 2), y = 0.05f + 0.35f * hash(i, 7, side + 2) - cycle * 0.45f;
            fx.sprite(at(w, side, x + 0.03f * (float) Math.sin(t + i), y, 0.09f), 0.009f, 1f, EMBER, i, color, (float) Math.sin(Math.PI * cycle) * 0.9f);
        }
    }

    private static float[] at(WingSkeleton w, int side, float x, float y, float z) { return Vec.mirror(w.place(x, y, z), side); }

    private static float[] normal(WingSkeleton w, int side) { return Vec.mirror(w.planeNormal, side); }

    /** The leading edge from the hub over the wrist to the claw, lifted toward the viewer. */
    private static float[][] leading(WingSkeleton w, int side, float lift) {
        float[][] points = new float[13][];
        points[0] = Vec.mirror(Vec.addScaled(w.point(HUB), w.planeNormal, lift), side);
        for (int i = 0; i < 12; i++) points[i + 1] = Vec.mirror(Vec.addScaled(w.leadingEdge(i / 11f * 1.04f), w.planeNormal, lift), side);
        return points;
    }

    /** The scalloped trailing edge from the tip inward. */
    private static float[][] trailing(WingSkeleton w, int side, float lift) {
        int samples = 16;
        float[][] points = new float[samples * 3 + 1][];
        for (int s = 0; s < 3; s++) {
            for (int i = 0; i <= samples; i++) {
                points[s * samples + i] = Vec.mirror(Vec.addScaled(w.scallop(s, i / (float) samples), w.planeNormal, lift), side);
            }
        }
        return points;
    }

    private static float twinkle(float t, int i) {
        float s = 0.5f + 0.5f * (float) Math.sin(t * (1.2f + 0.9f * hash(i, 1, 2)) + i * 2.1f);
        return s * s * s;
    }

    /** The holographic palette of cosmetic_surface's holo(): pink, violet, blue and mint. */
    static int rainbow(float phase) {
        float r = 0.62f + 0.38f * (float) Math.cos(TAU * phase), g = 0.52f + 0.32f * (float) Math.cos(TAU * (phase + 0.25f)),
            b = 0.86f + 0.18f * (float) Math.cos(TAU * (phase + 0.5f));
        return Math.round(Math.min(r, 1f) * 255) << 16 | Math.round(Math.min(g, 1f) * 255) << 8 | Math.round(Math.min(b, 1f) * 255);
    }

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        return r << 16 | g << 8 | Math.round((a & 255) * (1 - t) + (b & 255) * t);
    }
}
