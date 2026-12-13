package dev.felle.visuals.menu;

import dev.felle.visuals.ui.Glass;
import java.util.SplittableRandom;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * What drifts over the menu sky: snow, petals, twinkling stars with the odd shooting star, or a soft glow.
 * Positions are normalised, so resizing never resets them.
 * {@code depth} (0.25..1) scales size, speed, brightness and parallax.
 */
final class MenuParticles {
    private static final int POOL = 520, SNOW = 260, PETALS = 80, TWINKLES = 46, MOTES = 40;
    private final SplittableRandom random = new SplittableRandom(20261102L);
    private final float[] x = new float[POOL], y = new float[POOL], depth = new float[POOL], phase = new float[POOL], spin = new float[POOL];
    private float time, shootTimer = 3f, shootAge = -1, shootX, shootY, shootAngle;

    MenuParticles() {
        for (int i = 0; i < POOL; i++) {
            x[i] = (float) random.nextDouble();
            y[i] = (float) random.nextDouble();
            depth[i] = 0.25f + 0.75f * (float) Math.pow(random.nextDouble(), 1.6);
            phase[i] = (float) (random.nextDouble() * Math.PI * 2);
            spin[i] = (float) (random.nextDouble() - 0.5) * 4f;
        }
    }

    /** {@code px, py} is the parallax offset (GUI units) of the nearest layer; {@code amount} scales the count (0.25..2). */
    void draw(GuiGraphicsExtractor g, MenuTheme.MenuEffect effect, int accent, float width, float height, float dt, float px, float py, float alpha, float amount) {
        time += dt;
        switch (effect) {
            case SNOW -> { twinkles(g, width, height * 0.55f, px, py, alpha, 0xDDEBFF, count(TWINKLES / 2, amount)); snow(g, width, height, dt, px, py, alpha, count(SNOW, amount)); }
            case PETALS -> { motes(g, width, height, dt, px, py, alpha, 0xFFF0C8, count(MOTES / 2, amount)); petals(g, width, height, dt, px, py, alpha, count(PETALS, amount)); }
            case STARS -> {
                twinkles(g, width, height * 0.66f, px, py, alpha, 0xF2E6FF, count(TWINKLES, amount));
                motes(g, width, height, dt, px, py, alpha, Glass.lerp(accent, 0xFFFFFF, 0.3f), count(MOTES, amount));
                shootingStar(g, width, height, dt, alpha);
            }
            case MOTES -> motes(g, width, height, dt, px, py, alpha, Glass.lerp(accent, 0xFFFFFF, 0.5f), count(MOTES * 2, amount));
            default -> { }
        }
    }

    private static int count(int base, float amount) { return Math.min(POOL / 2, Math.round(base * amount)); }

    private void snow(GuiGraphicsExtractor g, float w, float h, float dt, float px, float py, float alpha, int count) {
        float wind = 0.012f + 0.01f * (float) Math.sin(time * 0.21f);
        for (int i = 0; i < count; i++) {
            float d = depth[i];
            y[i] += dt * (0.025f + 0.075f * d);
            x[i] += dt * (wind * d + 0.006f * (float) Math.sin(time * (0.6f + d) + phase[i]));
            wrap(i);
            float size = 0.45f + 1.7f * d;
            float sx = x[i] * w + px * d, sy = y[i] * h + py * d;
            if (d > 0.8f) Glass.image(g, Glass.GLOW, sx - size * 2.5f, sy - size * 2.5f, size * 5, size * 5, Glass.withAlpha(0xE8F0FF, Math.round(28 * alpha)));
            Glass.circle(g, sx, sy, size, Glass.withAlpha(0xF4F8FF, Math.round((70 + 170 * d) * alpha)));
        }
    }

    private void petals(GuiGraphicsExtractor g, float w, float h, float dt, float px, float py, float alpha, int count) {
        for (int i = 0; i < count; i++) {
            float d = depth[i];
            y[i] += dt * (0.02f + 0.05f * d);
            x[i] += dt * (0.018f * d + 0.012f * (float) Math.sin(time * 0.8f + phase[i]));
            wrap(i);
            float size = 2.2f + 4.6f * d, angle = phase[i] + time * spin[i];
            float flip = 0.25f + 0.75f * Math.abs((float) Math.cos(time * 1.7f * (0.5f + d) + phase[i]));
            int color = Glass.lerp(0xFFF7A9C9, 0xFFFFDCE9, (phase[i] % 1f + 1f) % 1f);
            g.pose().pushMatrix();
            g.pose().translate(x[i] * w + px * d, y[i] * h + py * d);
            g.pose().rotate(angle);
            Glass.image(g, Glass.CIRCLE, -size / 2, -size * flip * 0.3f, size, size * flip * 0.6f, Glass.fade(color, (0.45f + 0.5f * d) * alpha));
            g.pose().popMatrix();
        }
    }

    private void twinkles(GuiGraphicsExtractor g, float w, float h, float px, float py, float alpha, int color, int count) {
        for (int i = 0; i < count; i++) {
            float pulse = (float) Math.pow(0.5f + 0.5f * Math.sin(time * (0.7f + spin[i] * 0.3f) + phase[i] * 3), 4);
            if (pulse < 0.05f) continue;
            float sx = x[(i * 7) % POOL] * w + px * 0.15f, sy = y[(i * 13) % POOL] * h + py * 0.15f;
            float size = 0.8f + 1.6f * depth[i];
            Glass.image(g, Glass.GLOW, sx - size * 3, sy - size * 3, size * 6, size * 6, Glass.withAlpha(color, Math.round(70 * pulse * alpha)));
            Glass.circle(g, sx, sy, size * 0.45f, Glass.withAlpha(0xFFFFFF, Math.round(230 * pulse * alpha)));
        }
    }

    private void motes(GuiGraphicsExtractor g, float w, float h, float dt, float px, float py, float alpha, int color, int count) {
        for (int i = 0; i < count; i++) {
            int k = POOL - 1 - i;
            float d = depth[k];
            y[k] -= dt * 0.006f * d;
            x[k] += dt * 0.004f * (float) Math.sin(time * 0.3f + phase[k]);
            wrap(k);
            float glowAlpha = (0.5f + 0.5f * (float) Math.sin(time * 0.9f + phase[k])) * d;
            float size = 0.6f + 1.2f * d;
            Glass.image(g, Glass.GLOW, x[k] * w + px * d - size * 3, y[k] * h + py * d - size * 3, size * 6, size * 6, Glass.withAlpha(color, Math.round(60 * glowAlpha * alpha)));
        }
    }

    private void shootingStar(GuiGraphicsExtractor g, float w, float h, float dt, float alpha) {
        if (shootAge < 0) {
            shootTimer -= dt;
            if (shootTimer > 0) return;
            shootAge = 0;
            shootX = 0.15f + 0.7f * (float) random.nextDouble();
            shootY = 0.05f + 0.25f * (float) random.nextDouble();
            shootAngle = (float) Math.toRadians(random.nextBoolean() ? 150 + random.nextDouble() * 15 : 15 + random.nextDouble() * 15);
        }
        shootAge += dt;
        float life = 1.1f, t = shootAge / life;
        if (t >= 1) {
            shootAge = -1;
            shootTimer = 4f + 7f * (float) random.nextDouble();
            return;
        }
        float fade = (float) Math.sin(t * Math.PI) * alpha, travel = t * 0.32f * w;
        float hx = shootX * w + (float) Math.cos(shootAngle) * travel, hy = shootY * h + (float) Math.sin(shootAngle) * travel;
        for (int s = 0; s < 24; s++) {
            float back = s * w * 0.006f, k = 1 - s / 24f;
            float sx = hx - (float) Math.cos(shootAngle) * back, sy = hy - (float) Math.sin(shootAngle) * back;
            Glass.circle(g, sx, sy, 0.4f + 1.1f * k, Glass.withAlpha(Glass.lerp(0xC9A6FF, 0xFFFFFF, k), Math.round(220 * k * k * fade)));
        }
        Glass.image(g, Glass.GLOW, hx - 8, hy - 8, 16, 16, Glass.withAlpha(0xFFFFFF, Math.round(120 * fade)));
    }

    private void wrap(int i) {
        if (y[i] > 1.04f) { y[i] -= 1.08f; x[i] = (float) random.nextDouble(); }
        if (y[i] < -0.04f) y[i] += 1.08f;
        if (x[i] > 1.04f) x[i] -= 1.08f;
        if (x[i] < -0.04f) x[i] += 1.08f;
    }
}
