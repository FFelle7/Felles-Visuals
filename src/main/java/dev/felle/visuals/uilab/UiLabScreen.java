package dev.felle.visuals.uilab;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.ColorWheelControl;
import dev.felle.visuals.ui.control.SegmentedControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.SwatchControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.control.UiContext;
import dev.felle.visuals.ui.lab.LabShell;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The interface, previewed with the real painters: your hotbar and inventory, the tooltip of what you hold,
 * menu buttons, a slider and a text field (hover them) on a menu backdrop. The Preview card picks what the stage
 * shows, so every part can be watched while it is set up.
 */
public final class UiLabScreen extends LabShell<UiLabScreen.State> {
    private static final int[] PALETTE = {0x8AB4FF, 0x70D8DC, 0x3FD98A, 0xFFD27A, 0xFF8A2A, 0xFF6B7A, 0xFF5CA8, 0xB45CFF, 0xF2F2FF, 0x9AA4B5};

    /** Everything the lab edits, as one value for undo: the settings as JSON. */
    public record State(String json) {}

    private final UiSettings s = GlassUi.settings();
    private final TemplateCards cards = new TemplateCards(s, s::selectTemplate);
    private boolean night;

    public UiLabScreen(Screen parent) {
        super(parent, "UI Lab", "Hover a style to preview it in the scene", 0x8AB4FF);
    }

    @Override protected void save() { GlassUi.save(); }

    @Override protected State snapshot() { return new State(s.toJson()); }

    @Override protected void restore(State st) {
        UiSettings old = UiSettings.fromJson(st.json());
        if (old != null) { s.copyFrom(old); s.normalize(); }
    }

    @Override protected boolean showFloor() { return false; }
    @Override protected boolean showSpin() { return false; }

    @Override protected float stageFraction() { return 0.55f; }

    // ------------------------------------------------------------------ controls

    private Row toggle(String label, String hint, BooleanSupplier get, Consumer<Boolean> set, boolean needsMaster) {
        return new Row(label, hint, new ToggleControl(get, set), needsMaster ? () -> s.enabled : () -> true);
    }

    private Row slider(String label, String hint, double min, double max, double step, java.util.function.DoubleSupplier get,
                       java.util.function.DoubleConsumer set, java.util.function.DoubleFunction<String> format) {
        return new Row(label, hint, new SliderControl(min, max, step, get::getAsDouble, set::accept, format::apply), () -> true);
    }

    private static String pct(double v) { return Math.round(v * 100) + "%"; }

    private static Row only(BooleanSupplier when, Row row) { return new Row(row.label(), row.hint(), row.control(), when); }

    @Override protected void buildLayout(List<Object> layout) {
        layout.add(new Header("Style"));
        layout.add(new Row(null, "Hover to preview on the stage, click to use. Change anything below and the style keeps your changes.",
            cards));

        layout.add(new Header("Elements"));
        layout.add(toggle("Custom interface", "Apply the style to Minecraft's interface.", () -> s.enabled, v -> s.enabled = v, false));
        layout.add(toggle("Hotbar", "A glass hotbar whose selection glides between slots.", () -> s.hotbar, v -> s.hotbar = v, true));
        layout.add(toggle("Status bars", "Health, hunger, armour, air and experience in this style.", () -> s.statusBars, v -> s.statusBars = v, true));
        layout.add(toggle("Inventories", "Inventories, chests, furnaces and every other container.", () -> s.inventories, v -> s.inventories = v, true));
        layout.add(toggle("Tooltips", "Item tooltips on glass with an accent edge.", () -> s.tooltips, v -> s.tooltips = v, true));
        layout.add(toggle("Buttons", "Menu buttons as glass that lights up on hover.", () -> s.buttons, v -> s.buttons = v, true));
        layout.add(toggle("Sliders and text fields", "Option sliders and typing fields.", () -> s.controls, v -> s.controls = v, true));
        layout.add(toggle("Menu backgrounds", "Options, world lists and other menus on the template's glass.", () -> s.menus, v -> s.menus = v, true));

        BooleanSupplier glass = () -> s.surface == UiSettings.Surface.GLASS;
        layout.add(new Header("Colours"));
        layout.add(new Row("Made of", "Glass panels, or Minecraft's own textures (your resource pack's included).",
            new SegmentedControl<>(List.of(UiSettings.Surface.values()), v -> v.label, () -> s.surface, v -> s.surface = v)));
        layout.add(new Row("Texture tint", "The colour Minecraft's textures are multiplied by. White leaves them as they are.",
            new ColorWheelControl(() -> s.vanillaTint, v -> s.vanillaTint = v), () -> !glass.getAsBoolean()));
        layout.add(new Row("Glass", "The colour of the glass itself.", new SegmentedControl<>(List.of(UiSettings.Theme.values()), t -> t.label,
            () -> s.theme, v -> s.theme = v), glass));
        layout.add(new Row("Glass colour", "Any colour, for the Custom glass.", new ColorWheelControl(() -> s.customColor, v -> s.customColor = v),
            () -> glass.getAsBoolean() && s.theme == UiSettings.Theme.CUSTOM));
        int[][] swatches = Arrays.stream(PALETTE).mapToObj(c -> new int[] {c == 0xF2F2FF ? 0x9AA4B5 : 0xFFFFFF, c}).toArray(int[][]::new);
        layout.add(new Row("Accent", "Selections, edges and hovered buttons.", new SwatchControl(swatches, () -> {
            for (int i = 0; i < PALETTE.length; i++) if (PALETTE[i] == s.accent) return i;
            return -1;
        }, i -> s.accent = PALETTE[i])));
        layout.add(new Row("Accent colour", "Any colour for selections and edges.", new ColorWheelControl(() -> s.accent, v -> s.accent = v)));
        layout.add(new Row("Rainbow accent", "The accent slowly cycles through the colours.", new ToggleControl(() -> s.rainbowAccent, v -> s.rainbowAccent = v)));

        layout.add(only(glass, slider("Glass sheen", "How much accent light catches on the glass.", 0, 1, 0.05, () -> s.sheen, v -> s.sheen = (float) v, UiLabScreen::pct)));
        layout.add(new Header("Containers"));
        layout.add(slider("Container panel", "How solid inventories and chests are. At 0% only the slots remain, so you keep sight of the fight.",
            0, 1, 0.05, () -> s.containerOpacity, v -> s.containerOpacity = (float) v, UiLabScreen::pct));
        layout.add(only(glass, slider("Slot boxes", "How strong the box behind each slot is. 0% shows items alone.",
            0, 3, 0.1, () -> s.containerSlots, v -> s.containerSlots = (float) v, UiLabScreen::pct)));

        layout.add(new Header("Panels"));
        layout.add(slider("Opacity", "How solid panels and textures are.", 0.3, 1, 0.05, () -> s.opacity, v -> s.opacity = (float) v, UiLabScreen::pct));
        layout.add(only(glass, slider("Corners", "How round the corners are.", 2, 10, 0.5, () -> s.roundness, v -> s.roundness = (float) v, v -> String.format(Locale.ROOT, "%.1f px", v))));
        layout.add(only(glass, slider("Outline", "How clearly panel edges show.", 0, 1, 0.05, () -> s.outlineStrength, v -> s.outlineStrength = (float) v, UiLabScreen::pct)));
        layout.add(only(glass, slider("Shadow", "The soft shadow under panels.", 0, 1, 0.05, () -> s.shadowStrength, v -> s.shadowStrength = (float) v, UiLabScreen::pct)));
        layout.add(new Row("Edge glow", "Panels, tooltips and selections catch the accent along their edges.", new ToggleControl(() -> s.edgeGlow, v -> s.edgeGlow = v), glass));
        layout.add(new Row("Tooltip accent edge", "Tooltips outlined in the accent colour.", new ToggleControl(() -> s.tooltipAccentEdge, v -> s.tooltipAccentEdge = v), glass));

        layout.add(new Header("Text"));
        layout.add(new Row("Font", "The typeface for all game text while the interface is on.", new SegmentedControl<>(List.of(UiSettings.UiFont.values()), f -> f.label,
            () -> s.font, v -> s.font = v)));
        layout.add(new Row("Font shadows", "Drop shadows behind text. Off by default for a cleaner, sharper look.",
            new ToggleControl(() -> s.fontShadow, v -> s.fontShadow = v)));

        layout.add(new Header("Hotbar"));
        layout.add(new Row("Selection", "How the selected slot is marked.", new SegmentedControl<>(List.of(UiSettings.Selection.values()), sel -> sel.label,
            () -> s.selection, v -> s.selection = v), glass));
        layout.add(slider("Scale", "The hotbar and its items together.", 0.6, 1.5, 0.05, () -> s.hotbarScale, v -> s.hotbarScale = (float) v, UiLabScreen::pct));
        layout.add(slider("Slot gap", "Space between the nine cells.", 0, 8, 0.5, () -> s.slotGap, v -> s.slotGap = (float) v, v -> String.format(Locale.ROOT, "%.1f px", v)));
        layout.add(slider("Lift", "Lift the hotbar off the bottom edge; the status bars move with it.", 0, 40, 1, () -> s.hotbarLift, v -> s.hotbarLift = (float) v, v -> Math.round(v) + " px"));
        layout.add(new Row("Slot numbers", "A small 1 to 9 in each cell.", new ToggleControl(() -> s.slotNumbers, v -> s.slotNumbers = v)));
        layout.add(new Row("Hotbar background", "The glass panel behind the slots. Off leaves only the nine boxes.", new ToggleControl(() -> s.hotbarBackground, v -> s.hotbarBackground = v)));

        layout.add(new Header("Status bars"));
        layout.add(new Row("Recolour icons", "Hearts, drumsticks, armour and bubbles in colours of your own. They keep their shading.",
            new ToggleControl(() -> s.tintIcons, v -> s.tintIcons = v), () -> s.statusBars));
        layout.add(new Row("Rainbow icons", "The icons slowly cycle through the colours.", new ToggleControl(() -> s.rainbowIcons, v -> s.rainbowIcons = v),
            () -> s.statusBars && s.tintIcons));
        bar(layout, "Health", () -> s.showHealth, v -> s.showHealth = v, () -> s.healthColor, v -> s.healthColor = v);
        bar(layout, "Hunger", () -> s.showHunger, v -> s.showHunger = v, () -> s.hungerColor, v -> s.hungerColor = v);
        bar(layout, "Armour", () -> s.showArmor, v -> s.showArmor = v, () -> s.armorColor, v -> s.armorColor = v);
        bar(layout, "Air", () -> s.showAir, v -> s.showAir = v, () -> s.airColor, v -> s.airColor = v);
        layout.add(new Row("Mount health", "Your horse's or other mount's health.", new ToggleControl(() -> s.showMountHealth, v -> s.showMountHealth = v), () -> s.statusBars));

        layout.add(new Header("Experience bar"));
        layout.add(new Row("Experience bar", "Show the experience bar and level.", new ToggleControl(() -> s.showXp, v -> s.showXp = v), () -> s.statusBars));
        layout.add(new Row("Own colours", "Give the bar and the level number colours of your own.", new ToggleControl(() -> s.xpCustom, v -> s.xpCustom = v),
            () -> s.statusBars && s.showXp));
        BooleanSupplier xp = () -> s.statusBars && s.showXp && s.xpCustom;
        layout.add(new Row("Bar colour", "The filled part of the bar.", new ColorWheelControl(() -> s.xpColor, v -> s.xpColor = v), () -> xp.getAsBoolean() && !s.xpRainbow));
        layout.add(new Row("Level colour", "The level number above the bar.", new ColorWheelControl(() -> s.xpLevelColor, v -> s.xpLevelColor = v), () -> xp.getAsBoolean() && !s.xpRainbow));
        layout.add(new Row("Rainbow", "Bar and number cycle through the colours.", new ToggleControl(() -> s.xpRainbow, v -> s.xpRainbow = v), xp));
        layout.add(new Row("Thickness", "How tall the bar is.", new SliderControl(0.6, 3, 0.1, () -> s.xpThickness, v -> s.xpThickness = (float) v, UiLabScreen::pct), xp));
        layout.add(new Row("Smooth bar", "A rounded bar with a soft track instead of Minecraft's segmented one.", new ToggleControl(() -> s.smoothXp, v -> s.smoothXp = v), xp));

        layout.add(new Header("Screens"));
        layout.add(new Row("Dim behind screens", "The dark tint over the world when an inventory or menu opens.", new ToggleControl(() -> s.dimBehindScreens, v -> s.dimBehindScreens = v)));
        layout.add(new Row("Blur behind screens", "The blur over the world when a screen opens.", new ToggleControl(() -> s.blurBehindScreens, v -> s.blurBehindScreens = v)));
        layout.add(slider("Menu glass", "How much the glass darkens the world behind option menus.", 0, 1, 0.05, () -> s.menuBackgroundDim, v -> s.menuBackgroundDim = (float) v, UiLabScreen::pct));

        layout.add(new Header("Motion"));
        layout.add(slider("Selection glide", "How quickly the hotbar selection reaches its slot.", 1, 60, 1, () -> s.selectionGlide, v -> s.selectionGlide = (float) v, v -> Math.round(v) + ""));
        layout.add(slider("Hover speed", "How quickly buttons light up and fade.", 1, 60, 1, () -> s.hoverSpeed, v -> s.hoverSpeed = (float) v, v -> Math.round(v) + ""));

        layout.add(new Header("Preview"));
        layout.add(toggle("Hotbar", "Show the hotbar on the stage.", () -> s.previewHotbar, v -> s.previewHotbar = v, false));
        layout.add(toggle("Status bars", "Show health, hunger, armour, air and experience.", () -> s.previewBars, v -> s.previewBars = v, false));
        layout.add(toggle("Inventory", "Show an inventory with your items.", () -> s.previewInventory, v -> s.previewInventory = v, false));
        layout.add(toggle("Tooltip", "Show the tooltip of what you hold.", () -> s.previewTooltip, v -> s.previewTooltip = v, false));
        layout.add(toggle("Buttons", "Show two menu buttons.", () -> s.previewButtons, v -> s.previewButtons = v, false));
        layout.add(toggle("Slider and text field", "Show an option slider and a text field.", () -> s.previewControls, v -> s.previewControls = v, false));
        layout.add(toggle("Menu background", "Put the stage on a menu backdrop.", () -> s.previewMenu, v -> s.previewMenu = v, false));

        layout.add(new Header("Reset"));
        layout.add(new Row("Reset styles", "Restore all starting styles. Your element switches stay.",
            new dev.felle.visuals.ui.control.ButtonControl("Reset", false, s::resetTemplates), () -> true));
    }

    private void bar(List<Object> layout, String name, BooleanSupplier shown, Consumer<Boolean> setShown,
                     java.util.function.IntSupplier colour, java.util.function.IntConsumer setColour) {
        layout.add(new Row(name, "Show " + name.toLowerCase(Locale.ROOT) + " at all.", new ToggleControl(shown, setShown), () -> s.statusBars));
        layout.add(new Row(name + " colour", "The colour " + name.toLowerCase(Locale.ROOT) + " is recoloured to.", new ColorWheelControl(colour, setColour),
            () -> s.statusBars && shown.getAsBoolean() && s.tintIcons && !s.rainbowIcons));
    }

    @Override protected List<Chip> chips() {
        return List.of(new Chip(() -> night ? "Night" : "Dusk", 52,
            "Compare contrast against a bright sunset and a moonlit lake.", () -> night = !night, false));
    }

    @Override protected String idleHint() {
        return s.enabled ? "Hover the buttons, slider and field · the hotbar and inventory are yours · Ctrl+Z undo"
            : "Off in game · switch Custom interface on to use it";
    }

    // ------------------------------------------------------------------ stage

    @Override protected void drawStage(UiContext ui, Stage st, float dt) {
        // A hovered style card shows on the whole stage at once, so styles compare without clicking through them.
        int hover = cards.hovered();
        if (hover < 0 || hover == s.activeTemplate) {
            stageIn(ui, st);
            return;
        }
        GlassUi.paintAs(cards.look(hover), () -> stageIn(ui, st));
    }

    private void stageIn(UiContext ui, Stage st) {
        GuiGraphicsExtractor g = ui.g();
        landscape(ui, st);
        if (s.previewMenu && s.menus) GlassUi.menuBackground(g, Math.round(st.x()), Math.round(st.y()), Math.round(st.w()), Math.round(st.h()));
        // Fit the entire composition even at large GUI scales and with a lifted, oversized hotbar.
        UiSettings look = GlassUi.settings();
        float bar = (168 + 8 * look.slotGap + 56) * look.hotbarScale;
        float scale = Math.min(1, Math.min(st.w() / Math.max(302, bar), st.h() / (244 + (23 + look.hotbarLift) * look.hotbarScale)));
        float sw = st.w() / scale, sh = st.h() / scale;
        float cx = sw / 2;
        g.pose().pushMatrix();
        g.pose().translate(st.x(), st.y());
        g.pose().scale(scale, scale);
        Player player = minecraft.player;
        int left = 14, top = 14;
        int index = cards.hovered() < 0 ? s.activeTemplate : cards.hovered();
        String title = UiSettings.TEMPLATE_NAMES[index];
        int ink = Glass.withAlpha(look.accentColor(), 255);
        float tag = font.width(title) + 32;
        Glass.rect(g, sw - tag - 14, top, tag, 18, 9, 0xD9091120);
        Glass.circle(g, sw - tag - 4, top + 9, 2.5f, ink);
        ui.text(title, sw - tag + 4, top + 5, UiContext.TEXT);
        pointerX = (ui.mouseX() - st.x()) / scale;
        pointerY = (ui.mouseY() - st.y()) / scale;
        if (s.previewButtons && s.buttons) drawButtons(ui, left, top);
        if (s.previewControls && s.controls) drawControls(ui, left, top + 52);
        if (player != null) {
            if (s.previewInventory && s.inventories) drawInventory(ui, player, Math.round(cx - 88), Math.max(119, Math.round(sh * 0.40f)));
            if (s.previewTooltip && s.tooltips) {
                ItemStack held = player.getMainHandItem();
                drawTooltip(ui, Math.round(sw - 14), top + 36, held, sw - 174);
            }
            if (s.previewHotbar && s.hotbar) GlassUi.hotbar(g, Math.round(cx), Math.round(sh - 10), player, 1f);
            if (s.previewBars && s.statusBars) {
                float hotbarTop = sh - 10 - (s.previewHotbar && s.hotbar ? (23 + look.hotbarLift) * look.hotbarScale : 23);
                GlassHud.preview(g, Math.round(cx), Math.round(hotbarTop));
            }
        } else {
            ui.centered("Join a world to see your hotbar and inventory", cx, sh - 30, UiContext.TEXT_DIM);
        }
        g.pose().popMatrix();
    }

    /** A fixed horizon and two lighting conditions for evaluating contrast. Only drawn in this lab. */
    private void landscape(UiContext ui, Stage st) {
        GuiGraphicsExtractor g = ui.g();
        int x = Math.round(st.x()), y = Math.round(st.y()), w = Math.round(st.w()), h = Math.round(st.h());
        int horizon = y + h * 2 / 3, sun = x + w * 4 / 5;
        int sky = night ? 0xFF071432 : 0xFF334987, edge = night ? 0xFF348B9B : 0xFFFFB784;
        int light = night ? 0xFFCEF7FF : 0xFFFFE9AF;
        g.fillGradient(x, y, x + w, horizon, ui.c(sky), ui.c(edge));
        g.fillGradient(x, horizon, x + w, y + h, ui.c(night ? 0xFF265476 : 0xFFBD8292), ui.c(0xFF0C1C3C));
        if (night) for (int i = 1; i < 54; i++) {
            int sx = x + i * 173 % w, sy = y + (i * 13 + i * i * 37) % Math.max(1, h / 2);
            g.fill(sx, sy, sx + 1, sy + 1, ui.c(0x90FFFFFF));
        }
        int sy = horizon - h / 5, r = Math.min(w, h) / 17;
        Glass.glow(g, sun - r, sy - r, 2 * r, 2 * r, r * 2, ui.c(Glass.fade(light, 0.48f)));
        Glass.circle(g, sun, sy, r, ui.c(light));
        for (int i = 0; i < 2; i++) {
            int colour = i == 0 ? (night ? 0xFF245074 : 0xFF775780) : (night ? 0xFF112949 : 0xFF403E69);
            for (int j = 0; j < 72; j++) {
                double phase = j * 0.17 + i * 2.4;
                double ridge = 0.085 + 0.04 * Math.sin(phase) + 0.026 * Math.sin(phase * 2.7) + 0.006 * Math.cos(j * 3);
                int rise = Math.round((float) (h * ridge * (1.45 - 0.73 * i)) / 3) * 3;
                int a = x + j * w / 72, b = x + (j + 1) * w / 72;
                g.fill(a, horizon - rise, b, horizon, ui.c(colour));
                g.fillGradient(a, horizon, b, horizon + rise / 2, ui.c(Glass.fade(colour, 0.66f)), ui.c(Glass.fade(colour, 0)));
            }
        }
        for (int j = 0; j < 20; j++) {
            int left = sun - r + (j * 17 % 23) - 12, line = horizon + 3 + j * h / 66;
            g.fill(left, line, left + r + j % 9, line + 1, ui.c(Glass.fade(light, 0.62f - j * 0.026f)));
        }
    }

    private double pointerX, pointerY;
    private boolean over(int x, int y, int w, int h) {
        return pointerX >= x && pointerX < x + w && pointerY >= y && pointerY < y + h;
    }

    private void drawButtons(UiContext ui, int x, int y) {
        String[] labels = {"Back to Game", "Options..."};
        for (int i = 0; i < labels.length; i++) {
            int by = y + i * 24;
            boolean hovered = over(x, by, 120, 20);
            GlassUi.button(ui.g(), x, by, 120, 20, hovered, true, 1f);
            ui.centered(labels[i], x + 60, by + 6, hovered ? 0xFFFFFFFF : 0xFFE0E0E0);
        }
    }

    /** A slider gently sweeping (or following the pointer while hovered) and a text field with a blinking cursor. */
    private void drawControls(UiContext ui, int x, int y) {
        boolean hovered = over(x, y, 120, 20);
        float value = hovered ? Math.clamp((float) (pointerX - x - 4) / 112f, 0f, 1f) : 0.5f + 0.35f * (float) Math.sin(System.nanoTime() / 1e9 * 0.8);
        GlassUi.sliderTrack(ui.g(), x, y, 120, 20, value, hovered, 1f);
        GlassUi.sliderHandle(ui.g(), x + Math.round(value * 112), y, 8, 20, hovered, 1f);
        ui.centered(String.format(Locale.ROOT, "FOV: %d", 30 + Math.round(value * 80)), x + 60, y + 6, 0xFFFFFFFF);
        boolean typing = over(x, y + 26, 120, 20);
        GlassUi.field(ui.g(), x, y + 26, 120, 20, typing);
        String text = typing ? "glass" + ((System.nanoTime() / 500_000_000L) % 2 == 0 ? "_" : "") : "Search...";
        ui.text(text, x + 6, y + 32, typing ? 0xFFE0E0E0 : 0xFF808890);
    }

    /** The main inventory (its three rows of your items) on a glass panel, as a container screen would draw it. */
    private void drawInventory(UiContext ui, Player player, int x, int y) {
        GlassUi.inventoryPanel(ui.g(), x, y, 176, 76);
        // As in game: Minecraft's own dark label on its light panel, a light one on glass or a dark tint.
        UiSettings painted = GlassUi.settings();
        int labelColour = painted.surface == UiSettings.Surface.VANILLA && !painted.vanillaDark() ? 0xFF404040 : GlassUi.LABEL;
        ui.g().text(font, "Inventory", x + 8, y + 6, labelColour, false);
        for (int i = 0; i < 27; i++) {
            int sx = x + 8 + (i % 9) * 18, sy = y + 18 + (i / 9) * 18;
            GlassUi.slotCell(ui.g(), sx, sy);
            ItemStack stack = player.getInventory().getItem(9 + i);
            if (!stack.isEmpty()) {
                ui.g().item(player, stack, sx, sy, i);
                ui.g().itemDecorations(font, stack, sx, sy);
            }
        }
    }

    private void drawTooltip(UiContext ui, int right, int y, ItemStack held, float available) {
        var look = GlassUi.settings();
        String title = ui.fit(held.isEmpty() ? "Item tooltip" : held.getHoverName().getString(), available);
        String info = held.isEmpty() ? "Hold an item to preview" : held.isDamageableItem()
            ? "Durability  " + (held.getMaxDamage() - held.getDamageValue()) + " / " + held.getMaxDamage()
            : "Stack  " + held.getCount() + " / " + held.getMaxStackSize();
        info = ui.fit(info, available);
        int w = Math.max(font.width(title), font.width(info)), x = right - w - 6;
        GlassUi.tooltip(ui.g(), x, y, w, 21);
        ui.g().text(font, title, x, y, 0xFF000000 | look.accentColor(), true);
        ui.g().text(font, info, x, y + 12, 0xFFE1E7EF, true);
    }
}
