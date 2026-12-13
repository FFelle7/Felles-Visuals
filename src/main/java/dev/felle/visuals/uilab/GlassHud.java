package dev.felle.visuals.uilab;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.ui.Glass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

/**
 * Minecraft's own health, hunger, armour, air and experience, kept in their usual places, with options that need no
 * resource reload: each element can be hidden, the icons recoloured (their shading kept, only the hue changes), and the
 * experience bar given its own colours, rainbow, thickness or a smooth rounded bar. Everything moves up with a lifted or
 * enlarged glass hotbar. With nothing switched on they are drawn exactly as vanilla draws them.
 */
public final class GlassHud {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(RECOLOR);
    }

    /** Which status element a sprite belongs to. */
    public enum Element { HEALTH, ARMOR, FOOD, AIR }

    /** Recolours a sprite: its brightness is kept, its colour taken from the vertex colour. */
    private static final RenderPipeline RECOLOR = RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/gui_recolor"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/gui_recolor"))
        .build();
    private static final Identifier XP_BACKGROUND = Identifier.withDefaultNamespace("hud/experience_bar_background");
    private static final Identifier XP_PROGRESS = Identifier.withDefaultNamespace("hud/experience_bar_progress");

    private GlassHud() {}

    private static UiSettings s() { return GlassUi.settings(); }

    /** True while the interface manages the status bars at all. */
    public static boolean active() { return s().enabled && s().statusBars; }

    /** How far the status bars move up so they clear the glass hotbar, in GUI pixels. */
    public static float lift() {
        if (!GlassUi.hotbarOn()) return 0;
        UiSettings s = s();
        return Math.max(0, (23 + s.hotbarLift) * s.hotbarScale - 23);
    }

    public static void beginLift(GuiGraphicsExtractor g) {
        g.pose().pushMatrix();
        if (active()) g.pose().translate(0, -lift());
    }

    public static void endLift(GuiGraphicsExtractor g) { g.pose().popMatrix(); }

    /** Whether vanilla should skip this element entirely. */
    public static boolean hidden(Element element) {
        if (!active()) return false;
        UiSettings s = s();
        return switch (element) {
            case HEALTH -> !s.showHealth;
            case ARMOR -> !s.showArmor;
            case FOOD -> !s.showHunger;
            case AIR -> !s.showAir;
        };
    }

    public static boolean mountHidden() { return active() && !s().showMountHealth; }

    /**
     * Draws one status icon where vanilla would. Empty containers and the icons that carry a state of their own
     * (poisoned, withered, frozen, absorption) are left as they are; the rest take the element's colour.
     */
    public static void sprite(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier id, int x, int y, int w, int h, Element element) {
        UiSettings s = s();
        if (!active() || !s.tintIcons || keepsOwnColour(id)) {
            g.blitSprite(pipeline, id, x, y, w, h);
            return;
        }
        int colour = s.rainbowIcons ? rainbow(x * 0.004f) : switch (element) {
            case HEALTH -> s.healthColor;
            case ARMOR -> s.armorColor;
            case FOOD -> s.hungerColor;
            case AIR -> s.airColor;
        };
        g.blitSprite(RECOLOR, id, x, y, w, h, 0xFF000000 | colour);
    }

    private static boolean keepsOwnColour(Identifier id) {
        String path = id.getPath();
        return path.contains("container") || path.contains("empty") || path.contains("poisoned") || path.contains("withered")
            || path.contains("frozen") || path.contains("absorbing");
    }

    /** A colour cycling slowly through the hues; {@code offset} spreads neighbouring icons along the cycle. */
    private static int rainbow(float offset) {
        float hue = (System.nanoTime() / 1_000_000L % 9000) / 9000f + offset;
        return java.awt.Color.HSBtoRGB(hue - (float) Math.floor(hue), 0.6f, 1f) & 0xFFFFFF;
    }

    /**
     * The experience bar at vanilla's {@code left, top}. Returns false to let vanilla draw it unchanged; a hidden bar
     * returns true and draws nothing.
     */
    public static boolean experience(GuiGraphicsExtractor g, Player player, int left, int top) {
        if (!active()) return false;
        UiSettings s = s();
        if (!s.showXp) return true;
        if (!s.xpCustom) return false;
        if (player.getXpNeededForNextLevel() <= 0) return true;
        int colour = s.xpRainbow ? rainbow(0) : s.xpColor;
        int h = Math.max(2, Math.round(5 * s.xpThickness)), y = top + 5 - h;
        float progress = Math.clamp(player.experienceProgress, 0f, 1f);
        if (s.smoothXp) {
            float r = h / 2f;
            Glass.rect(g, left, y, 182, h, r, 0xB0101216);
            if (progress > 0) Glass.rect(g, left, y, Math.max(h, 182 * progress), h, r, 0xFF000000 | colour);
            Glass.outline(g, left, y, 182, h, r, 0x40FFFFFF, 0x14FFFFFF);
            return true;
        }
        g.blitSprite(RenderPipelines.GUI_TEXTURED, XP_BACKGROUND, left, y, 182, h);
        int width = (int) (progress * 183f);
        if (width > 0) g.blitSprite(RECOLOR, XP_PROGRESS, 182, 5, 0, 0, left, y, width, h, 0xFF000000 | colour);
        return true;
    }

    /** The level number above the experience bar, in its own colour. Returns false to let vanilla draw it. */
    public static boolean experienceLevel(GuiGraphicsExtractor g, Font font, int level) {
        if (!active()) return false;
        UiSettings s = s();
        if (!s.showXp) return true;
        if (!s.xpCustom) return false;
        Component text = Component.translatable("gui.experience.level", level);
        int x = (g.guiWidth() - font.width(text)) / 2, y = g.guiHeight() - 24 - 9 - 2;
        int colour = 0xFF000000 | (s.xpRainbow ? rainbow(0.5f) : s.xpLevelColor);
        g.text(font, text, x + 1, y, 0xFF000000, false);
        g.text(font, text, x - 1, y, 0xFF000000, false);
        g.text(font, text, x, y + 1, 0xFF000000, false);
        g.text(font, text, x, y - 1, 0xFF000000, false);
        g.text(font, text, x, y, colour, false);
        return true;
    }

    /** The lab's stage: a row of sample icons over the hotbar whose top edge is at {@code top}. */
    public static void preview(GuiGraphicsExtractor g, int centerX, int top) {
        UiSettings s = s();
        int xLeft = centerX - 91, xRight = centerX + 91, y = top - 16;
        if (s.showHealth) for (int i = 0; i < 10; i++)
            sprite(g, RenderPipelines.GUI_TEXTURED, Identifier.withDefaultNamespace(i < 8 ? "hud/heart/full" : "hud/heart/container"), xLeft + i * 8, y, 9, 9, Element.HEALTH);
        if (s.showArmor) for (int i = 0; i < 10; i++)
            sprite(g, RenderPipelines.GUI_TEXTURED, Identifier.withDefaultNamespace(i < 6 ? "hud/armor_full" : "hud/armor_empty"), xLeft + i * 8, y - 10, 9, 9, Element.ARMOR);
        if (s.showHunger) for (int i = 0; i < 10; i++)
            sprite(g, RenderPipelines.GUI_TEXTURED, Identifier.withDefaultNamespace(i < 9 ? "hud/food_full" : "hud/food_empty"), xRight - i * 8 - 9, y, 9, 9, Element.FOOD);
        if (s.showXp) {
            Player player = Minecraft.getInstance().player;
            if (player != null && experience(g, player, xLeft, top - 6)) return;
            g.blitSprite(RenderPipelines.GUI_TEXTURED, XP_BACKGROUND, xLeft, top - 6, 182, 5);
        }
    }
}
