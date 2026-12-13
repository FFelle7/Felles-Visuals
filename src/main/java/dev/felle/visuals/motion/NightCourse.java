package dev.felle.visuals.motion;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.lab.LabShell.Stage;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Small projected night course for the motion lab. The same geometry runs forwards and backwards. */
final class NightCourse {
    private static final float STEP = 5f;
    private static final int MIST = 0xFFC0809C;
    private NightCourse() {}

    // Distant city, drawn once behind the exposure samples. Its lights give the eye a stable horizon.
    static void skyline(GuiGraphicsExtractor g, Stage st, float yaw) {
        float h = st.h(), w = st.w(), x = st.x(), y = st.y(), horizon = y + h * 0.46f;
        float offset = (float) Math.sin(Math.toRadians(yaw));
        Glass.gradient(g, x, y, w, h * 0.31f, 0, 0xFF090F32, 0xFF79428A);
        Glass.gradient(g, x, y + h * 0.31f, w, h * 0.15f, 0, 0xFF79428A, 0xFFFF9877);
        Glass.gradient(g, x, horizon, w, y + h - horizon, 0, 0xFF623969, 0xFF070F27);
        for (int i = 1; i < 53; ++i) {
            float u = i * 0.618034f - offset * 0.2f;
            float sx = x + w * (u - (float) Math.floor(u));
            float sy = y + (i * i * 11 % 113) * h * 0.0025f;
            g.fill((int) sx, (int) sy, (int) sx + 1, (int) sy + 1, 0x99E0EFFF);
        }
        float r = h * 0.085f, sx = x + w * 0.69f - h * offset * 0.32f, sy = horizon - h * 0.16f;
        Glass.glow(g, sx - r, sy - r, 2 * r, 2 * r, r * 2, 0x75FF844E);
        Glass.circle(g, sx, sy, r, 0xFFFFDF9D);
        for (int i = 0; i < 5; i++) {
            float dy = r * i * 0.2f, rw = (float) Math.sqrt(r * r - dy * dy);
            Glass.rect(g, sx - rw, sy + dy, 2 * rw, r * 0.035f * (i + 1), 0, 0xFFFF8A74);
        }
        for (int layer = 0; layer < 2; layer++) {
            float step = w / (layer == 0 ? 34 : 24);
            float scroll = offset * (layer == 0 ? 6 : 8);
            for (int i = -1; i <= w / step + 1; i++) {
                int id = i + (int) Math.floor(scroll) + 32;
                int seed = (id * 77 + id * id * 19 + 41 * layer) % 97;
                float bx = x + (i - (scroll - (float) Math.floor(scroll))) * step;
                float bh = h * (0.03f + seed * 0.00155f) * (layer == 0 ? 1f : 0.7f);
                int ink = layer == 0 ? 0xFF724274 : 0xFF302951;
                Glass.rect(g, bx, horizon - bh, step + 0.25f, bh, 0, ink);
                if (seed % 4 == 0) Glass.rect(g, bx + step * 0.3f, horizon - bh - 5, 1, 5, 0, ink);
                if (layer == 0) continue;
                int light = seed % 2 == 0 ? 0xAAFFBB8B : 0x8B6CCBFF;
                for (int n = 0; n < 3 && n * 4 + 5 < bh; n++)
                    Glass.rect(g, bx + 2, horizon - bh + 3 + n * 4, step * 0.4f, 1, 0, light);
                Glass.gradient(g, bx + 2, horizon, step * 0.4f, bh * 1.4f, 0, Glass.fade(light, 0.5f), 0);
            }
        }
    }

    /** Marker lights, track joints and their reflections are projected at each sampled camera position. */
    static void track(GuiGraphicsExtractor g, Stage st, float yaw, float camX, float camZ,
                      float eye, float focal, boolean target, float alpha) {
        float cos = (float) Math.cos(yaw), sin = (float) Math.sin(yaw);
        float cx = st.x() + st.w() * 0.5f, horizon = st.y() + st.h() * 0.46f;
        int direction = cos < 0 ? -1 : 1;
        int station = Math.round(camZ / STEP);
        // Keep the near pair behind us for oblique views. Use world indices for the light cadence.
        for (int row = 10; row >= -1; --row) {
            int id = station + row * direction;
            float dz = id * STEP + 2.5f - camZ;
            float depth = -camX * sin + dz * cos;
            if (depth > 0.8f && Math.abs(cos) > 0.6f) {
                float unit = focal / depth, dy = eye * unit;
                float sx = cx + (-camX * cos - dz * sin) * unit;
                if (dy < st.h() * 0.55f) {
                    Glass.rect(g, sx - 4.5f * unit, horizon + dy, 9 * unit, Math.max(0.55f, unit * 0.023f), 0,
                        Glass.fade(0x887B8CF6, alpha));
                    Glass.rect(g, sx - 0.14f * unit, horizon + dy, 0.28f * unit, Math.max(0.7f, unit * 0.05f), 0,
                        Glass.fade(0xDCE2EDFF, alpha));
                }
            }
            for (int side = -1; side <= 1; side += 2) {
                float dx = side * 4.5f - camX;
                float z = dx * sin + dz * cos;
                if (z < 1f || z > 55) continue;
                float unit = focal / z;
                float sx = cx + (dx * cos - dz * sin) * unit;
                if (sx + unit < st.x() || sx - unit > st.x() + st.w()) continue;
                float base = horizon + eye * unit;
                float a = alpha * Math.min(1f, (55 - z) / 22f);
                boolean tall = id % 3 == 0;
                float height = unit * (tall ? 6 : 2), width = unit * (tall ? 0.7f : 0.45f);
                int neon = side == -1 ? 0xFF45EFFF : 0xFFFF79B6;
                int dark = Glass.lerp(0xFF0A142D, MIST, z / 75f);
                float left = sx - width / 2;
                Glass.gradient(g, left, base, width, height, 0, Glass.fade(neon, 0.42f * a), 0);
                Glass.rect(g, left, base - height, width, height, 0, Glass.fade(dark, a));
                Glass.rect(g, left, base - height, width, 0.2f * unit, 0, Glass.fade(neon, a));
                Glass.rect(g, left + width * 0.4f, base - height * 0.86f, width * 0.2f, height * 0.72f, 0, Glass.fade(neon, a));
                if (tall) {
                    Glass.rect(g, sx - width, base - height * 0.87f, 2 * width, unit * 0.25f, 0, Glass.fade(dark, a));
                    Glass.rect(g, sx - width, base - height * 0.87f, 2 * width, unit * 0.07f, 0, Glass.fade(0xFFFAE3AE, a));
                }
            }
        }
        if (target) {
            float z = -camX * sin + 7f * cos;
            if (z < 1) return;
            float unit = focal / z, sx = cx + (-camX * cos - 7f * sin) * unit;
            float sy = horizon + (eye - 1.5f) * unit;
            Glass.rect(g, sx - unit * 0.33f, sy, unit * 0.66f, unit * 1.5f, 0, Glass.fade(0xFF201934, alpha));
            Glass.circle(g, sx, sy, unit * 0.67f, Glass.fade(0xFFFF697A, alpha));
            Glass.circle(g, sx, sy, unit * 0.43f, Glass.fade(0xFF2E213C, alpha));
            Glass.circle(g, sx, sy, unit * 0.18f, Glass.fade(0xFFFFF1DA, alpha));
        }
    }
}
