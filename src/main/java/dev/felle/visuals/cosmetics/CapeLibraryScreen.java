package dev.felle.visuals.cosmetics;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

/**
 * The cape library: every cape image as a thumbnail, with search, favourites, renaming and a recoverable
 * trash. Click a cape to select it, double-click (or "Wear") to put it on.
 */
public final class CapeLibraryScreen extends Screen {
    private static final int ACCENT = 0xE6C27A, CARD_W = 58, CARD_H = 98, GAP = 8, PANEL_W = 176;
    private enum Tab { ALL, FAVORITES, TRASH }

    private final Screen parent;
    private final CapeLibrary library = new CapeLibrary(CapeManager.folder());
    private Tab tab = Tab.ALL;
    private String selected;
    private EditBox search, renameBox;
    private boolean renaming;
    private String message = "";
    private float scroll, scrollTarget, contentHeight, open;
    private long lastFrame, lastClickMs;
    private String lastClicked;
    private List<String> visible = List.of();
    private final List<ButtonControl> buttons = new ArrayList<>();
    private final java.util.Map<String, ButtonControl> buttonCache = new java.util.HashMap<>();
    private final List<Runnable> actions = new ArrayList<>();
    // Layout, recomputed each frame.
    private float wx, wy, ww, wh, gx, gy, gw, gh, px;

    public CapeLibraryScreen(Screen parent) {
        super(Component.literal("Cape library"));
        this.parent = parent;
        library.purgeExpired(System.currentTimeMillis());
        selected = FellesVisualsClient.settings().capeName.isEmpty() ? null : FellesVisualsClient.settings().capeName;
    }

    @Override protected void init() {
        search = new EditBox(font, 0, 0, 130, 14, Component.literal("Search"));
        search.setHint(Component.literal("Search capes"));
        search.setMaxLength(48);
        addRenderableWidget(search);
        renameBox = new EditBox(font, 0, 0, 150, 14, Component.literal("New name"));
        renameBox.setMaxLength(48);
        renameBox.visible = false;
        addRenderableWidget(renameBox);
    }

    private long refreshedAt;
    private String refreshedFor = "";
    private int trashCount;

    /** Re-reads the folder twice a second, or at once after a change (search, tab or an action). */
    private void refresh() {
        String key = tab + "|" + search.getValue();
        long now = System.currentTimeMillis();
        if (key.equals(refreshedFor) && now - refreshedAt < 500) return;
        refreshedFor = key;
        refreshedAt = now;
        trashCount = library.trashed().size();
        visible = tab == Tab.TRASH ? library.trashed() : library.capes(search.getValue(), tab == Tab.FAVORITES);
        if (tab == Tab.TRASH && search != null && !search.getValue().isBlank())
            visible = visible.stream().filter(n -> n.toLowerCase().contains(search.getValue().trim().toLowerCase())).toList();
    }

    private void layout() {
        ww = Math.min(width - 20, 720);
        wh = Math.min(height - 20, 410);
        wx = (width - ww) / 2f;
        wy = (height - wh) / 2f + (1 - open) * 10;
        gx = wx + 12; gy = wy + 56; gw = ww - 24 - PANEL_W - 12; gh = wh - 56 - 26;
        px = gx + gw + 12;
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        if (minecraft.level == null) { super.extractBackground(g, mouseX, mouseY, a); return; }
        extractBlurredBackground(g);
        g.fillGradient(0, 0, width, height, Glass.fade(0x30080808, open), Glass.fade(0x5C050505, open));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        open = Glass.approach(open, 1f, dt, 9f);
        scroll = Glass.approach(scroll, scrollTarget, dt, 18f);
        layout();
        refresh();
        UiContext ui = new UiContext(g, font, mouseX, mouseY, dt, ACCENT, open, true);
        Glass.glow(g, wx + 6, wy + 10, ww - 12, wh - 6, 26, ui.c(0x70000000));
        Glass.gradient(g, wx, wy, ww, wh, 16, ui.c(0x781E1F21), ui.c(0x8A0E0F10));
        Glass.gradient(g, wx, wy, ww, wh * 0.42f, 16, ui.c(0x1CFFFFFF), ui.c(0x00FFFFFF));
        Glass.outline(g, wx, wy, ww, wh, 16, ui.c(0x52FFFFFF), ui.c(0x12FFFFFF));
        ui.text("Cape library", wx + 14, wy + 12, UiContext.TEXT);
        ui.text("Only you see your cape", wx + 14 + font.width("Cape library") + 8, wy + 12, UiContext.TEXT_FAINT);
        drawClose(ui);
        drawTabs(ui, mouseX, mouseY);
        search.setX(Math.round(gx + gw - 132)); search.setY(Math.round(wy + 33)); search.setWidth(132);
        drawGrid(ui, mouseX, mouseY);
        drawPanel(ui, mouseX, mouseY);
        String bar = !message.isEmpty() ? message : tab == Tab.TRASH ? "Deleted capes stay here for 30 days · Restore brings them back"
                : "Click to select · double-click to wear · ★ to favourite · drop images here to add them";
        ui.text(ui.fit(bar, ww - 28), wx + 14, wy + wh - 16, message.isEmpty() ? UiContext.TEXT_FAINT : UiContext.TEXT_DIM);
        super.extractRenderState(g, mouseX, mouseY, a);
    }

    private void drawClose(UiContext ui) {
        float size = 18, x = wx + ww - size - 10, y = wy + 9;
        boolean over = ui.mouseX() >= x && ui.mouseX() < x + size && ui.mouseY() >= y && ui.mouseY() < y + size;
        Glass.rect(ui.g(), x, y, size, size, size / 2, ui.c(over ? 0x40FF6B6B : 0x1AFFFFFF));
        Glass.image(ui.g(), Glass.ICON_CLOSE, x + 4, y + 4, 10, 10, ui.c(over ? UiContext.TEXT : UiContext.TEXT_DIM));
    }

    private float tabX(int i) { return gx + i * 86; }

    private void drawTabs(UiContext ui, int mouseX, int mouseY) {
        String[] labels = {"All", "Favourites", "Trash (" + trashCount + ")"};
        for (int i = 0; i < 3; i++) {
            float x = tabX(i), y = wy + 33;
            boolean active = tab.ordinal() == i, over = mouseX >= x && mouseX < x + 80 && mouseY >= y && mouseY < y + 16;
            Glass.rect(ui.g(), x, y, 80, 16, 8, ui.c(active ? Glass.withAlpha(ACCENT, 0x55) : over ? 0x30FFFFFF : 0x1CFFFFFF));
            Glass.outline(ui.g(), x, y, 80, 16, 8, ui.c(active ? Glass.withAlpha(ACCENT, 0x90) : 0x22FFFFFF), ui.c(0x08FFFFFF));
            ui.centered(labels[i], x + 40, y + 4, active ? UiContext.TEXT : UiContext.TEXT_DIM);
        }
    }

    private int columns() { return Math.max(1, (int) ((gw + GAP) / (CARD_W + GAP))); }

    private void drawGrid(UiContext ui, int mouseX, int mouseY) {
        var g = ui.g();
        Glass.rect(g, gx, gy, gw, gh, 12, ui.c(0x22000000));
        if (visible.isEmpty()) {
            ui.centered(tab == Tab.TRASH ? "The trash is empty" : tab == Tab.FAVORITES ? "No favourites yet: star a cape"
                    : search.getValue().isBlank() ? "No capes yet: add an image" : "No capes match your search", gx + gw / 2, gy + gh / 2 - 4, UiContext.TEXT_DIM);
            contentHeight = 0;
            return;
        }
        int cols = columns();
        float startX = gx + (gw - (cols * (CARD_W + GAP) - GAP)) / 2;
        contentHeight = ((visible.size() + cols - 1) / cols) * (CARD_H + GAP) + GAP;
        scrollTarget = Math.clamp(scrollTarget, 0, Math.max(0, contentHeight - gh));
        g.enableScissor(Math.round(gx), Math.round(gy), Math.round(gx + gw), Math.round(gy + gh));
        String equipped = FellesVisualsClient.settings().capeEnabled ? FellesVisualsClient.settings().capeName : "";
        for (int i = 0; i < visible.size(); i++) {
            String name = visible.get(i);
            float x = startX + (i % cols) * (CARD_W + GAP), y = gy + GAP + (i / cols) * (CARD_H + GAP) - scroll;
            if (y + CARD_H < gy || y > gy + gh) continue;
            boolean over = mouseX >= x && mouseX < x + CARD_W && mouseY >= y && mouseY < y + CARD_H && mouseY >= gy && mouseY < gy + gh;
            boolean isSelected = name.equals(selected), isEquipped = tab != Tab.TRASH && name.equals(equipped);
            Glass.gradient(g, x, y, CARD_W, CARD_H, 9, ui.c(over ? 0x2AFFFFFF : 0x18FFFFFF), ui.c(0x0CFFFFFF));
            Glass.outline(g, x, y, CARD_W, CARD_H, 9, ui.c(isSelected ? Glass.withAlpha(ACCENT, 0xC0) : 0x24FFFFFF), ui.c(isSelected ? Glass.withAlpha(ACCENT, 0x50) : 0x08FFFFFF));
            thumbnail(ui, tab == Tab.TRASH ? library.trashedFile(name) : library.file(name), x + 9, y + 7, 40, 64);
            ui.centered(ui.fit(base(name), CARD_W - 6), x + CARD_W / 2, y + CARD_H - 22, UiContext.TEXT);
            ui.centered(isEquipped ? "Wearing" : tab == Tab.TRASH ? daysLeft(name) : "", x + CARD_W / 2, y + CARD_H - 12, isEquipped ? ACCENT | 0xFF000000 : UiContext.TEXT_FAINT);
            if (tab != Tab.TRASH) {
                boolean fav = library.isFavorite(name);
                boolean starOver = mouseX >= x + CARD_W - 15 && mouseX < x + CARD_W - 2 && mouseY >= y + 2 && mouseY < y + 15;
                if (fav || over) ui.text(fav ? "★" : "☆", x + CARD_W - 12, y + 4, fav ? 0xFFFFD45A : starOver ? UiContext.TEXT : UiContext.TEXT_FAINT);
            }
        }
        g.disableScissor();
    }

    private void thumbnail(UiContext ui, java.nio.file.Path file, float x, float y, float w, float h) {
        CapeThumbnails.Thumb thumb = CapeThumbnails.get(file);
        Glass.rect(ui.g(), x - 1, y - 1, w + 2, h + 2, 3, ui.c(0x40000000));
        if (thumb == null || thumb.texture() == null) {
            ui.centered(thumb == null ? "…" : "?", x + w / 2, y + h / 2 - 4, UiContext.TEXT_FAINT);
            return;
        }
        float s = Glass.scale();
        int X = Math.round(x * s), Y = Math.round(y * s), W = Math.round((x + w) * s) - X, H = Math.round((y + h) * s) - Y;
        ui.g().pose().pushMatrix();
        ui.g().pose().scale(1f / s, 1f / s);
        ui.g().blit(RenderPipelines.GUI_TEXTURED, thumb.texture(), X, Y, 0, 0, W, H, CapeThumbnails.WIDTH, CapeThumbnails.HEIGHT,
                CapeThumbnails.WIDTH, CapeThumbnails.HEIGHT, ui.c(0xFFFFFFFF));
        ui.g().pose().popMatrix();
    }

    private void drawPanel(UiContext ui, int mouseX, int mouseY) {
        var g = ui.g();
        float y = gy, w = PANEL_W, h = gh;
        Glass.gradient(g, px, y, w, h, 12, ui.c(0x16FFFFFF), ui.c(0x0EFFFFFF));
        Glass.outline(g, px, y, w, h, 12, ui.c(0x24FFFFFF), ui.c(0x0AFFFFFF));
        buttons.clear();
        actions.clear();
        boolean exists = selected != null && visible.contains(selected);
        if (exists) {
            java.nio.file.Path file = tab == Tab.TRASH ? library.trashedFile(selected) : library.file(selected);
            thumbnail(ui, file, px + (w - 70) / 2, y + 10, 70, 112);
            CapeThumbnails.Thumb thumb = CapeThumbnails.get(file);
            ui.centered(ui.fit(base(selected), w - 16), px + w / 2, y + 130, UiContext.TEXT);
            ui.centered(thumb == null ? "" : thumb.label(), px + w / 2, y + 141, UiContext.TEXT_FAINT);
        } else {
            ui.centered("Select a cape", px + w / 2, y + 60, UiContext.TEXT_DIM);
        }
        float by = y + 156;
        renameBox.visible = renaming && exists && tab != Tab.TRASH;
        if (renameBox.visible) {
            renameBox.setX(Math.round(px + 10)); renameBox.setY(Math.round(by)); renameBox.setWidth(Math.round(w - 20));
            by += 20;
            button(ui, "Save name", true, by, this::applyRename); by += 20;
            button(ui, "Cancel", false, by, () -> renaming = false); by += 20;
        } else if (exists && tab != Tab.TRASH) {
            String equipped = FellesVisualsClient.settings().capeEnabled ? FellesVisualsClient.settings().capeName : "";
            boolean wearing = selected.equals(equipped);
            button(ui, wearing ? "Take off" : "Wear", true, by, () -> wear(wearing ? null : selected)); by += 20;
            button(ui, library.isFavorite(selected) ? "Unfavourite" : "Favourite", false, by, () -> library.setFavorite(selected, !library.isFavorite(selected))); by += 20;
            button(ui, "Rename", false, by, () -> { renaming = true; renameBox.setValue(base(selected)); setFocused(renameBox); }); by += 20;
            button(ui, "Delete", false, by, this::deleteSelected); by += 20;
        } else if (exists) {
            button(ui, "Restore", true, by, this::restoreSelected); by += 20;
            button(ui, "Delete forever", false, by, () -> { library.purge(selected); message = "Deleted " + base(selected) + " for good"; selected = null; }); by += 20;
        }
        float bottom = y + h - 26;
        if (tab == Tab.TRASH) {
            if (!library.trashed().isEmpty()) button(ui, "Empty trash", false, bottom, () -> { library.emptyTrash(); selected = null; message = "Trash emptied"; });
        } else {
            button(ui, "Add image…", true, bottom - 20, CapeManager::pickFile);
            button(ui, "Open folder", false, bottom, CapeManager::openFolder);
        }
    }

    private void button(UiContext ui, String label, boolean primary, float y, Runnable action) {
        // Cached by label so hover animations carry across frames; actions are run by the screen.
        ButtonControl control = buttonCache.computeIfAbsent(label + primary, k -> new ButtonControl(label, primary, () -> {}));
        control.at(px + 10, y, PANEL_W - 20, 18).render(ui);
        buttons.add(control);
        actions.add(action);
    }

    private void wear(String name) {
        var s = FellesVisualsClient.settings();
        if (name == null) { s.capeEnabled = false; message = "Cape taken off"; return; }
        s.capeName = name;
        s.wearOnBack(CosmeticCategory.CAPE);
        message = "Wearing " + base(name);
    }

    private void applyRename() {
        String old = selected;
        String result = library.rename(old, renameBox.getValue());
        if (result.startsWith("!")) { message = result.substring(1); return; }
        CapeThumbnails.forget(library.file(old));
        var s = FellesVisualsClient.settings();
        if (s.capeName.equals(old)) s.capeName = result;
        selected = result;
        renaming = false;
        message = "Renamed to " + base(result);
    }

    private void deleteSelected() {
        String name = selected;
        var s = FellesVisualsClient.settings();
        if (s.capeName.equals(name)) { s.capeName = ""; s.capeEnabled = false; }
        CapeThumbnails.forget(library.file(name));
        if (library.delete(name)) message = "Moved " + base(name) + " to the trash · restore it from the Trash tab";
        selected = null;
    }

    private void restoreSelected() {
        String name = selected;
        CapeThumbnails.forget(library.trashedFile(name));
        String restored = library.restore(name);
        message = restored == null ? "Could not restore " + base(name) : "Restored " + base(restored);
        selected = restored;
        tab = Tab.ALL;
    }

    private String daysLeft(String name) {
        long left = CapeLibrary.TRASH_DAYS - Duration.ofMillis(System.currentTimeMillis() - library.deletedAt(name)).toDays();
        return Math.max(0, left) + " days left";
    }

    private static String base(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    // ------------------------------------------------------------------ input

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        float size = 18, closeX = wx + ww - size - 10, closeY = wy + 9;
        if (mx >= closeX && mx < closeX + size && my >= closeY && my < closeY + size) { onClose(); return true; }
        for (int i = 0; i < 3; i++) {
            float x = tabX(i), y = wy + 33;
            if (mx >= x && mx < x + 80 && my >= y && my < y + 16) { tab = Tab.values()[i]; selected = null; renaming = false; scrollTarget = 0; message = ""; return true; }
        }
        for (int i = 0; i < buttons.size(); i++)
            if (buttons.get(i).contains(mx, my)) { message = ""; actions.get(i).run(); refreshedAt = 0; return true; }
        if (mx >= gx && mx < gx + gw && my >= gy && my < gy + gh) {
            int cols = columns();
            float startX = gx + (gw - (cols * (CARD_W + GAP) - GAP)) / 2;
            for (int i = 0; i < visible.size(); i++) {
                float x = startX + (i % cols) * (CARD_W + GAP), y = gy + GAP + (i / cols) * (CARD_H + GAP) - scroll;
                if (mx < x || mx >= x + CARD_W || my < y || my >= y + CARD_H) continue;
                String name = visible.get(i);
                if (tab != Tab.TRASH && mx >= x + CARD_W - 15 && my < y + 15) { library.setFavorite(name, !library.isFavorite(name)); refreshedAt = 0; return true; }
                long now = System.currentTimeMillis();
                if (tab != Tab.TRASH && name.equals(lastClicked) && now - lastClickMs < 350) wear(name);
                lastClicked = name; lastClickMs = now;
                selected = name;
                renaming = false;
                message = "";
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (x >= gx && x < gx + gw && y >= gy && y < gy + gh) {
            scrollTarget = Math.clamp(scrollTarget - (float) scrollY * 40, 0, Math.max(0, contentHeight - gh));
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (renaming && renameBox.isFocused() && (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER)) {
            applyRename();
            refreshedAt = 0;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public void onFilesDrop(List<java.nio.file.Path> files) {
        for (java.nio.file.Path file : files) message = CapeManager.importFile(file).isEmpty() ? "Added " + file.getFileName() : CapeManager.lastError();
        tab = Tab.ALL;
        refreshedAt = 0;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
}
