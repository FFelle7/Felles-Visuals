package dev.felle.visuals.uilab.hud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.felle.visuals.menu.MenuSettings;
import dev.felle.visuals.ui.Glass;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

/**
 * The HUD editor, over the live game. Drag widgets (they snap to the screen's edges and middle and to each other; hold
 * Alt to place freely), scroll over one to resize it, nudge with the arrow keys, L locks, Delete removes, G toggles
 * snapping. The bar at the bottom adds widgets, edits the selected one, picks a theme, handles profiles and sharing,
 * and the changes to Minecraft's own HUD.
 */
public final class HudEditorScreen extends Screen {
    private enum Panel { NONE, ADD, PROPERTIES, PROFILES, VANILLA, COMBAT }

    private record Button(float x, float y, float w, float h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private static final int ROW = 16, BAR = 22;
    private static final int[] CROSSHAIR_COLOURS = {0xFF3B30, 0xFFFFFF, 0x3FD98A, 0x3DA5FF, 0xFFD75F, 0xFF5CA8, 0xB45CFF};
    private static final String HELP_MOUSE = "Drag to move · Scroll to resize · Right-click to edit · Alt places freely";
    private static final String HELP_KEYS = "Arrows nudge (Shift ×10) · L lock · Delete removes · G snapping · Esc done";
    private static final String LUNAR_NOTE = "Lunar has its own HUD mods: switch off the matching one to avoid doubles.";
    private static final String VARIABLES = "{fps} {ping} {coords} {facing} {speed} {cps} {combo} {reach} {tps} {mem} {biome} {clock} {free} {version} {totems} {pearls} {target} {if totems<2}..{/if} {#FF5555}..{/#} \\n";

    private final Screen parent;
    private final List<Button> buttons = new ArrayList<>();
    private final List<Button> hideButtons = new ArrayList<>();
    /** The toolbar and the open panel: a click on their background belongs to them, not to what is underneath. */
    private final List<Button> surfaces = new ArrayList<>();
    private Panel panel = Panel.NONE;
    private HudProfile.Widget selected;
    private int selectedSlot = -1;
    private double resizeSteps;
    private boolean dragging;
    private float grabX, grabY, guideX = Float.NaN, guideY = Float.NaN;
    private EditBox box;
    private String boxPurpose = "", message = "";
    private long messageUntil;
    private String profileName = "My HUD";
    private List<String> saved;
    private int savedPage, addPage;
    private String deleting = "";
    private HudProfile undo;
    private List<HudProfile.Widget> catalogue;

    public HudEditorScreen(Screen parent) {
        super(Component.literal("HUD editor"));
        this.parent = parent;
    }

    @Override protected void init() {
        box = null;
        boxPurpose = "";
        buttons.clear();
        hideButtons.clear();
        surfaces.clear();
        refreshAll();
    }

    @Override public void removed() {
        selectedSlot = selected == null ? -1 : profile().widgets.indexOf(selected);
        dragging = false;
        resizeSteps = 0;
        guideX = guideY = Float.NaN;
    }

    private void refreshAll() {
        HudData.INSTANCE.tick(minecraft);
        for (HudWidgetView view : HudRuntime.views()) HudRuntime.refresh(minecraft, HudData.INSTANCE, view, true);
    }

    private HudProfile profile() { return HudRuntime.profile(); }

    private void changed() {
        HudRuntime.save();
        for (HudWidgetView view : HudRuntime.views()) view.invalidate();
        refreshAll();
    }

    private void say(String text) {
        message = text;
        messageUntil = System.currentTimeMillis() + 3000;
    }

    private HudWidgetView view(HudProfile.Widget widget) {
        for (HudWidgetView view : HudRuntime.views()) if (view.widget == widget) return view;
        return null;
    }

    /** {x, y, w, h} on screen. */
    private float[] rect(HudWidgetView view) {
        HudProfile.Widget widget = view.widget;
        float w = view.width * widget.scale, h = view.height * widget.scale;
        float x = HudLayout.clamp(HudLayout.position(width, w, widget.anchor.fx, widget.x), w, width);
        float y = HudLayout.clamp(HudLayout.position(height, h, widget.anchor.fy, widget.y), h, height);
        return new float[] {x, y, w, h};
    }

    private HudWidgetView hovered(double mx, double my) {
        List<HudWidgetView> views = HudRuntime.views();
        for (int i = views.size() - 1; i >= 0; i--) {
            HudWidgetView view = views.get(i);
            if (!view.widget.visible) continue;
            float[] r = rect(view);
            if (mx >= r[0] - 2 && mx < r[0] + r[2] + 2 && my >= r[1] - 2 && my < r[1] + r[3] + 2) return view;
        }
        return null;
    }

    // ------------------------------------------------------------------ drawing

    @Override public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g.fill(0, 0, width, height, 0x50000000);
        if (minecraft.level == null) g.fill(0, 0, width, height, 0xFF202428);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        // Undo in the style editor replaces the profile, including its widget instances.
        if (selectedSlot >= 0) {
            if (!profile().widgets.contains(selected)) {
                selected = selectedSlot < profile().widgets.size() ? profile().widgets.get(selectedSlot) : null;
                dropBox();
                refreshAll();
            }
            selectedSlot = -1;
        }
        buttons.clear();
        hideButtons.clear();
        surfaces.clear();
        g.fill(width / 2, 0, width / 2 + 1, height, 0x14FFFFFF);
        g.fill(0, height / 2, width, height / 2 + 1, 0x14FFFFFF);
        HudWidgetView over = hovered(mouseX, mouseY);
        for (HudWidgetView view : HudRuntime.views()) {
            HudProfile.Widget widget = view.widget;
            if (!widget.visible) continue;
            float[] r = rect(view);
            HudRuntime.draw(g, view, profile(), minecraft, width, height);
            boolean isSelected = widget == selected;
            int edge = isSelected ? 0xFF000000 | profile().theme.accent : view == over ? 0xC0FFFFFF : 0x40FFFFFF;
            if (widget.locked) edge = isSelected || view == over ? 0xFFFFA040 : 0x60FFA040;
            frame(g, r[0] - 1, r[1] - 1, r[2] + 2, r[3] + 2, edge);
            if (view.empty) g.text(font, widget.name, (int) r[0] + 3, (int) r[1] + 3, 0x80FFFFFF, true);
            if (isSelected || view == over) {
                float bx = Math.clamp(r[0] + r[2] - 7, 0, width - 9), by = Math.max(0, r[1] - 2);
                Glass.rect(g, bx, by, 9, 9, 4, 0xE0B03030);
                g.text(font, "×", (int) bx + 2, (int) by, 0xFFFFFFFF, false);
                hideButtons.add(new Button(bx, by, 9, 9, () -> { widget.visible = false; if (selected == widget) selected = null; changed(); }));
            }
        }
        if (dragging && profile().snap && profile().gridSize > 0) {
            int step = Math.max(4, profile().gridSize);
            for (int gx = step; gx < width; gx += step) g.fill(gx, 0, gx + 1, height, 0x10FFFFFF);
            for (int gy = step; gy < height; gy += step) g.fill(0, gy, width, gy + 1, 0x10FFFFFF);
        }
        if (dragging && !Float.isNaN(guideX)) g.fill(Math.round(guideX), 0, Math.round(guideX) + 1, height, 0x90FF3DCB);
        if (dragging && !Float.isNaN(guideY)) g.fill(0, Math.round(guideY), width, Math.round(guideY) + 1, 0x90FF3DCB);
        // Help sits above the toolbar (the top of the screen belongs to boss bars and the music display).
        int help = height - BAR - 66;
        if (panel == Panel.NONE) {
            centred(g, HELP_MOUSE, help, 0xC0FFFFFF);
            centred(g, HELP_KEYS, help + 11, 0xC0FFFFFF);
            if (MenuSettings.onLunar()) centred(g, LUNAR_NOTE, help - 12, 0x90FFD75F);
        }
        if (System.currentTimeMillis() < messageUntil) centred(g, message, toolbarY() + BAR + 3, 0xFF8AB4FF);
        if (panel == Panel.NONE && profile().widgets.stream().noneMatch(widget -> widget.visible)) {
            String hint = "No widgets yet. Add one, or load a preset under Profiles.";
            centred(g, hint, height / 2 - 4, 0xFFFFFFFF);
        }
        panelContent(g, mouseX, mouseY);
        toolbar(g, mouseX, mouseY);
        super.extractRenderState(g, mouseX, mouseY, a);
    }

    private void centred(GuiGraphicsExtractor g, String text, int y, int colour) {
        int plate = font.width(text) / 2 + 5;
        Glass.rect(g, width / 2f - plate, y - 3, plate * 2, 13, 3, 0xC0101419);
        if (font.width(text) > width - 8) text = font.plainSubstrByWidth(text, width - 8 - font.width("…")) + "…";
        g.text(font, text, (width - font.width(text)) / 2, y, colour, true);
    }

    private static void frame(GuiGraphicsExtractor g, float x, float y, float w, float h, int colour) {
        int x0 = Math.round(x), y0 = Math.round(y), x1 = Math.round(x + w), y1 = Math.round(y + h);
        g.fill(x0, y0, x1, y0 + 1, colour);
        g.fill(x0, y1 - 1, x1, y1, colour);
        g.fill(x0, y0 + 1, x0 + 1, y1 - 1, colour);
        g.fill(x1 - 1, y0 + 1, x1, y1 - 1, colour);
    }

    private void button(GuiGraphicsExtractor g, float x, float y, float w, String label, boolean on, int mouseX, int mouseY, Runnable action) {
        Button button = new Button(x, y, w, ROW - 2, action);
        boolean over = button.contains(mouseX, mouseY);
        Glass.rect(g, x, y, w, ROW - 2, 4, on ? Glass.withAlpha(Glass.lerp(0xFF000000 | profile().theme.accent, 0xFF0B101A, .45f), 0xE0) : over ? 0x50FFFFFF : 0x28FFFFFF);
        String shown = font.width(label) > w - 4 ? font.plainSubstrByWidth(label, (int) w - 8) + "…" : label;
        g.text(font, shown, (int) (x + (w - font.width(shown)) / 2), (int) y + 3, 0xFFFFFFFF, true);
        buttons.add(button);
    }

    private void toolbar(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        HudProfile p = profile();
        String snap = !p.snap ? "Snap ✗" : p.gridSize == 0 ? "Snap ✓" : "Grid " + p.gridSize;
        String[] labels = {"+ Add", "Edit widget", "Theme…", "Profiles", "Vanilla", "Combat", snap, "Done"};
        float[] widths = {44, 62, 48, 48, 46, 46, 42, 34};
        boolean[] on = {panel == Panel.ADD, panel == Panel.PROPERTIES, false, panel == Panel.PROFILES,
                panel == Panel.VANILLA, panel == Panel.COMBAT, false, false};
        Runnable[] actions = {
                () -> toggle(Panel.ADD),
                () -> { if (selected == null) say("Click a widget first."); else toggle(Panel.PROPERTIES); },
                () -> minecraft.gui.setScreen(new HudStyleScreen(this, -1)),
                () -> toggle(Panel.PROFILES),
                () -> toggle(Panel.VANILLA),
                () -> toggle(Panel.COMBAT),
                this::cycleSnap,
                this::onClose};
        float total = 5;
        for (float each : widths) total += each + 3;
        // Shrinks to the window, so a large GUI scale does not cut buttons off.
        float fit = Math.min(1, (width - 4) / total);
        float w = total * fit, x = (width - w) / 2f, y = toolbarY();
        Glass.rect(g, x, y, w, BAR, 6, 0xE0141619);
        surfaces.add(new Button(x, y, w, BAR, () -> { }));
        float bx = x + 4 * fit;
        for (int i = 0; i < labels.length; i++) {
            button(g, bx, y + 4, widths[i] * fit, labels[i], on[i], mouseX, mouseY, actions[i]);
            bx += (widths[i] + 3) * fit;
        }
    }

    /** Off, edges and widgets, and edges plus an 8 or 16 pixel grid. */
    private void cycleSnap() {
        HudProfile p = profile();
        if (!p.snap) {
            p.snap = true;
            p.gridSize = 0;
            say("Snapping to the screen and other widgets.");
        } else if (p.gridSize == 0 || p.gridSize == 8) {
            p.gridSize = p.gridSize == 0 ? 8 : 16;
            say("Also snapping to a " + p.gridSize + "-pixel grid.");
        } else {
            p.snap = false;
            p.gridSize = 0;
            say("Snapping off.");
        }
        changed();
    }

    private void toggle(Panel next) {
        panel = panel == next ? Panel.NONE : next;
        saved = null;
        deleting = "";
        dropBox();
    }

    private int panelHeight() {
        return switch (panel) {
            case NONE -> 0;
            case ADD -> 14 + ROW * 12;
            case PROPERTIES -> 14 + ROW * 8;
            case PROFILES -> 14 + ROW * 11;
            case COMBAT -> 14 + ROW * 10;
            default -> 14 + ROW * 7;
        };
    }

    private int toolbarY() {
        // Keep four pixels clear above the panel and between it and the toolbar at high GUI scales.
        return Math.max(height - BAR - 40, panelHeight() + 8);
    }

    private void panelContent(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (panel == Panel.PROPERTIES && selected == null) panel = Panel.NONE;
        if (panel == Panel.NONE) {
            dropBox();
            return;
        }
        float w = Math.min(300, width - 8), h = panelHeight();
        float x = (width - w) / 2f, y = toolbarY() - 4 - h;
        surfaces.add(new Button(x, y, w, h, () -> { }));
        Glass.rect(g, x, y, w, h, 8, 0xF0141619);
        Glass.outline(g, x, y, w, h, 8, 0x40FFFFFF, 0x14FFFFFF);
        switch (panel) {
            case ADD -> addPanel(g, x + 6, y + 6, w - 12, mouseX, mouseY);
            case PROPERTIES -> properties(g, x + 6, y + 6, w - 12, mouseX, mouseY);
            case PROFILES -> profilePanel(g, x + 6, y + 6, w - 12, mouseX, mouseY);
            case VANILLA -> vanillaPanel(g, x + 6, y + 6, w - 12, mouseX, mouseY);
            case COMBAT -> combatPanel(g, x + 6, y + 6, w - 12, mouseX, mouseY);
            default -> { }
        }
    }

    private void addPanel(GuiGraphicsExtractor g, float x, float y, float w, int mouseX, int mouseY) {
        float half = (w - 4) / 2;
        if (catalogue == null) catalogue = HudProfile.catalogue();
        for (int i = 0; i < catalogue.size(); i++) {
            HudProfile.Widget offered = catalogue.get(i);
            button(g, x + (i % 2) * (half + 4), y + (i / 2) * ROW, half, offered.name, false, mouseX, mouseY, () -> {
                if (profile().widgets.size() >= HudProfile.MAX_WIDGETS) { say("That is the most widgets a profile holds."); return; }
                HudProfile.Widget added = offered.copy();
                profile().widgets.add(added);
                selected = added;
                panel = Panel.NONE;
                changed();
            });
        }
        float row = y + (catalogue.size() + 1) / 2 * ROW + 2;
        List<HudProfile.Widget> hiddenOnes = profile().widgets.stream().filter(widget -> !widget.visible).toList();
        g.text(font, hiddenOnes.isEmpty() ? "Nothing hidden." : "Hidden (click to show):", (int) x, (int) row + 3, 0xA0FFFFFF, false);
        for (int i = 0; i < Math.min(2, hiddenOnes.size()); i++) {
            HudProfile.Widget widget = hiddenOnes.get(Math.floorMod(addPage + i, hiddenOnes.size()));
            button(g, x + 118 + i * 74, row, 70, widget.name, false, mouseX, mouseY, () -> { widget.visible = true; selected = widget; changed(); });
        }
        if (hiddenOnes.size() > 2) button(g, x + w - 20, row, 20, "»", false, mouseX, mouseY, () -> addPage += 2);
    }

    private void properties(GuiGraphicsExtractor g, float x, float y, float w, int mouseX, int mouseY) {
        HudProfile.Widget widget = selected;
        float half = (w - 4) / 2;
        g.text(font, font.plainSubstrByWidth(widget.name, (int) w - 100), (int) x, (int) y + 3, 0xFFFFFFFF, true);
        button(g, x + w - 96, y, 20, "−", false, mouseX, mouseY, () -> resize(widget, -0.1f));
        g.text(font, Math.round(widget.scale * 100) + "%", (int) (x + w - 68), (int) y + 3, 0xFFFFFFFF, false);
        button(g, x + w - 34, y, 20, "+", false, mouseX, mouseY, () -> resize(widget, 0.1f));
        y += ROW;
        button(g, x, y, w, widget.style == null ? "All settings (follows the HUD theme)" : "All settings (own look)", true,
                mouseX, mouseY, () -> minecraft.gui.setScreen(new HudStyleScreen(this, profile().widgets.indexOf(widget))));
        y += ROW;
        button(g, x, y, half, "Show: " + widget.rule.label, false, mouseX, mouseY, () -> {
            widget.rule = HudProfile.Rule.values()[(widget.rule.ordinal() + 1) % HudProfile.Rule.values().length];
            changed();
        });
        button(g, x + half + 4, y, half, widget.locked ? "Locked" : "Unlocked", widget.locked, mouseX, mouseY, () -> { widget.locked = !widget.locked; changed(); });
        y += ROW;
        button(g, x, y, half, "Duplicate", false, mouseX, mouseY, () -> {
            if (profile().widgets.size() >= HudProfile.MAX_WIDGETS) return;
            HudProfile.Widget copy = widget.copy();
            copy.x += 8;
            copy.y += 8;
            copy.locked = false;
            profile().widgets.add(copy);
            selected = copy;
            changed();
        });
        button(g, x + half + 4, y, half, "Remove", false, mouseX, mouseY, () -> remove(widget));
        y += ROW + 2;
        switch (widget.type) {
            case TEXT -> {
                g.text(font, "Text (variables below)", (int) x, (int) y, 0xA0FFFFFF, false);
                box("text:" + System.identityHashCode(widget), x, y + 11, w, 512, widget.text, value -> {
                    widget.text = value;
                    changed();
                });
                int line = (int) y + 33;
                for (var part : font.split(Component.literal(VARIABLES), (int) w)) {
                    g.text(font, part, (int) x, line, 0x80FFFFFF, false);
                    line += 10;
                }
            }
            case ITEMS -> {
                dropBox();
                button(g, x, y, half, "Add held item", false, mouseX, mouseY, () -> {
                    var held = minecraft.player == null ? null : minecraft.player.getMainHandItem();
                    if (held == null || held.isEmpty()) { say("Hold the item you want counted."); return; }
                    String id = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
                    if (!widget.items.contains(id) && widget.items.size() < 12) widget.items.add(id);
                    changed();
                });
                button(g, x + half + 4, y, half, "Remove last item", false, mouseX, mouseY, () -> {
                    if (!widget.items.isEmpty()) widget.items.removeLast();
                    changed();
                });
            }
            case ALERTS -> {
                dropBox();
                g.text(font, "Warn when armor is below " + widget.threshold + "%", (int) x, (int) y + 3, 0xFFFFFFFF, false);
                button(g, x + w - 44, y, 20, "−", false, mouseX, mouseY, () -> { widget.threshold = Math.max(1, widget.threshold - 5); changed(); });
                button(g, x + w - 20, y, 20, "+", false, mouseX, mouseY, () -> { widget.threshold = Math.min(90, widget.threshold + 5); changed(); });
            }
            default -> dropBox();
        }
    }

    private void profilePanel(GuiGraphicsExtractor g, float x, float y, float w, int mouseX, int mouseY) {
        g.text(font, "Start from a preset (replaces the widgets)", (int) x, (int) y + 2, 0xA0FFFFFF, false);
        y += ROW - 3;
        float each = (w + 4) / HudProfile.PRESETS.size() - 4;
        for (int i = 0; i < HudProfile.PRESETS.size(); i++) {
            String preset = HudProfile.PRESETS.get(i);
            button(g, x + i * (each + 4), y, each, preset, false, mouseX, mouseY, () -> {
                remember();
                profile().widgets = HudProfile.preset(preset);
                selected = null;
                changed();
                say("Loaded the " + preset + " layout.");
            });
        }
        y += ROW + 2;
        g.text(font, "Share: copy a code, or paste one a friend sent", (int) x, (int) y + 2, 0xA0FFFFFF, false);
        y += ROW - 3;
        float half = (w - 4) / 2;
        button(g, x, y, half, "Copy share code", false, mouseX, mouseY, () -> {
            minecraft.keyboardHandler.setClipboard(profile().share());
            say("HUD code copied to the clipboard.");
        });
        button(g, x + half + 4, y, half, "Paste share code", false, mouseX, mouseY, () -> {
            HudProfile pasted = HudProfile.unshare(minecraft.keyboardHandler.getClipboard());
            if (pasted == null) { say("The clipboard holds no HUD code."); return; }
            remember();
            selected = null;
            HudRuntime.use(pasted);
            changed();
            say("HUD imported.");
        });
        y += ROW + 2;
        g.text(font, "Your saved profiles (config/fellesvisuals/hud-profiles)", (int) x, (int) y + 2, 0xA0FFFFFF, false);
        y += ROW - 3;
        box("profile", x, y, w - 56, 32, profileName, value -> profileName = value);
        button(g, x + w - 52, y + 2, 52, "Save", false, mouseX, mouseY, () -> {
            say(HudRuntime.saveAs(profileName) ? "Saved " + HudRuntime.safeName(profileName) + "." : "Give it a name first.");
            saved = null;
        });
        y += ROW + 6;
        // Listed when the panel opens or changes, not from disk every frame.
        if (saved == null) saved = HudRuntime.savedProfiles();
        int pages = Math.max(1, (saved.size() + 3) / 4);
        savedPage = Math.floorMod(savedPage, pages);
        for (int i = 0; i < 4 && savedPage * 4 + i < saved.size(); i++) {
            String name = saved.get(savedPage * 4 + i);
            button(g, x, y + i * ROW, w - 60, "Load " + name, false, mouseX, mouseY, () -> {
                remember();
                selected = null;
                if (HudRuntime.load(name)) {
                    changed();
                    profileName = name;
                    dropBox();
                    deleting = "";
                    say("Loaded " + name + " · Undo brings the old one back.");
                }
            });
            button(g, x + w - 56, y + i * ROW, 56, name.equals(deleting) ? "Sure?" : "Delete", false, mouseX, mouseY, () -> {
                if (!name.equals(deleting)) { deleting = name; return; }
                say(HudRuntime.delete(name) ? "Deleted " + name + "." : "Could not delete " + name + ".");
                deleting = "";
                saved = null;
            });
        }
        y += ROW * 4;
        if (pages > 1) button(g, x, y, half, "More profiles (" + (savedPage + 1) + "/" + pages + ")", false, mouseX, mouseY, () -> savedPage++);
        if (undo != null) {
            button(g, x + half + 4, y, half, "Undo load", false, mouseX, mouseY, () -> {
                HudRuntime.use(undo);
                undo = null;
                selected = null;
                changed();
                say("Previous HUD restored.");
            });
        }
    }

    /** Keeps the current HUD so a preset, paste or load can be taken back. */
    private void remember() {
        undo = HudProfile.fromJson(profile().toJson());
    }

    private void vanillaPanel(GuiGraphicsExtractor g, float x, float y, float w, int mouseX, int mouseY) {
        HudProfile p = profile();
        g.text(font, "Minecraft's own HUD. Everything off leaves it untouched.", (int) x, (int) y + 2, 0xA0FFFFFF, false);
        y += ROW - 3;
        button(g, x, y, w, "Time left on effect icons: " + onOff(p.effectTimers), p.effectTimers, mouseX, mouseY, () -> { p.effectTimers = !p.effectTimers; changed(); });
        button(g, x, y + ROW, w, "Hide effect icons (use the effects widget): " + onOff(p.hideVanillaEffects), p.hideVanillaEffects, mouseX, mouseY, () -> { p.hideVanillaEffects = !p.hideVanillaEffects; changed(); });
        button(g, x, y + ROW * 2, w, "Colored crosshair on a target: " + onOff(p.crosshairHighlight), p.crosshairHighlight, mouseX, mouseY, () -> { p.crosshairHighlight = !p.crosshairHighlight; changed(); });
        button(g, x, y + ROW * 3, w, "Hide the scoreboard sidebar: " + onOff(p.hideScoreboard), p.hideScoreboard, mouseX, mouseY, () -> { p.hideScoreboard = !p.hideScoreboard; changed(); });
        button(g, x, y + ROW * 4, w, "Hide boss bars: " + onOff(p.hideBossBars), p.hideBossBars, mouseX, mouseY, () -> { p.hideBossBars = !p.hideBossBars; changed(); });
        button(g, x, y + ROW * 5, w - 14, "Crosshair color on a target", false, mouseX, mouseY, () -> {
            int at = 0;
            for (int i = 0; i < CROSSHAIR_COLOURS.length; i++) if (CROSSHAIR_COLOURS[i] == p.crosshairColor) at = i;
            p.crosshairColor = CROSSHAIR_COLOURS[(at + 1) % CROSSHAIR_COLOURS.length];
            changed();
        });
        g.fill((int) (x + w - 10), (int) (y + ROW * 5 + 3), (int) (x + w - 2), (int) (y + ROW * 5 + 11), 0xFF000000 | p.crosshairColor);
    }

    private static String onOff(boolean value) { return value ? "on" : "off"; }

    private void combatPanel(GuiGraphicsExtractor g, float x, float y, float w, int mouseX, int mouseY) {
        HudProfile p = profile();
        float half = (w - 4) / 2, right = x + half + 4;
        g.text(font, "Combat additions. Nothing changes until you choose it.", (int) x, (int) y + 2, 0xA0FFFFFF, false);
        y += ROW - 3;
        button(g, x, y, half, "Crosshair: " + p.crosshairStyle.label, p.crosshairStyle != HudProfile.CrosshairStyle.VANILLA,
                mouseX, mouseY, () -> {
                    var styles = HudProfile.CrosshairStyle.values();
                    p.crosshairStyle = styles[(p.crosshairStyle.ordinal() + 1) % styles.length];
                    changed();
                });
        button(g, right, y, half, "Outline: " + onOff(p.crosshairOutline), p.crosshairOutline, mouseX, mouseY,
                () -> { p.crosshairOutline = !p.crosshairOutline; changed(); });
        stepper(g, x, y + ROW, w, "Length or radius", p.crosshairSize, 1, 15, v -> p.crosshairSize = v, mouseX, mouseY);
        stepper(g, x, y + ROW * 2, w, "Gap (cross)", p.crosshairGap, 0, 10, v -> p.crosshairGap = v, mouseX, mouseY);
        stepper(g, x, y + ROW * 3, w, "Thickness or dot size", p.crosshairThickness, 1, 5, v -> p.crosshairThickness = v, mouseX, mouseY);
        swatch(g, x, y + ROW * 4, half, "Crosshair color", p.crosshairShapeColor, v -> p.crosshairShapeColor = v, mouseX, mouseY);
        swatch(g, right, y + ROW * 4, half, "Target color", p.crosshairColor, v -> p.crosshairColor = v, mouseX, mouseY);
        button(g, x, y + ROW * 5, half, "Color on target: " + onOff(p.crosshairHighlight), p.crosshairHighlight, mouseX, mouseY,
                () -> { p.crosshairHighlight = !p.crosshairHighlight; changed(); });
        button(g, right, y + ROW * 5, half, "Target brackets: " + onOff(p.targetBrackets), p.targetBrackets, mouseX, mouseY,
                () -> { p.targetBrackets = !p.targetBrackets; changed(); });
        button(g, x, y + ROW * 6, half, "Hit markers: " + onOff(p.hitMarkers), p.hitMarkers, mouseX, mouseY,
                () -> { p.hitMarkers = !p.hitMarkers; changed(); });
        swatch(g, right, y + ROW * 6, half, "Marker color", p.hitMarkerColor, v -> p.hitMarkerColor = v, mouseX, mouseY);
        button(g, x, y + ROW * 7, half, "TNT timers: " + onOff(p.tntTimers), p.tntTimers, mouseX, mouseY,
                () -> { p.tntTimers = !p.tntTimers; changed(); });
        button(g, right, y + ROW * 7, half, "Teammate markers: " + onOff(p.teamMarkers), p.teamMarkers, mouseX, mouseY,
                () -> { p.teamMarkers = !p.teamMarkers; changed(); });
        String other = HudEffects.otherCrosshairMod();
        if (other != null) g.text(font, "Our crosshair shape stands down for " + other + ".", (int) x, (int) (y + ROW * 8) + 3, 0xFFFFD75F, false);
    }

    private void stepper(GuiGraphicsExtractor g, float x, float y, float w, String label, int value, int min, int max,
            java.util.function.IntConsumer set, int mouseX, int mouseY) {
        g.text(font, label + ": " + value, (int) x, (int) y + 3, 0xFFFFFFFF, false);
        button(g, x + w - 44, y, 20, "−", false, mouseX, mouseY, () -> { set.accept(Math.max(min, value - 1)); changed(); });
        button(g, x + w - 20, y, 20, "+", false, mouseX, mouseY, () -> { set.accept(Math.min(max, value + 1)); changed(); });
    }

    /** Steps through the stock colours, with the current one shown beside the button. */
    private void swatch(GuiGraphicsExtractor g, float x, float y, float w, String label, int colour,
            java.util.function.IntConsumer set, int mouseX, int mouseY) {
        button(g, x, y, w - 14, label, false, mouseX, mouseY, () -> {
            int at = -1;
            for (int i = 0; i < CROSSHAIR_COLOURS.length; i++) if (CROSSHAIR_COLOURS[i] == colour) at = i;
            set.accept(CROSSHAIR_COLOURS[(at + 1) % CROSSHAIR_COLOURS.length]);
            changed();
        });
        g.fill((int) (x + w - 10), (int) (y + 3), (int) (x + w - 2), (int) (y + 11), 0xFF000000 | colour);
    }

    // ------------------------------------------------------------------ the one text field

    private void box(String purpose, float x, float y, float w, int max, String value, java.util.function.Consumer<String> edit) {
        if (box != null && purpose.equals(boxPurpose)) {
            box.setPosition((int) x, (int) y);
            return;
        }
        dropBox();
        box = new EditBox(font, (int) x, (int) y, (int) w, 18, Component.literal("HUD text"));
        box.setMaxLength(max);
        box.setValue(value);
        box.setResponder(edit);
        boxPurpose = purpose;
        addRenderableWidget(box);
    }

    private void dropBox() {
        if (box == null) return;
        if (getFocused() == box) setFocused(null);
        removeWidget(box);
        box = null;
        boxPurpose = "";
    }

    // ------------------------------------------------------------------ input

    private void resize(HudProfile.Widget widget, float by) {
        widget.scale = Math.round(Math.clamp(widget.scale + by, 0.5f, 3f) * 20) / 20f;
        changed();
    }

    private void remove(HudProfile.Widget widget) {
        profile().widgets.remove(widget);
        if (selected == widget) selected = null;
        panel = Panel.NONE;
        dropBox();
        changed();
    }

    private boolean overPanel(double mx, double my) {
        for (Button surface : surfaces) if (surface.contains(mx, my)) return true;
        return false;
    }

    private static boolean press(List<Button> targets, double mx, double my) {
        for (int i = targets.size() - 1; i >= 0; i--) {
            Button button = targets.get(i);
            if (button.contains(mx, my)) {
                button.action().run();
                return true;
            }
        }
        return false;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        boolean left = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
        if (!left && (dragging || event.button() != InputConstants.MOUSE_BUTTON_RIGHT)) return false;
        if (dragging) finishDrag();
        resizeSteps = 0;
        if (box != null && box.isMouseOver(mx, my)) return super.mouseClicked(event, doubleClick);
        if (box != null) box.setFocused(false);
        setFocused(null);
        if (left && press(buttons, mx, my)) return true;
        if (overPanel(mx, my)) return true;
        if (left && press(hideButtons, mx, my)) return true;
        HudWidgetView hit = hovered(mx, my);
        if (hit == null) {
            // Clicking outside closes what is open.
            selected = null;
            panel = Panel.NONE;
            dropBox();
            return true;
        }
        selected = hit.widget;
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            panel = Panel.PROPERTIES;
            dropBox();
            return true;
        }
        if (panel == Panel.PROPERTIES) dropBox();
        if (!selected.locked) {
            float[] r = rect(hit);
            dragging = true;
            grabX = (float) mx - r[0];
            grabY = (float) my - r[1];
        }
        return true;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        HudWidgetView view = dragging && selected != null ? view(selected) : null;
        if (view == null || selected.locked) return super.mouseDragged(event, dx, dy);
        float[] r = rect(view);
        float x = (float) event.x() - grabX, y = (float) event.y() - grabY;
        guideX = guideY = Float.NaN;
        if (profile().snap && !event.hasAltDown()) {
            List<HudWidgetView> views = HudRuntime.views();
            float[] across = new float[3 + views.size() * 3], down = new float[3 + views.size() * 3];
            across[0] = 4; across[1] = width / 2f; across[2] = width - 4;
            down[0] = 4; down[1] = height / 2f; down[2] = height - 4;
            int count = 3;
            for (HudWidgetView other : views) {
                if (other == view || !other.widget.visible) continue;
                float[] o = rect(other);
                across[count] = o[0]; down[count] = o[1]; count++;
                across[count] = o[0] + o[2] / 2; down[count] = o[1] + o[3] / 2; count++;
                across[count] = o[0] + o[2]; down[count] = o[1] + o[3]; count++;
            }
            HudLayout.Snap sx = HudLayout.snap(x, r[2], across, count, 4), sy = HudLayout.snap(y, r[3], down, count, 4);
            // An edge or widget guide wins; otherwise the grid.
            x = Float.isNaN(sx.guide()) ? HudLayout.grid(x, profile().gridSize) : sx.position();
            y = Float.isNaN(sy.guide()) ? HudLayout.grid(y, profile().gridSize) : sy.position();
            guideX = sx.guide();
            guideY = sy.guide();
        }
        place(view, x, y);
        return true;
    }

    /** Puts the widget at (x, y), hung from the anchor of the screen region it is now in. */
    private void place(HudWidgetView view, float x, float y) {
        HudProfile.Widget widget = view.widget;
        float w = view.width * widget.scale, h = view.height * widget.scale;
        x = HudLayout.clamp(x, w, width);
        y = HudLayout.clamp(y, h, height);
        widget.anchor = HudLayout.anchorFor(x + w / 2, y + h / 2, width, height);
        widget.x = HudLayout.offset(width, w, widget.anchor.fx, x);
        widget.y = HudLayout.offset(height, h, widget.anchor.fy, y);
    }

    private void finishDrag() {
        dragging = false;
        guideX = guideY = Float.NaN;
        HudRuntime.save();
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            finishDrag();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY == 0) return super.mouseScrolled(mx, my, scrollX, scrollY);
        if (dragging || overPanel(mx, my)) return true;
        HudWidgetView hit = hovered(mx, my);
        if (hit == null || hit.widget.locked) return super.mouseScrolled(mx, my, scrollX, scrollY);
        if (selected != hit.widget) {
            if (panel == Panel.PROPERTIES) dropBox();
            selected = hit.widget;
            resizeSteps = 0;
        }
        // Trackpads send fractional ticks and fast wheels may combine multiple ticks.
        resizeSteps += scrollY;
        int ticks = (int) resizeSteps;
        resizeSteps -= ticks;
        if (ticks != 0) resize(hit.widget, ticks * 0.05f);
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (box != null && box.isFocused() && !event.isEscape()) return super.keyPressed(event);
        if (event.isEscape()) {
            if (panel != Panel.NONE) {
                panel = Panel.NONE;
                deleting = "";
                dropBox();
            } else {
                onClose();
            }
            return true;
        }
        int key = event.key();
        if (key == InputConstants.KEY_G) {
            cycleSnap();
            return true;
        }
        HudWidgetView view = selected == null ? null : view(selected);
        if (view == null) return super.keyPressed(event);
        if (key == InputConstants.KEY_L) {
            selected.locked = !selected.locked;
            changed();
            say(selected.locked ? selected.name + " locked." : selected.name + " unlocked.");
            return true;
        }
        if (selected.locked) return super.keyPressed(event);
        if (key == InputConstants.KEY_DELETE) {
            remove(selected);
            return true;
        }
        float step = event.hasShiftDown() ? 10 : 1;
        float[] r = rect(view);
        float dx = event.isLeft() ? -step : event.isRight() ? step : 0, dy = event.isUp() ? -step : event.isDown() ? step : 0;
        if (dx == 0 && dy == 0) return super.keyPressed(event);
        place(view, r[0] + dx, r[1] + dy);
        HudRuntime.save();
        return true;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() {
        HudRuntime.save();
        minecraft.gui.setScreen(parent);
    }
}
