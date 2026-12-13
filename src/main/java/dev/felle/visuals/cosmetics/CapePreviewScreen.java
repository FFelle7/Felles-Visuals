package dev.felle.visuals.cosmetics;

import dev.felle.visuals.killlab.DeathMotion;
import dev.felle.visuals.ui.EntityPreview;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.UiContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Your player turning slowly so you can see your cape from every side. */
public final class CapePreviewScreen extends Screen {
    private final Screen parent;
    private float yaw = 80f;
    private long last;

    public CapePreviewScreen(Screen parent) {
        super(Component.literal("Cape preview"));
        this.parent = parent;
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        if (minecraft.level == null) { super.extractBackground(g, mouseX, mouseY, a); return; }
        extractBlurredBackground(g);
        g.fillGradient(0, 0, width, height, 0x30080808, 0x5C050505);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        yaw += dt * 40f;
        float w = Math.min(width - 40, 260), h = Math.min(height - 40, 300), x = (width - w) / 2, y = (height - h) / 2;
        Glass.gradient(g, x, y, w, h, 16, 0x781E1F21, 0x8A0E0F10);
        Glass.outline(g, x, y, w, h, 16, 0x52FFFFFF, 0x12FFFFFF);
        UiContext ui = new UiContext(g, font, mouseX, mouseY, dt, 0xE6C27A, 1f, true);
        ui.centered("Your cape", x + w / 2, y + 12, UiContext.TEXT);
        String status = CapeManager.active() ? CapeManager.formatLabel()
                : CapeManager.lastError().isEmpty() ? "No custom cape selected" : CapeManager.lastError();
        ui.centered(ui.fit(status, w - 20), x + w / 2, y + h - 18, UiContext.TEXT_DIM);
        if (minecraft.player != null) {
            float scale = (h - 70) / 2.3f;
            EntityPreview.draw(g, minecraft.player, Math.round(x), Math.round(y + 26), Math.round(x + w), Math.round(y + h - 26),
                    scale, yaw, 0f, DeathMotion.VANILLA);
        } else ui.centered("Join a world to preview", x + w / 2, y + h / 2, UiContext.TEXT_DIM);
        super.extractRenderState(g, mouseX, mouseY, a);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
}
