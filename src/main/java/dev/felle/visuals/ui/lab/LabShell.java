package dev.felle.visuals.ui.lab;

import com.mojang.blaze3d.platform.InputConstants;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.TextLines;
import dev.felle.visuals.ui.HintBar;
import dev.felle.visuals.ui.HubLook;
import dev.felle.visuals.ui.Motion;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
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
    private int warm;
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
        wy = (height - wh) / 2f;
        float sx = wx + 12, sy = wy + 40, sw = ww * stageFraction() - 12, sh = wh - 40 - 48;
        // Reserve room for the entire palette, including the Copy/Paste buttons.
        sw = Math.min(sw, Math.max(50, ww - 38 - 188));
        sh -= placeChips(sx, sw) * (CHIP_H + 4);
        stage = new Stage(sx, sy, sw, sh);
        ex = sx + sw + 14;
        ew = wx + ww - 12 - ex;
        viewTop = wy + 40;
        viewBottom = wy + wh - 24;
    }

    @Override public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        if (minecraft.level == null) { super.extractBackground(g, mouseX, mouseY, a); return; }
        Motion.backdrop(open);
        if (HubLook.get().blur) extractBlurredBackground(g);
        g.fillGradient(0, 0, width, height, Glass.fade(0x30080808, open), Glass.fade(0x5C050505, open));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        accent = HubLook.get().accent(moduleAccent);
        // The first frames build the rows; count them as short ones so the opening is seen.
        if (warm < 2) {
            warm++;
            dt = Math.min(dt, .034f);
        }
        open = Motion.opening(open, dt);
        scroll = Glass.approach(scroll, scrollTarget, dt, 18f);
        if (spin && stageButton < 0) yawTarget += dt * 24f;
        yaw = Glass.approach(yaw, yawTarget, dt, 14f);
        pitch = Glass.approach(pitch, pitchTarget, dt, 14f);
        zoom = Glass.approach(zoom, zoomTarget, dt, 12f);
        if (layoutDirty) relayout();
        layoutWindow();
        Motion.push(g, width / 2f, height / 2f, open);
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
        String about = TextLines.parts(font, subtitle, wx + ww - subtitleX - 34);
        if (font.width(about) <= wx + ww - subtitleX - 34) ui.text(about, subtitleX, wy + 12, UiContext.TEXT_DIM);
        Glass.rect(g, wx + 12, wy + 33, ww - 24, 1f / Glass.scale(), 0, ui.c(0x24FFFFFF));
        drawClose(ui);
        drawStageFrame(ui, dt);
        drawChips(ui);
        drawEditor(ui, mouseX, mouseY);
        if (getFocused() instanceof net.minecraft.client.gui.components.EditBox box && !box.visible) setFocused(null);
        if (!message.isEmpty() && now - messageAt > 5_000_000_000L) message = "";
        String bar = !hint.isEmpty() ? hint : !message.isEmpty() ? message : TextLines.parts(font, idleHint(), ww - 30);
        HintBar.draw(ui, bar, wx + 14, wy + wh - 16, ww - 28);
        super.extractRenderState(g, mouseX, mouseY, a);
        g.pose().popMatrix();
    }

    @Override protected void init() { relayout(); }

    /** Rebuilds the rows and registers their text fields, the only vanilla widgets a lab has. */
    private void relayout() {
        setFocused(null);
        clearWidgets();
        layout.clear();
        rowFits.clear();
        shownChips = null;
        buildLayout(layout);
        for (Object item : layout) if (item instanceof Row row && row.control() instanceof TextFieldControl field) addRenderableWidget(field.box());
        layoutDirty = false;
    }

    private float closeGlow;

    private void drawClose(UiContext ui) {
        float size = 18, x = wx + ww - size - 10, y = wy + 9;
        boolean over = ui.mouseX() >= x && ui.mouseX() < x + size && ui.mouseY() >= y && ui.mouseY() < y + size;
        closeGlow = Motion.settle(closeGlow, over ? 1 : 0, ui.dt(), Motion.HOVER);
        Glass.rect(ui.g(), x, y, size, size, 5, ui.c(Glass.lerp(0x18FFFFFF, 0x66FF6B7A, closeGlow)));
        Glass.outline(ui.g(), x, y, size, size, 5, ui.c(Glass.lerp(0x34FFFFFF, 0xB0FF9AA4, closeGlow)), ui.c(0x14FFFFFF));
        Glass.image(ui.g(), Glass.ICON_CLOSE, x + 4, y + 4, 10, 10, ui.c(over ? UiContext.TEXT : UiContext.TEXT_DIM));
    }

    private void drawStageFrame(UiContext ui, float dt) {
        GuiGraphicsExtractor g = ui.g();
        Stage s = stage;
        Glass.gradient(g, s.x, s.y, s.w, s.h, UiContext.CARD_RADIUS, ui.c(0x30000000), ui.c(0x58000000));
        if (showFloor()) {
            // A soft pool of the lab's colour on the floor, and a faint horizon.
            Glass.glow(g, s.x + s.w * 0.2f, s.y + s.h * FLOOR - 6, s.w * 0.6f, 12, 22, ui.c(Glass.withAlpha(accent, 34)));
            Glass.rect(g, s.x + 14, s.y + s.h * FLOOR, s.w - 28, 1f / Glass.scale(), 0, ui.c(0x10FFFFFF));
        }
        g.enableScissor(Math.round(s.x), Math.round(s.y), Math.round(s.x + s.w), Math.round(s.y + s.h));
        drawStage(ui, s, dt);
        g.disableScissor();
        Glass.outline(g, s.x, s.y, s.w, s.h, UiContext.CARD_RADIUS, ui.c(0x24FFFFFF), ui.c(0x08FFFFFF));
        if (s.contains(ui.mouseX(), ui.mouseY()) && hint.isEmpty()) hint = TextLines.parts(font, idleHint(), ww - 30);
    }

    private List<Chip> shownChips;
    private float[] chipX = {}, chipY = {}, chipW = {}, chipGlow = {};

    /** Wraps the chips under the stage onto as many rows as they need; returns how many were added. */
    private int placeChips(float left, float width) {
        if (shownChips == null) {
            shownChips = allChips();
            chipX = new float[shownChips.size()];
            chipY = new float[shownChips.size()];
            chipW = new float[shownChips.size()];
            chipGlow = new float[shownChips.size()];
        }
        float x = 0;
        int row = 0;
        for (int i = 0; i < shownChips.size(); i++) {
            Chip chip = shownChips.get(i);
            float w = Math.min(width, Math.max(chip.width, font.width(chip.label.get()) + 10));
            if (x > 0 && x + w > width) { x = 0; row++; }
            chipX[i] = left + x;
            chipY[i] = row * (CHIP_H + 4);
            chipW[i] = w;
            x += w + 6;
        }
        return row;
    }

    private boolean overChip(int i, double mx, double my) {
        float y = stage.y + stage.h + 6 + chipY[i];
        return mx >= chipX[i] && mx < chipX[i] + chipW[i] && my >= y && my < y + CHIP_H;
    }

    private void drawChips(UiContext ui) {
        for (int i = 0; i < shownChips.size(); i++) {
            Chip chip = shownChips.get(i);
            float x = chipX[i], y = stage.y + stage.h + 6 + chipY[i], w = chipW[i];
            boolean over = overChip(i, ui.mouseX(), ui.mouseY());
            chipGlow[i] = Motion.settle(chipGlow[i], over ? 1 : 0, ui.dt(), Motion.HOVER);
            int lit = HubLook.get().accent(UiContext.BRAND) | 0xFF000000;
            Glass.rect(ui.g(), x, y, w, CHIP_H, 5, ui.c(Glass.lerp(0x1CFFFFFF, Glass.withAlpha(lit, 0x48), chipGlow[i])));
            Glass.outline(ui.g(), x, y, w, CHIP_H, 5, ui.c(Glass.lerp(0x34FFFFFF, Glass.withAlpha(lit, 0xC0), chipGlow[i])), ui.c(0x10FFFFFF));
            ui.centered(ui.fit(chip.label.get(), w - 4), x + w / 2, y + 4, UiContext.TEXT);
            if (over) hint = chip.hint;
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

    /** Whether a label and its control share a line; worked out once per width, font and control size. */
    private static final class Fit {
        float width = -1, preferred, label, control;
        int font;
        boolean stacked;
    }

    private final java.util.Map<Row, Fit> rowFits = new java.util.IdentityHashMap<>();

    private Fit fit(Row row) {
        Fit fit = rowFits.computeIfAbsent(row, key -> new Fit());
        int revision = TextLines.revision(font);
        float preferred = row.control().preferredWidth(font);
        if (fit.width == ew && fit.font == revision && fit.preferred == preferred) return fit;
        fit.width = ew;
        fit.preferred = preferred;
        fit.label = font.width(row.label());
        fit.font = revision;
        float least = Math.min(preferred, row.control().minimumWidth(font)), space = ew - 30 - fit.label;
        fit.stacked = space < least;
        fit.control = Math.clamp(space, least, Math.max(least, preferred));
        return fit;
    }

    private boolean stacked(Row row) {
        return row.label() != null && fit(row).stacked;
    }

    private float rowHeight(Row row) {
        return Math.max(ROW, row.control().preferredHeight() + 8) + (stacked(row) ? 13 : 0);
    }

    /** The row under the pointer, and how far its highlight has come up. */
    private Row hoverRow;
    private float hoverGlow;

    private float drawCard(UiContext ui, String title, List<Row> rows, float y, int mouseX, int mouseY, boolean inView) {
        ui.text(ui.fit(title, ew - 8), ex + 4, y, UiContext.TEXT_DIM);
        y += 11;
        float cardH = 4;
        for (Row row : rows) cardH += rowHeight(row);
        ui.card(ex, y, ew, cardH);
        float ry = y + 2;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            float rh = rowHeight(row);
            boolean over = inView && mouseX >= ex && mouseX < ex + ew && mouseY >= ry && mouseY < ry + rh;
            if (over || row == keyRow) {
                if (over && row != hoverRow) {
                    hoverRow = row;
                    hoverGlow = 0;
                }
                if (row == hoverRow) hoverGlow = Motion.settle(hoverGlow, 1, ui.dt(), Motion.HOVER);
                Glass.rect(ui.g(), ex + 3, ry + 1, ew - 6, rh - 2, UiContext.BUTTON_RADIUS,
                        ui.c(Glass.withAlpha(0xFFFFFF, Math.round(0x15 * (row == hoverRow ? hoverGlow : 1)))));
                hint = row.hint();
            }
            if (row == keyRow) {
                int ring = HubLook.get().accent(UiContext.BRAND) | 0xFF000000;
                Glass.outline(ui.g(), ex + 2, ry + 1, ew - 4, rh - 2, UiContext.BUTTON_RADIUS, ui.c(ring), ui.c(ring));
                if (revealRow) {
                    if (ry < viewTop + 16) scrollTarget = Math.max(0, scroll + ry - viewTop - 16);
                    else if (ry + rh > viewBottom - 8) scrollTarget = scroll + ry + rh - viewBottom + 8;
                    revealRow = false;
                }
            }
            if (i > 0) Glass.rect(ui.g(), ex + 12, ry, ew - 24, 1f / Glass.scale(), 0, ui.c(0x14FFFFFF));
            GlassControl control = row.control();
            if (row.label() == null) {
                control.at(ex + 8, ry + 4, ew - 16, rh - 8).render(ui);
            } else if (stacked(row)) {
                ui.text(ui.fit(row.label(), ew - 16), ex + 8, ry + 4, UiContext.TEXT);
                control.at(ex + 8, ry + 13, ew - 16, rh - 13).render(ui);
            } else {
                float cw = fit(row).control;
                ui.text(row.label(), ex + 12, ry + (rh - 8) / 2f, UiContext.TEXT);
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
        if (shownChips != null) for (int i = 0; i < shownChips.size(); i++) {
            if (!overChip(i, mx, my)) continue;
            Chip chip = shownChips.get(i);
            if (chip.undoable) edit(chip.action); else chip.action.run();
            return true;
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
        if (!ctrl && navigate(event)) return true;
        if (!ctrl && key == InputConstants.KEY_R) { resetView(); message("View reset"); return true; }
        if (!ctrl && key == InputConstants.KEY_SPACE && showSpin()) { spin = !spin; return true; }
        return super.keyPressed(event);
    }

    /** The row the keyboard is on. */
    private Row keyRow;
    private boolean revealRow;

    /** Tab and the arrows walk the settings, left and right change one, Enter uses it. */
    private boolean navigate(KeyEvent event) {
        int key = event.key();
        int step = key == InputConstants.KEY_DOWN || key == InputConstants.KEY_TAB && !event.hasShiftDown() ? 1
            : key == InputConstants.KEY_UP || key == InputConstants.KEY_TAB ? -1 : 0;
        if (step != 0) {
            List<Row> rows = new ArrayList<>();
            for (Object item : layout) if (item instanceof Row row && row.visible().getAsBoolean()) rows.add(row);
            if (rows.isEmpty()) return true;
            int at = rows.indexOf(keyRow);
            keyRow = rows.get(at < 0 ? (step > 0 ? 0 : rows.size() - 1) : Math.floorMod(at + step, rows.size()));
            revealRow = true;
            return true;
        }
        if (keyRow == null || !layout.contains(keyRow) || !keyRow.visible().getAsBoolean()) return false;
        GlassControl control = keyRow.control();
        if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
            S before = snapshot();
            boolean used = control.step(key == InputConstants.KEY_LEFT ? -1 : 1);
            if (used) commit(before);
            return used;
        }
        if (key != InputConstants.KEY_RETURN && key != InputConstants.KEY_NUMPADENTER) return false;
        if (control instanceof TextFieldControl field) { setFocused(field.box()); return true; }
        // Galleries are for the pointer: a press in their middle would pick at random.
        if (keyRow.label() == null && !(control instanceof ButtonControl)) return true;
        S before = snapshot();
        if (control.press()) commit(before);
        return true;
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
