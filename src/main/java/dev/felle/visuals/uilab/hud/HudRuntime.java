package dev.felle.visuals.uilab.hud;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The active HUD: loading and saving it, refreshing its widgets each tick and drawing them each frame. */
public final class HudRuntime {
    private static final Logger LOG = LoggerFactory.getLogger("FellesVisuals");
    private static HudProfile profile;
    private static final List<HudWidgetView> VIEWS = new ArrayList<>();
    /** The key that hides every widget until pressed again; not saved. */
    private static boolean hidden;
    static boolean paintingWidget;

    public static boolean paintingWidget() { return paintingWidget; }
    public static boolean enabled() { return profile().enabled; }

    private HudRuntime() {}

    private static Path root() { return FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals"); }
    private static Path file() { return root().resolve("hud.json"); }
    private static Path profiles() { return root().resolve("hud-profiles"); }

    public static HudProfile profile() {
        if (profile == null) {
            HudProfile loaded = read(file());
            if (loaded == null) keepUnreadable(file());
            profile = loaded != null ? loaded : new HudProfile();
        }
        return profile;
    }

    /** Sets aside a HUD file that could not be read, so the next save does not destroy it. */
    static void keepUnreadable(Path path) {
        try {
            if (Files.exists(path)) {
                Files.copy(path, path.resolveSibling(path.getFileName() + ".unreadable"), StandardCopyOption.REPLACE_EXISTING);
                LOG.warn("HUD file {} could not be read; a copy was kept beside it", path);
            }
        } catch (IOException error) {
            LOG.warn("Could not keep a copy of unreadable HUD file {}", path, error);
        }
    }

    /** Deletes a saved profile; the active HUD is not touched. */
    public static boolean delete(String name) {
        String safe = safeName(name);
        try {
            return safe != null && Files.deleteIfExists(profiles().resolve(safe + ".json"));
        } catch (IOException error) {
            LOG.warn("Could not delete HUD profile {}", safe, error);
            return false;
        }
    }

    /** Whether Minecraft's effect icons are replaced: switched off, or covered by an effects widget on screen. */
    public static boolean hidesVanillaEffects() {
        if (!enabled()) return false;
        return profile().hideVanillaEffects || replaced(HudProfile.Type.EFFECTS);
    }

    /** Whether Minecraft's scoreboard sidebar is replaced the same way. */
    public static boolean hidesVanillaScoreboard() {
        if (!enabled()) return false;
        return profile().hideScoreboard || replaced(HudProfile.Type.SCOREBOARD);
    }

    private static boolean replaced(HudProfile.Type type) {
        if (hidden || !HudData.INSTANCE.live(Minecraft.getInstance().level)) return false;
        for (HudWidgetView view : views()) {
            HudProfile.Widget widget = view.widget;
            if (widget.type == type && widget.visible && widget.replaceVanilla && !view.empty && !view.broken
                    && shows(widget.rule, HudData.INSTANCE)) return true;
        }
        return false;
    }

    private static HudProfile read(Path path) {
        try {
            if (!Files.exists(path) || Files.size(path) > 1_000_000) return null;
            return HudProfile.fromJson(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException error) {
            LOG.warn("Could not read HUD profile {}", path, error);
            return null;
        }
    }

    private static void write(Path path, HudProfile value) {
        try {
            Files.createDirectories(path.getParent());
            Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(temporary, value.toJson(), StandardCharsets.UTF_8);
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            LOG.warn("Could not save HUD profile {}", path, error);
        }
    }

    public static void save() { write(file(), profile().normalize()); }

    /** Replaces the whole HUD, for an import or a loaded profile. */
    public static void use(HudProfile next) {
        profile = next.normalize();
        VIEWS.clear();
        save();
    }

    /** Saved profile names, for the editor's list. */
    public static List<String> savedProfiles() {
        try (Stream<Path> files = Files.list(profiles())) {
            return files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".json"))
                    .map(n -> n.substring(0, n.length() - 5)).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        } catch (IOException none) {
            return List.of();
        }
    }

    /** A file-safe profile name, or null when nothing usable is left. */
    static String safeName(String name) {
        String safe = name == null ? "" : name.replaceAll("[^A-Za-z0-9 _-]", "").strip();
        return safe.isEmpty() ? null : safe.substring(0, Math.min(32, safe.length()));
    }

    public static boolean saveAs(String name) {
        String safe = safeName(name);
        if (safe == null) return false;
        write(profiles().resolve(safe + ".json"), profile().normalize());
        return true;
    }

    public static boolean load(String name) {
        String safe = safeName(name);
        HudProfile loaded = safe == null ? null : read(profiles().resolve(safe + ".json"));
        if (loaded == null) return false;
        use(loaded);
        return true;
    }

    public static void toggleHidden() { hidden = !hidden; }

    /** The views in step with the profile's widgets (they are rebuilt when widgets are added or removed). */
    static List<HudWidgetView> views() {
        List<HudProfile.Widget> widgets = profile().widgets;
        boolean same = VIEWS.size() == widgets.size();
        for (int i = 0; same && i < widgets.size(); i++) same = VIEWS.get(i).widget == widgets.get(i);
        if (!same) {
            VIEWS.clear();
            for (HudProfile.Widget widget : widgets) VIEWS.add(new HudWidgetView(widget));
        }
        return VIEWS;
    }

    private static HudData syncedData(Minecraft client) {
        HudData data = HudData.INSTANCE;
        if (data.syncLevel(client.level)) VIEWS.clear();
        return data;
    }

    /** A screen can draw before the next client tick, including with an empty HUD. */
    public static void preparePreview(Minecraft client) {
        HudData data = syncedData(client);
        if (client.player == null || !data.live(client.level)) data.tick(client);
    }

    public static void tick(Minecraft client) {
        HudData data = syncedData(client);
        boolean editing = client.gui.screen() instanceof HudEditorScreen;
        if (profile().widgets.isEmpty() || !editing && (!enabled() || hidden || client.player == null
                || client.gui.hud.isHidden() || client.debugEntries.isOverlayVisible())) {
            // Preview templates can exist even when no gameplay widget needs refreshing.
            if (editing || client.gui.screen() instanceof HudStyleScreen) data.tick(client);
            else data.suspend();
            return;
        }
        data.tick(client);
        for (HudWidgetView view : views()) refresh(client, data, view, editing);
    }

    static void refresh(Minecraft client, HudData data, HudWidgetView view, boolean editing) {
        if (!view.widget.visible || view.broken || !editing && !shows(view.widget.rule, data)) return;
        try {
            view.refresh(client, data, editing, profile().look(view.widget));
        } catch (RuntimeException error) {
            fail(view, error);
        }
    }

    public static void extract(GuiGraphicsExtractor g) {
        if (hidden || !enabled()) return;
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || !HudData.INSTANCE.live(client.level) || client.gui.hud.isHidden() || client.gui.screen() instanceof HudEditorScreen
                // Only the F3 screen itself: showDebugScreen() is also true while any debug entry is "always on" (F3+B hitboxes).
                || client.debugEntries.isOverlayVisible()) return;
        HudData data = HudData.INSTANCE;
        HudProfile active = profile();
        List<HudWidgetView> views = views();
        for (int i = 0, n = views.size(); i < n; i++) {
            HudWidgetView view = views.get(i);
            if (!view.widget.visible || view.empty || view.broken || !shows(view.widget.rule, data)) continue;
            draw(g, view, active, client, g.guiWidth(), g.guiHeight());
        }
    }

    private static boolean shows(HudProfile.Rule rule, HudData data) {
        return switch (rule) {
            case ALWAYS -> true;
            case IN_COMBAT -> data.combat;
            case OUT_OF_COMBAT -> !data.combat;
            case SNEAKING -> data.sneaking;
        };
    }

    static void draw(GuiGraphicsExtractor g, HudWidgetView view, HudProfile active, Minecraft client, int screenWidth, int screenHeight) {
        HudProfile.Widget widget = view.widget;
        float w = view.width * widget.scale, h = view.height * widget.scale;
        float x = HudLayout.clamp(HudLayout.position(screenWidth, w, widget.anchor.fx, widget.x), w, screenWidth);
        float y = HudLayout.clamp(HudLayout.position(screenHeight, h, widget.anchor.fy, widget.y), h, screenHeight);
        var pose = g.pose();
        pose.pushMatrix();
        try {
            pose.translate(Math.round(x), Math.round(y));
            if (widget.scale != 1) pose.scale(widget.scale, widget.scale);
            if (!view.broken) view.paint(g, active.look(widget), client);
        } catch (RuntimeException error) {
            fail(view, error);
        } finally {
            pose.popMatrix();
        }
    }

    /** A fault in a widget switches that widget off for this session instead of crashing the game. */
    private static void fail(HudWidgetView view, RuntimeException error) {
        view.broken = true;
        LOG.error("FellesVisuals HUD widget '{}' disabled after an error", view.widget.name, error);
    }
}
