package dev.felle.visuals.uilab;

import dev.felle.visuals.ui.Glass;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The glass interface: hotbar, tooltips, buttons, sliders, text fields, inventories and menu backgrounds in the
 * hub's glass style, and screens that ease open. Each painter is also what the UI Lab shows, so the preview is real.
 */
public final class GlassUi {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("ui.json");
    private static UiSettings settings;
    /** The selection box's drawn slot; it glides to the selected one. */
    private static float selection = -1f;
    private static long lastHotbar;
    private static final java.util.Map<HoverKey, Hover> hovers = new java.util.HashMap<>();
    private record HoverKey(Object screen, int x, int y, int w, int h) {}
    private static final class Hover { float value; long last; }
    private static float hover(int x, int y, int w, int h, boolean hovered) {
        if (hovers.size() > 256) hovers.clear();
        Hover state = hovers.computeIfAbsent(new HoverKey(Minecraft.getInstance().gui.screen(), x, y, w, h), key -> new Hover());
        long now = System.nanoTime();
        float dt = state.last == 0 ? 1f / 60 : Math.min(0.1f, (now - state.last) / 1e9f);
        state.last = now;
        return state.value = Glass.approach(state.value, hovered ? 1f : 0f, dt, settings().hoverSpeed);
    }

    private GlassUi() {}

    public static UiSettings settings() {
        if (settings == null) settings = UiSettings.load(FILE);
        return settings;
    }

    public static void save() { settings().save(FILE); }

    private static boolean on() { return settings().enabled; }
    // In the untouched vanilla style the interface steps aside, so Minecraft draws these itself.
    public static boolean hotbarOn() { return on() && settings().hotbar && !settings().plainHotbar(); }
    public static boolean tooltipsOn() { return on() && settings().tooltips && !settings().plainVanilla(); }
    public static boolean buttonsOn() { return on() && settings().buttons && !settings().plainVanilla(); }
    public static boolean controlsOn() { return on() && settings().controls && !settings().plainVanilla(); }
    public static boolean menusOn() { return on() && settings().menus && !settings().plainVanilla(); }

    private static boolean vanilla() { return settings().surface == UiSettings.Surface.VANILLA; }

    /** A colour Minecraft would draw a texture with, tinted and faded by the vanilla style. */
    public static int vanillaColor(int argb, float alpha) {
        UiSettings s = settings();
        return UiSettings.tint(argb, s.vanillaTint, s.opacity * alpha);
    }

    private static void sprite(GuiGraphicsExtractor g, String path, float x, float y, float w, float h, float alpha) {
        g.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.withDefaultNamespace(path), Math.round(x), Math.round(y),
            Math.round(w), Math.round(h), vanillaColor(-1, alpha));
    }

    /** The theme's glass at the given alpha, for painters outside this class. */
    public static int glassColor(int alpha) { return glass(alpha); }

    private static UiSettings.UiFont cachedFont;
    private static int cachedScale;
    private static net.minecraft.network.chat.FontDescription cachedDescription;

    /** The chosen typeface while the interface is on, or null to keep Minecraft's own. */
    public static net.minecraft.network.chat.FontDescription fontDescription() {
        UiSettings s = settings();
        if (!s.enabled || s.font == null || s.font.id == null) return null;
        // Each GUI scale gets twice its screen-pixel density. UiFontSamplingMixin resolves those glyphs with linear
        // sampling, retaining detail when headings enlarge them without changing the font's measured layout.
        int scale = Math.clamp(Minecraft.getInstance().getWindow().getGuiScale(), 1, 6);
        if (s.font != cachedFont || scale != cachedScale) {
            cachedFont = s.font;
            cachedScale = scale;
            cachedDescription = new net.minecraft.network.chat.FontDescription.Resource(Identifier.parse(s.font.id + "_" + scale));
        }
        return cachedDescription;
    }

    /**
     * Whether the dark tint ({@code dim}) or the blur behind an opened screen is switched off. The mod's own screens
     * keep theirs: the hub has its own blur setting.
     */
    public static boolean backdropOff(Object screen, boolean dim) {
        if (!on() || screen.getClass().getName().startsWith("dev.felle.visuals")) return false;
        return dim ? !settings().dimBehindScreens : !settings().blurBehindScreens;
    }

    /** Inventories in glass: true while a container screen is open and the setting is on. */
    public static boolean inventoriesOn() {
        return on() && settings().inventories && Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?>;
    }

    /** A vanilla container background texture, which glass inventories replace with a panel. */
    public static boolean isContainerTexture(Identifier texture) {
        return texture.getNamespace().equals("minecraft") && texture.getPath().startsWith("textures/gui/container/");
    }

    /** The theme's glass at the given alpha, scaled by the opacity setting. */
    private static int glass(int alpha) { return Glass.withAlpha(settings().glassColor(), Math.round(alpha * settings().opacity)); }

    /** Shared with HUD panels. Keep the underlying alpha so transparent themes stay transparent. */
    public static int highlight(int base, int accent, float sheen) {
        return Glass.lerp(base, Glass.withAlpha(accent, base >>> 24), 0.19f * sheen);
    }

    public static void glint(GuiGraphicsExtractor g, float x, float y, float w, float r, int accent, float strength) {
        if (strength <= 0f || w < 2 * r + 5) return;
        float span = (w - 2 * r) * 0.42f;
        Glass.gradientPill(g, x + r, y, span, 1f, Glass.fade(Glass.withAlpha(accent, 0xD4), strength), Glass.withAlpha(accent, 0));
    }

    /** A glass panel: soft shadow, the theme's gradient and a hairline edge. */
    public static void panel(GuiGraphicsExtractor g, float x, float y, float w, float h, float r) {
        UiSettings s = settings();
        if (vanilla()) {
            sprite(g, "recipe_book/overlay_recipe", x, y, w, h, 1f);
            return;
        }
        Glass.glow(g, x, y + 2, w, h, 10, Glass.withAlpha(0x000000, Math.round(90 * s.shadowStrength)));
        Glass.gradient(g, x, y, w, h, r, highlight(glass(0xD8), s.accentColor(), s.sheen), glass(0xF2));
        int top = s.edgeGlow ? Glass.withAlpha(s.accentColor(), 0x70) : 0x40FFFFFF;
        Glass.outline(g, x, y, w, h, r, Glass.fade(top, s.outlineStrength), Glass.fade(0x12FFFFFF, s.outlineStrength));
        glint(g, x, y, w, r, s.accentColor(), s.sheen * s.outlineStrength);
    }

    // ------------------------------------------------------------------ hotbar

    /**
     * The hotbar as a glass pill: nine soft slots, a selection in the accent colour that glides between them, the
     * off-hand slot beside it and the attack charge as a thin bar. Items and counts draw as in vanilla.
     *
     * @param centerX the bar's centre, {@code bottom} its lower edge (GUI pixels)
     */
    /**
     * The hotbar's panel and its nine slot boxes. Without the background the boxes stand alone, so they get the glass
     * colour and an edge of their own.
     */
    private static void slots(GuiGraphicsExtractor g, UiSettings s, float left, float top, float barWidth, float stride, float r) {
        if (s.hotbarBackground) panel(g, left, top, barWidth, 22, r);
        float cell = Math.max(2, r - 2);
        for (int i = 0; i < 9; i++) {
            float sx = left + 2 + i * stride, sy = top + 2;
            if (s.hotbarBackground) {
                Glass.gradient(g, sx, sy, 18, 18, cell, Glass.lerp(0x14FFFFFF, 0x50000914, s.sheen), 0x14FFFFFF);
            } else {
                Glass.glow(g, sx, sy + 1, 18, 18, 4, Glass.withAlpha(0x000000, Math.round(60 * s.shadowStrength)));
                Glass.rect(g, sx, sy, 18, 18, cell, glass(0xC8));
                Glass.outline(g, sx, sy, 18, 18, cell, Glass.withAlpha(0xFFFFFF, Math.round(0x50 * s.outlineStrength)),
                    Glass.withAlpha(0xFFFFFF, Math.round(0x18 * s.outlineStrength)));
            }
        }
    }

    /** The hotbar without items, for previews: panel, slots and the selection on the first slot. */
    public static void hotbarFrame(GuiGraphicsExtractor g, int centerX, int bottom) {
        UiSettings s = settings();
        if (vanilla()) {
            g.pose().pushMatrix();
            g.pose().translate(centerX, bottom);
            g.pose().scale(s.hotbarScale, s.hotbarScale);
            vanillaSlots(g, s);
            vanillaSelection(g, s, 0);
            g.pose().popMatrix();
            return;
        }
        g.pose().pushMatrix();
        g.pose().translate(centerX, bottom);
        g.pose().scale(s.hotbarScale, s.hotbarScale);
        float stride = 18 + s.slotGap, barWidth = 9 * 18 + 8 * s.slotGap + 6;
        float r = s.roundness, left = -barWidth / 2, top = -23 - s.hotbarLift;
        slots(g, s, left, top, barWidth, stride, r);
        selectionMark(g, left + 1, top + 1, s);
        g.pose().popMatrix();
    }

    /** Paints with another look for the length of {@code paint}: template previews use the real painters. */
    public static void paintAs(UiSettings look, Runnable paint) {
        UiSettings previous = settings();
        settings = look;
        try { paint.run(); } finally { settings = previous; }
    }

    public static void hotbar(GuiGraphicsExtractor g, int centerX, int bottom, Player player, float attackCharge) {
        UiSettings s = settings();
        long now = System.nanoTime();
        float dt = lastHotbar == 0 ? 0f : Math.min(0.1f, (now - lastHotbar) / 1e9f);
        lastHotbar = now;
        int selected = player.getInventory().getSelectedSlot();
        selection = selection < 0 ? selected : Glass.approach(selection, selected, dt, s.selectionGlide);
        g.pose().pushMatrix();
        g.pose().translate(centerX, bottom);
        g.pose().scale(s.hotbarScale, s.hotbarScale);
        float stride = 18 + s.slotGap, barWidth = vanilla() ? 9 * stride + 2 : 9 * 18 + 8 * s.slotGap + 6;
        float r = s.roundness, left = -barWidth / 2, top = (vanilla() ? -22 : -23) - s.hotbarLift;
        if (vanilla()) {
            vanillaSlots(g, s);
            vanillaSelection(g, s, selection);
        } else {
            slots(g, s, left, top, barWidth, stride, r);
            selectionMark(g, left + 1 + selection * stride, top + 1, s);
        }
        for (int i = 0; i < 9; i++) slot(g, player, player.getInventory().getItem(i), Math.round(left + 3 + i * stride), Math.round(top) + 3, i + 1);
        if (s.slotNumbers) for (int i = 0; i < 9; i++) {
            g.pose().pushMatrix();
            g.pose().translate(left + 3.5f + i * stride, top + 3);
            g.pose().scale(0.55f, 0.55f);
            g.text(Minecraft.getInstance().font, net.minecraft.network.chat.Component.literal(String.valueOf(i + 1)), 0, 0, 0xB0FFFFFF, false);
            g.pose().popMatrix();
        }
        ItemStack offhand = player.getOffhandItem();
        boolean leftHanded = player.getMainArm().getOpposite() == HumanoidArm.LEFT;
        if (!offhand.isEmpty()) {
            float ox = leftHanded ? left - 28 : left + barWidth + 6;
            if (vanilla()) sprite(g, leftHanded ? "hud/hotbar_offhand_left" : "hud/hotbar_offhand_right",
                leftHanded ? ox - 1 : ox, top - 1, 29, 24, 1f);
            else panel(g, ox, top, 22, 22, r);
            slot(g, player, offhand, Math.round(ox) + 3, Math.round(top) + 3, 10);
        }
        if (attackCharge < 1f) {
            float bx = leftHanded ? left + barWidth + 6 : left - 26, by = top + 9;
            Glass.rect(g, bx, by, 20, 4, 2, glass(0xE0));
            Glass.rect(g, bx, by, 20 * attackCharge, 4, 2, Glass.withAlpha(s.accentColor(), 0xE0));
        }
        g.pose().popMatrix();
    }

    /** Minecraft's hotbar texture: whole at the usual spacing, otherwise one slot at a time. */
    private static void vanillaSlots(GuiGraphicsExtractor g, UiSettings s) {
        if (!s.hotbarBackground) return;
        float stride = 18 + s.slotGap, left = -(9 * stride + 2) / 2, top = -22 - s.hotbarLift;
        Identifier bar = Identifier.withDefaultNamespace("hud/hotbar");
        int colour = vanillaColor(-1, 1f);
        if (s.slotGap == 2f) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, bar, Math.round(left), Math.round(top), 182, 22, colour);
            return;
        }
        for (int i = 0; i < 9; i++) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, bar, 182, 22, i * 20, 0, Math.round(left + i * stride), Math.round(top), 22, 22, colour);
        }
    }

    private static void vanillaSelection(GuiGraphicsExtractor g, UiSettings s, float slot) {
        float stride = 18 + s.slotGap, left = -(9 * stride + 2) / 2, top = -22 - s.hotbarLift;
        sprite(g, "hud/hotbar_selection", left - 1 + slot * stride, top - 1, 24, 23, 1f);
    }

    private static void selectionMark(GuiGraphicsExtractor g, float x, float y, UiSettings s) {
        float r = Math.max(2, s.roundness - 1);
        switch (s.selection) {
            case DOCK -> {
                int accent = s.accentColor();
                Glass.gradient(g, x, y, 20, 20, r, Glass.withAlpha(accent, 0x12), Glass.withAlpha(accent, 0x65));
                Glass.outline(g, x, y, 20, 20, r, Glass.withAlpha(accent, 0x68), Glass.withAlpha(accent, 0xDE));
                if (s.edgeGlow) Glass.glow(g, x + 5, y + 18, 10, 2, 5, Glass.withAlpha(accent, 0x94));
                Glass.rect(g, x + 5, y + 18.5f, 10, 2, 1, Glass.withAlpha(accent, 255));
            }
            case UNDERLINE -> {
                Glass.glow(g, x + 3, y + 17, 14, 3, 4, Glass.withAlpha(s.accentColor(), 90));
                Glass.rect(g, x + 3, y + 17, 14, 2, 1, Glass.withAlpha(s.accentColor(), 0xF0));
            }
            case OUTLINE -> Glass.outline(g, x, y, 20, 20, r, Glass.withAlpha(s.accentColor(), 0xF0), Glass.withAlpha(s.accentColor(), 0xB0));
            default -> {
                if (s.edgeGlow) Glass.glow(g, x, y, 20, 20, 6, Glass.withAlpha(s.accentColor(), 70));
                Glass.rect(g, x, y, 20, 20, r, Glass.withAlpha(s.accentColor(), 0x38));
                Glass.outline(g, x, y, 20, 20, r, Glass.withAlpha(s.accentColor(), 0xE0), Glass.withAlpha(s.accentColor(), 0x90));
            }
        }
    }

    private static void slot(GuiGraphicsExtractor g, Player player, ItemStack stack, int x, int y, int seed) {
        if (stack.isEmpty()) return;
        g.item(player, stack, x, y, seed);
        g.itemDecorations(Minecraft.getInstance().font, stack, x, y);
    }

    // ------------------------------------------------------------------ inventories

    /** An inventory's backing panel over its whole image area, as solid as the container opacity says. */
    public static void inventoryPanel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        UiSettings s = settings();
        if (vanilla()) {
            sprite(g, "recipe_book/overlay_recipe", x, y, w, h, s.containerOpacity);
            return;
        }
        float solid = s.containerOpacity, r = s.roundness + 2;
        if (solid >= 0.999f) {
            panel(g, x, y, w, h, r);
            return;
        }
        // See-through containers: the world stays in view while restocking; no drop shadow to muddy it.
        if (solid > 0) Glass.gradient(g, x, y, w, h, r, Glass.fade(highlight(glass(0xD8), s.accentColor(), s.sheen), solid), Glass.fade(glass(0xF2), solid));
        float edge = s.outlineStrength * Math.max(0.35f, solid);
        int top = s.edgeGlow ? Glass.withAlpha(s.accentColor(), 0x70) : 0x40FFFFFF;
        Glass.outline(g, x, y, w, h, r, Glass.fade(top, edge), Glass.fade(0x12FFFFFF, edge));
    }

    /** One slot's cell, under its item: the 16x16 item area at (x, y). */
    public static void slotCell(GuiGraphicsExtractor g, int x, int y) {
        UiSettings s = settings();
        if (vanilla()) {
            sprite(g, "container/slot", x - 1, y - 1, 18, 18, Math.min(1f, s.containerSlots));
            return;
        }
        float r = Math.max(2, s.roundness - 3), strength = s.containerSlots;
        if (strength <= 0) return;
        // Without a solid panel behind it, a slot gets a dark backing of its own so items stay readable.
        if (s.containerOpacity < 0.5f) Glass.rect(g, x - 1, y - 1, 18, 18, r, stronger(0x38000000, strength));
        Glass.gradient(g, x, y, 16, 16, r, stronger(Glass.lerp(0x20FFFFFF, 0x65030812, s.sheen), strength), stronger(0x12FFFFFF, strength));
        Glass.outline(g, x, y, 16, 16, r, stronger(0x24FFFFFF, strength), stronger(0x10FFFFFF, strength));
    }

    /** The colour with its alpha multiplied, which may also make it more solid. */
    private static int stronger(int argb, float factor) {
        return Math.clamp(Math.round((argb >>> 24) * factor), 0, 255) << 24 | (argb & 0xFFFFFF);
    }

    /** The recipe book's background texture, which glass inventories replace with a panel too. */
    public static boolean isRecipeBookTexture(Identifier texture) {
        return texture.getNamespace().equals("minecraft") && texture.getPath().equals("textures/gui/recipe_book.png");
    }

    /**
     * Glass stand-ins for inventory sprites: creative tabs and scroller, the recipe book's tabs, recipe slots and
     * the alternatives popup. Returns false for any other sprite, which then draws as usual.
     */
    public static boolean inventorySprite(GuiGraphicsExtractor g, Identifier sprite, int x, int y, int w, int h) {
        if (!glassInventories() || !sprite.getNamespace().equals("minecraft")) return false;
        String path = sprite.getPath();
        UiSettings s = settings();
        float r = Math.max(2, s.roundness - 1);
        if (path.startsWith("container/creative_inventory/tab_") || path.equals("recipe_book/tab") || path.equals("recipe_book/tab_selected")) {
            boolean selected = path.contains("_selected");
            Glass.gradient(g, x, y, w, h, r, selected ? glass(0xF0) : glass(0xB8), selected ? glass(0xF8) : glass(0xD0));
            Glass.outline(g, x, y, w, h, r, selected ? Glass.withAlpha(s.accentColor(), 0xD0) : 0x30FFFFFF, 0x10FFFFFF);
            return true;
        }
        if (path.startsWith("container/creative_inventory/scroller")) {
            boolean disabled = path.endsWith("_disabled");
            Glass.gradient(g, x + 1, y, w - 2, h, (w - 2) / 2f, disabled ? 0x60A0A4AC : Glass.withAlpha(s.accentColor(), 0xE0),
                disabled ? 0x40808489 : Glass.withAlpha(s.accentColor(), 0xA8));
            return true;
        }
        if (path.startsWith("recipe_book/slot_")) {
            boolean craftable = !path.contains("uncraftable");
            Glass.rect(g, x + 1, y + 1, w - 2, h - 2, r, craftable ? 0x24FFFFFF : 0x30FF5050);
            Glass.outline(g, x + 1, y + 1, w - 2, h - 2, r, craftable ? 0x30FFFFFF : 0x60FF6B6B, 0x10FFFFFF);
            return true;
        }
        if (path.equals("recipe_book/overlay_recipe")) {
            panel(g, x, y, w, h, s.roundness);
            return true;
        }
        return false;
    }

    /** Glass inventories replace Minecraft's container textures; the vanilla style only tints them. */
    public static boolean glassInventories() { return inventoriesOn() && !vanilla(); }

    /** The colour a container texture is drawn with: unchanged unless the vanilla style tints or fades it. */
    public static int containerColor(int argb) {
        return inventoriesOn() && vanilla() ? vanillaColor(argb, settings().containerOpacity) : argb;
    }

    /** Container titles: light on glass or on a dark tint, otherwise Minecraft's own. */
    public static int labelColor(int vanillaLabel) {
        return inventoriesOn() && (!vanilla() || settings().vanillaDark()) ? LABEL : vanillaLabel;
    }

    /** Text colour for labels drawn on glass inventories. */
    public static final int LABEL = 0xFFE4E7EE;

    // ------------------------------------------------------------------ tooltips, buttons, controls, menus

    /** A tooltip's backing: dark glass with a hairline in the accent colour. x, y, w, h are the text area. */
    public static void tooltip(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        UiSettings s = settings();
        if (vanilla()) {
            // The padding TooltipRenderUtil gives the same two sprites.
            sprite(g, "tooltip/background", x - 12, y - 12, w + 24, h + 24, 1f);
            sprite(g, "tooltip/frame", x - 12, y - 12, w + 24, h + 24, 1f);
            return;
        }
        float x0 = x - 5, y0 = y - 5, pw = w + 10, ph = h + 10;
        Glass.glow(g, x0, y0 + 2, pw, ph, 8, Glass.withAlpha(0x000000, Math.round(80 * s.shadowStrength)));
        Glass.gradient(g, x0, y0, pw, ph, s.roundness, highlight(glass(0xE8), s.accentColor(), s.sheen), glass(0xF8));
        int edge = s.tooltipAccentEdge ? s.accentColor() : 0xFFFFFF;
        glint(g, x0, y0, pw, s.roundness, edge, s.sheen * s.outlineStrength);
        Glass.outline(g, x0, y0, pw, ph, s.roundness, Glass.withAlpha(edge, Math.round((s.edgeGlow ? 0x90 : 0x50) * s.outlineStrength)), Glass.withAlpha(edge, Math.round(0x30 * s.outlineStrength)));
    }

    /** A button: frosted glass, lit with the accent colour while hovered or focused, faint when inactive. */
    public static void button(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hovered, boolean active, float alpha) {
        UiSettings s = settings();
        if (vanilla()) {
            sprite(g, !active ? "widget/button_disabled" : hovered ? "widget/button_highlighted" : "widget/button", x, y, w, h, alpha);
            return;
        }
        float r = Math.min(s.roundness, h / 2f);
        float hover = hover(x, y, w, h, hovered && active);
        int idle = active ? glass(0xD0) : glass(0x90);
        int fill = Glass.lerp(idle, Glass.lerp(glass(0xE0), Glass.withAlpha(s.accentColor(), 0xC0), 0.35f), hover);
        if (s.edgeGlow && hover > 0.01f) Glass.glow(g, x, y, w, h, 5, Glass.fade(Glass.withAlpha(s.accentColor(), 70), alpha * hover * s.shadowStrength));
        Glass.gradient(g, x, y, w, h, r, Glass.fade(highlight(fill, s.accentColor(), active ? s.sheen : 0), alpha), Glass.fade(Glass.lerp(fill, 0xFF000000, 0.15f), alpha));
        if (active) glint(g, x, y, w, r, s.accentColor(), s.sheen * s.outlineStrength * alpha * (0.32f + 0.68f * hover));
        int line = Glass.lerp(0x38FFFFFF, Glass.withAlpha(s.accentColor(), 0xE0), hover);
        Glass.outline(g, x, y, w, h, r, Glass.fade(line, alpha * s.outlineStrength), Glass.fade(0x10FFFFFF, alpha * s.outlineStrength));
    }

    /** A slider's track: a glass well with the filled part in the accent colour up to {@code value} (0..1). */
    public static void sliderTrack(GuiGraphicsExtractor g, int x, int y, int w, int h, float value, boolean hovered, float alpha) {
        UiSettings s = settings();
        if (vanilla()) {
            sprite(g, hovered ? "widget/slider_highlighted" : "widget/slider", x, y, w, h, alpha);
            return;
        }
        float r = Math.min(s.roundness, h / 2f);
        Glass.gradient(g, x, y, w, h, r, Glass.fade(glass(0xC8), alpha), Glass.fade(glass(0xE4), alpha));
        float track = h >= 16 ? y + h - 4 : y + h / 2f - 1;
        Glass.rect(g, x + 4, track, w - 8, 2, 1, Glass.fade(0x30000000, alpha));
        Glass.rect(g, x + 4, track, Math.max(0, (w - 8) * value), 2, 1, Glass.fade(Glass.withAlpha(s.accentColor(), 0xDD), alpha));
        Glass.outline(g, x, y, w, h, r, Glass.fade(hovered ? Glass.withAlpha(s.accentColor(), 0xB0) : 0x30FFFFFF, alpha), Glass.fade(0x10FFFFFF, alpha));
    }

    /** A slider's handle: a bright pill. */
    public static void sliderHandle(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hovered, float alpha) {
        UiSettings s = settings();
        if (vanilla()) {
            sprite(g, hovered ? "widget/slider_handle_highlighted" : "widget/slider_handle", x, y, w, h, alpha);
            return;
        }
        float cx = x + w * 0.5f, cy = h >= 16 ? y + h - 3 : y + h * 0.5f;
        if (hovered && s.edgeGlow) Glass.glow(g, cx - 2, cy - 2, 4, 4, 4, Glass.fade(Glass.withAlpha(s.accentColor(), 130), alpha));
        Glass.circle(g, cx, cy, 2.8f, Glass.fade(0x80000000, alpha));
        Glass.circle(g, cx, cy, 2f, Glass.fade(0xFFFFFFFF, alpha));
    }

    /** A text field: a darker glass well, its edge lit in the accent colour while focused. */
    public static void field(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean focused) {
        UiSettings s = settings();
        if (vanilla()) {
            sprite(g, focused ? "widget/text_field_highlighted" : "widget/text_field", x, y, w, h, 1f);
            return;
        }
        float r = Math.min(s.roundness - 1, h / 2f);
        Glass.gradient(g, x, y, w, h, r, glass(0xF0), glass(0xFC));
        Glass.outline(g, x, y, w, h, r, focused ? Glass.withAlpha(s.accentColor(), 0xE0) : 0x30FFFFFF, 0x10FFFFFF);
    }

    /** A menu's backdrop (options lists, world selection...): the theme's glass over the world or panorama. */
    public static void menuBackground(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (vanilla()) {
            Identifier texture = Identifier.withDefaultNamespace(Minecraft.getInstance().level == null
                ? "textures/gui/menu_background.png" : "textures/gui/inworld_menu_background.png");
            g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0f, 0f, w, h, 32, 32,
                vanillaColor(-1, settings().menuBackgroundDim));
            return;
        }
        g.fillGradient(x, y, x + w, y + h, glass(Math.round(0xB0 * settings().menuBackgroundDim)), glass(Math.round(0xD8 * settings().menuBackgroundDim)));
    }
}
