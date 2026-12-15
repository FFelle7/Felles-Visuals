package dev.felle.visuals.ui.lab;

import com.mojang.blaze3d.platform.InputConstants;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.HubLook;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The frame every lab shares: a glass window with a live stage on the left (drag to turn it, scroll to zoom,
 * right-drag for the lab's own gesture), cards of controls on the right, chips under the stage, a hint line,
 * undo and redo of every edit, and keyboard shortcuts. A lab supplies its rows, draws its stage and hands out
 * snapshots of its state; snapshots must be values (records) so "did this click change anything" is equals().
 */
public abstract class LabShell<S> extends Screen {
    /** A labelled control; a null label lets the control span the card (galleries, wide buttons). */
    public record Row(String label, String hint, GlassControl control, BooleanSupplier visible) {
        public Row(String label, String hint, GlassControl control) { this(label, hint, control, () -> true); }
    }
    public record Header(String title) {}
    /** A pill under the stage; an undoable chip's action is one undo step. */
    public record Chip(Supplier<String> label, float width, String hint, Runnable action, boolean undoable) {
        public Chip(Supplier<String> label, float width, String hint, Runnable action) { this(label, width, hint, action, true); }
    }
    /** Where the stage is this frame, in GUI units. */
    public record Stage(float x, float y, float w, float h) {
        public boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private static final int ROW = 22, UNDO_LIMIT = 100;
    /** Where the stage's floor line sits, as a fraction of its height from the top. */
    protected static final float FLOOR = 0.78f;
    private static final float CHIP_H = 16;
    protected final Screen parent;
    protected int accent;
    private final int moduleAccent;
    private final String subtitle;
    private final List<Object> layout = new ArrayList<>();
    private final Deque<S> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private S editStart;
    private boolean layoutDirty = true;

    /** The stage camera: degrees round and over the subject, and a zoom factor; drawn values chase the targets. */
    protected float yaw = 25f, pitch = 8f, zoom = 1f;
    private float yawTarget = 25f, pitchTarget = 8f, zoomTarget = 1f;
    protected boolean spin;
    private float open, scroll, scrollTarget, contentHeight;
    private long lastFrame;
    private GlassControl dragging;
    private int stageButton = -1;
    private double lastX, lastY;
    private String hint = "", message = "";
    private long messageAt;
    // Layout, recomputed every frame.
    private float wx, wy, ww, wh, ex, ew, viewTop, viewBottom;
    private Stage stage = new Stage(0, 0, 1, 1);

    protected LabShell(Screen parent, String title, String subtitle, int accent) {
        super(Component.literal(title));
        this.parent = parent;
        this.subtitle = subtitle;
        this.accent = accent;
        this.moduleAccent = accent;
    }

    // ------------------------------------------------------------------ what a lab provides

    /** Adds {@link Header}s and {@link Row}s; called again after {@link #rebuild()}. */
    protected abstract void buildLayout(List<Object> layout);

    /** Draws the live preview inside {@code stage}; the frame and background are already drawn. */
    protected abstract void drawStage(UiContext ui, Stage stage, float dt);

    protected abstract S snapshot();

    protected abstract void restore(S state);

    /** Saves the lab's settings; called when the lab closes. */
    protected abstract void save();

    protected List<Chip> chips() { return List.of(); }

    /** What the hint line says when nothing is hovered. */
    protected String idleHint() { return "Drag to turn · scroll to zoom · Ctrl+Z undo · Esc to close"; }

    /** The right mouse button was pressed on the stage; return true to receive {@link #stageDragged}. */
    protected boolean stagePressed(double mx, double my) { return false; }

    /** A right-drag on the stage moved by (dx, dy) GUI units. */
    protected void stageDragged(double dx, double dy, boolean shift) {}

    protected String breadcrumb() { return ""; }

    protected float stageFraction() { return 0.5f; }

    /** Labs that stand something on the stage get a floor line at {@link #FLOOR} of its height. */
    protected boolean showFloor() { return true; }

    /** Labs whose stage has nothing to turn hide the turntable chip. */
    protected boolean showSpin() { return true; }

    // ------------------------------------------------------------------ helpers for labs

    /** Rebuilds the rows before the next frame, e.g. when a choice shows or hides a whole card. */
    protected void rebuild() { layoutDirty = true; }

    protected void message(String text) {
        message = text == null ? "" : text;
        messageAt = System.nanoTime();
    }

    /** Runs an edit as one undo step. */
    protected void edit(Runnable change) {
        S before = snapshot();
        change.run();
        commit(before);
    }

    protected void resetView() {
        yawTarget = 25f;
        pitchTarget = 8f;
        zoomTarget = 1f;
    }

    protected void setViewTarget(float yawDegrees, float pitchDegrees, float zoomFactor) {
        yawTarget = yawDegrees;
        pitchTarget = pitchDegrees;
        zoomTarget = zoomFactor;
    }

    /** The stage's place this frame. */
    protected Stage stage() { return stage; }

    /** Drops undo and redo, e.g. after deleting something an undo could not bring back. */
    protected void clearHistory() {
        undo.clear();
        redo.clear();
        editStart = null;
    }

    public boolean canUndo() { return !undo.isEmpty(); }

    public boolean canRedo() { return !redo.isEmpty(); }

    public void undo() { step(undo, redo, "Undone"); }

    public void redo() { step(redo, undo, "Redone"); }

    private void step(Deque<S> from, Deque<S> to, String done) {
        if (from.isEmpty()) return;
        to.push(snapshot());
        restore(from.pop());
        rebuild();
        message(done);
    }

    private void commit(S before) {
        if (before == null || Objects.equals(before, snapshot())) return;
        undo.push(before);
        while (undo.size() > UNDO_LIMIT) undo.removeLast();
        redo.clear();
    }

    // ------------------------------------------------------------------ frame

    private void layoutWindow() {
        ww = Math.min(width - 16, Math.round(HubLook.BASE_WIDTH * HubLook.get().windowScale) - 20);
        wh = Math.min(height - 16, Math.round(HubLook.BASE_HEIGHT * HubLook.get().windowScale) - 20);
        wx = (width - ww) / 2f;
        wy = (height - wh) / 2f + (1 - open) * 10;
        float sx = wx + 12, sy = wy + 40, sw = ww * stageFraction() - 12, sh = wh - 40 - 48;
        // Reserve room for the entire palette, including the Copy/Paste buttons.
        sw = Math.min(sw, Math.max(50, ww - 38 - 188));
        stage = new Stage(sx, sy, sw, sh);
        ex = sx + sw + 14;
        ew = wx + ww - 12 - ex;
        viewTop = wy + 40;
        viewBottom = wy + wh - 24;
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        if (minecraft.level == null) { super.extractBackground(g, mouseX, mouseY, a); return; }
        if (HubLook.get().blur) extractBlurredBackground(g);
        g.fillGradient(0, 0, width, height, Glass.fade(0x30080808, open), Glass.fade(0x5C050505, open));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        accent = HubLook.get().accent(moduleAccent);
        open = HubLook.get().openingFade ? Glass.approach(open, 1f, dt, 9f) : 1f;
        scroll = Glass.approach(scroll, scrollTarget, dt, 18f);
        if (spin && stageButton < 0) yawTarget += dt * 24f;
        yaw = Glass.approach(yaw, yawTarget, dt, 14f);
        pitch = Glass.approach(pitch, pitchTarget, dt, 14f);
        zoom = Glass.approach(zoom, zoomTarget, dt, 12f);
        if (layoutDirty) relayout();
        layoutWindow();
        UiContext ui = new UiContext(g, font, mouseX, mouseY, dt, HubLook.get().accent(accent), open, true);
        hint = "";
        HubLook.get().drawWindow(ui, wx, wy, ww, wh);
        Glass.glow(g, wx + 30, wy + 10, 120, 10, 60, ui.c(Glass.withAlpha(accent, 26)));
        String name = title.getString();
        String path = breadcrumb();
        float left = wx + 14;
        if (!path.isEmpty()) {
            String prefix = ui.fit(path, Math.max(0, ww - font.width(name) - 56));
            ui.text(prefix, left, wy + 12, UiContext.TEXT_DIM);
            left += font.width(prefix) + 7;
        }
        ui.text(ui.fit(name, wx + ww - 34 - left), left, wy + 12, UiContext.TEXT);
        float subtitleX = left + font.width(name) + 12;
        if (wx + ww - subtitleX >= 85)
            ui.text(ui.fit(subtitle, wx + ww - subtitleX - 40), subtitleX, wy + 12, UiContext.TEXT_FAINT);
        Glass.rect(g, wx + 12, wy + 33, ww - 24, 1f / Glass.scale(), 0, ui.c(0x24FFFFFF));
        drawClose(ui);
        drawStageFrame(ui, dt);
        drawChips(ui);
        drawEditor(ui, mouseX, mouseY);
        if (getFocused() instanceof net.minecraft.client.gui.components.EditBox box && !box.visible) setFocused(null);
        if (!message.isEmpty() && now - messageAt > 5_000_000_000L) message = "";
        String bar = !hint.isEmpty() ? hint : !message.isEmpty() ? message : idleHint();
        ui.text(ui.fit(bar, ww - 28), wx + 14, wy + wh - 16, hint.isEmpty() && message.isEmpty() ? UiContext.TEXT_FAINT : UiContext.TEXT_DIM);
        super.extractRenderState(g, mouseX, mouseY, a);
    }

    @Override protected void init() { relayout(); }

    /** Rebuilds the rows and registers their text fields, the only vanilla widgets a lab has. */
    private void relayout() {
        setFocused(null);
        clearWidgets();
        layout.clear();
        buildLayout(layout);
        for (Object item : layout) if (item instanceof Row row && row.control() instanceof TextFieldControl field) addRenderableWidget(field.box());
        layoutDirty = false;
    }

    private void drawClose(UiContext ui) {
        float size = 18, x = wx + ww - size - 10, y = wy + 9;
        boolean over = ui.mouseX() >= x && ui.mouseX() < x + size && ui.mouseY() >= y && ui.mouseY() < y + size;
        Glass.rect(ui.g(), x, y, size, size, size / 2, ui.c(over ? 0x40FF6B6B : 0x1AFFFFFF));
        Glass.image(ui.g(), Glass.ICON_CLOSE, x + 4, y + 4, 10, 10, ui.c(over ? UiContext.TEXT : UiContext.TEXT_DIM));
    }

    private void drawStageFrame(UiContext ui, float dt) {
        GuiGraphicsExtractor g = ui.g();
        Stage s = stage;
        Glass.gradient(g, s.x, s.y, s.w, s.h, 12, ui.c(0x30000000), ui.c(0x58000000));
        if (showFloor()) {
            // A soft pool of the lab's colour on the floor, and a faint horizon.
            Glass.glow(g, s.x + s.w * 0.2f, s.y + s.h * FLOOR - 6, s.w * 0.6f, 12, 22, ui.c(Glass.withAlpha(accent, 34)));
            Glass.rect(g, s.x + 14, s.y + s.h * FLOOR, s.w - 28, 1f / Glass.scale(), 0, ui.c(0x10FFFFFF));
        }
        g.enableScissor(Math.round(s.x), Math.round(s.y), Math.round(s.x + s.w), Math.round(s.y + s.h));
        drawStage(ui, s, dt);
        g.disableScissor();
        Glass.outline(g, s.x, s.y, s.w, s.h, 12, ui.c(0x24FFFFFF), ui.c(0x08FFFFFF));
        if (s.contains(ui.mouseX(), ui.mouseY()) && hint.isEmpty()) hint = idleHint();
    }

    private void drawChips(UiContext ui) {
        float x = stage.x, y = stage.y + stage.h + 6;
        for (Chip chip : allChips()) {
            float w = chip.width;
            if (x + w > stage.x + stage.w) break;
            boolean over = ui.mouseX() >= x && ui.mouseX() < x + w && ui.mouseY() >= y && ui.mouseY() < y + CHIP_H;
            Glass.rect(ui.g(), x, y, w, CHIP_H, CHIP_H / 2, ui.c(over ? 0x34FFFFFF : 0x22FFFFFF));
            Glass.outline(ui.g(), x, y, w, CHIP_H, CHIP_H / 2, ui.c(0x26FFFFFF), ui.c(0x0AFFFFFF));
            ui.centered(ui.fit(chip.label.get(), w - 8), x + w / 2, y + 4, UiContext.TEXT);
            if (over) hint = chip.hint;
            x += w + 6;
        }
    }

    private List<Chip> allChips() {
        List<Chip> all = new ArrayList<>(chips());
        if (showSpin()) all.add(new Chip(() -> spin ? "Spin: on" : "Spin: off", 60, "Turn the stage slowly by itself (Space).", () -> spin = !spin, false));
        all.add(new Chip(() -> "Undo", 40, "Undo the last change (Ctrl+Z).", this::undo, false));
        all.add(new Chip(() -> "Redo", 40, "Redo it (Ctrl+Y).", this::redo, false));
        return all;
    }

    private void drawEditor(UiContext base, int mouseX, int mouseY) {
        GuiGraphicsExtractor g = base.g();
        // Text fields show only where their row is drawn and fully inside the scrolled cards.
        for (Object item : layout) if (item instanceof Row row && row.control() instanceof TextFieldControl field) field.box().visible = false;
        boolean inView = mouseY >= viewTop && mouseY < viewBottom;
        UiContext ui = new UiContext(g, font, mouseX, mouseY, base.dt(), accent, open, inView);
        g.enableScissor(Math.round(ex - 4), Math.round(viewTop), Math.round(ex + ew + 4), Math.round(viewBottom));
        float y = viewTop - scroll, start = y;
        List<Row> card = new ArrayList<>();
        String cardTitle = null;
        for (int i = 0; i <= layout.size(); i++) {
            Object item = i < layout.size() ? layout.get(i) : null;
            if (item instanceof Row row) { if (row.visible().getAsBoolean()) card.add(row); continue; }
            if (cardTitle != null && !card.isEmpty()) y = drawCard(ui, cardTitle, card, y, mouseX, mouseY, inView);
            card.clear();
            if (item instanceof Header header) cardTitle = header.title();
        }
        contentHeight = y - start;
        g.disableScissor();
        float max = Math.max(0, contentHeight - (viewBottom - viewTop));
        scrollTarget = Math.clamp(scrollTarget, 0, max);
        scroll = Math.clamp(scroll, 0, max);
    }

    private boolean stacked(Row row) {
        return row.label() != null && ew < 275 && row.control().preferredWidth(font) > ew * 0.62f;
    }

    private float rowHeight(Row row) {
        return Math.max(ROW, row.control().preferredHeight() + 8) + (stacked(row) ? 13 : 0);
    }

    private float drawCard(UiContext ui, String title, List<Row> rows, float y, int mouseX, int mouseY, boolean inView) {
        ui.text(ui.fit(title.toUpperCase(Locale.ROOT), ew - 8), ex + 4, y, UiContext.TEXT_FAINT);
        y += 11;
        float cardH = 4;
        for (Row row : rows) cardH += rowHeight(row);
        Glass.gradient(ui.g(), ex, y, ew, cardH, 10, ui.c(0x16FFFFFF), ui.c(0x0EFFFFFF));
        Glass.outline(ui.g(), ex, y, ew, cardH, 10, ui.c(0x24FFFFFF), ui.c(0x0AFFFFFF));
        float ry = y + 2;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            float rh = rowHeight(row);
            boolean over = inView && mouseX >= ex && mouseX < ex + ew && mouseY >= ry && mouseY < ry + rh;
            if (over) { Glass.rect(ui.g(), ex + 3, ry + 1, ew - 6, rh - 2, 8, ui.c(0x0FFFFFFF)); hint = row.hint(); }
            if (i > 0) Glass.rect(ui.g(), ex + 12, ry, ew - 24, 1f / Glass.scale(), 0, ui.c(0x14FFFFFF));
            GlassControl control = row.control();
            if (row.label() == null) {
                control.at(ex + 8, ry + 4, ew - 16, rh - 8).render(ui);
            } else if (stacked(row)) {
                ui.text(ui.fit(row.label(), ew - 16), ex + 8, ry + 4, UiContext.TEXT);
                control.at(ex + 8, ry + 13, ew - 16, rh - 13).render(ui);
            } else {
                float cw = Math.min(control.preferredWidth(font), ew * 0.62f);
                ui.text(ui.fit(row.label(), ew - cw - 30), ex + 12, ry + (rh - 8) / 2f, UiContext.TEXT);
                control.at(ex + ew - 10 - cw, ry, cw, rh).render(ui);
            }
            if (control instanceof TextFieldControl field) field.box().visible = ry >= viewTop && ry + rh <= viewBottom;
            ry += rh;
        }
        return y + cardH + 12;
    }

    // ------------------------------------------------------------------ input

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        if (dragging != null || stageButton >= 0) {
            if (button != dragButton()) return false;
            finishDrag(); // Recover if the previous release was outside the window.
        }
        if (getFocused() instanceof net.minecraft.client.gui.components.EditBox box && !box.isMouseOver(mx, my))
            setFocused(null);
        if (stage.contains(mx, my) && (button == InputConstants.MOUSE_BUTTON_LEFT || button == InputConstants.MOUSE_BUTTON_RIGHT)) {
            if (doubleClick && button == InputConstants.MOUSE_BUTTON_LEFT) { resetView(); return true; }
            if (button == InputConstants.MOUSE_BUTTON_RIGHT && !stagePressed(mx, my)) return true;
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) editStart = snapshot();
            stageButton = button;
            lastX = mx;
            lastY = my;
            return true;
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        float size = 18, closeX = wx + ww - size - 10, closeY = wy + 9;
        if (mx >= closeX && mx < closeX + size && my >= closeY && my < closeY + size) { onClose(); return true; }
        float cx = stage.x, cy = stage.y + stage.h + 6;
        if (my >= cy && my < cy + CHIP_H) {
            for (Chip chip : allChips()) {
                if (cx + chip.width > stage.x + stage.w) break;
                if (mx >= cx && mx < cx + chip.width) {
                    if (chip.undoable) edit(chip.action); else chip.action.run();
                    return true;
                }
                cx += chip.width + 6;
            }
        }
        if (!layoutDirty && mx >= ex && mx < ex + ew && my >= viewTop && my < viewBottom) {
            for (Object item : layout) {
                if (!(item instanceof Row row) || !row.visible().getAsBoolean()) continue;
                GlassControl control = row.control();
                if (!control.contains(mx, my)) continue;
                S before = snapshot();
                if (control.mouseClicked(mx, my)) {
                    dragging = control;
                    editStart = before;
                    message = "";
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (event.button() != dragButton()) return false;
        if (stageButton >= 0) {
            double mx = event.x(), my = event.y();
            double ddx = mx - lastX, ddy = my - lastY;
            lastX = mx;
            lastY = my;
            if (stageButton == InputConstants.MOUSE_BUTTON_LEFT) {
                yawTarget += (float) ddx * 1.1f;
                pitchTarget = Math.clamp(pitchTarget + (float) ddy * 0.6f, -70f, 80f);
            } else {
                stageDragged(ddx, ddy, event.hasShiftDown());
            }
            return true;
        }
        if (dragging != null) { dragging.mouseDragged(event.x(), event.y()); return true; }
        return super.mouseDragged(event, dx, dy);
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        return (event.button() == dragButton() && finishDrag()) || super.mouseReleased(event);
    }

    private int dragButton() {
        return stageButton >= 0 ? stageButton : InputConstants.MOUSE_BUTTON_LEFT;
    }

    private boolean finishDrag() {
        if (dragging == null && stageButton < 0) return false;
        if (dragging != null) dragging.mouseReleased();
        if (dragging != null || stageButton == InputConstants.MOUSE_BUTTON_RIGHT) commit(editStart);
        dragging = null;
        stageButton = -1;
        editStart = null;
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (dragging != null || stageButton >= 0) return true;
        if (stage.contains(x, y)) {
            zoomTarget = Math.clamp(zoomTarget * (float) Math.pow(1.15, scrollY), 0.5f, 4f);
            return true;
        }
        if (x >= ex && x < ex + ew && y >= viewTop && y < viewBottom) {
            scrollTarget = Math.clamp(scrollTarget - (float) scrollY * 30, 0, Math.max(0, contentHeight - (viewBottom - viewTop)));
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        // While typing, keys belong to the text field (Esc still closes).
        if (getFocused() instanceof net.minecraft.client.gui.components.EditBox box && box.isFocused()
            && event.key() != InputConstants.KEY_ESCAPE) return super.keyPressed(event);
        boolean ctrl = event.hasControlDown();
        int key = event.key();
        if (ctrl && (key == InputConstants.KEY_Z || key == InputConstants.KEY_Y)) finishDrag();
        if (ctrl && key == InputConstants.KEY_Z) { if (event.hasShiftDown()) redo(); else undo(); return true; }
        if (ctrl && key == InputConstants.KEY_Y) { redo(); return true; }
        if (!ctrl && key == InputConstants.KEY_R) { resetView(); message("View reset"); return true; }
        if (!ctrl && key == InputConstants.KEY_SPACE && showSpin()) { spin = !spin; return true; }
        return super.keyPressed(event);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void removed() {
        finishDrag();
        save();
    }

    @Override public void onClose() {
        save();
        minecraft.gui.setScreen(parent);
    }
}
