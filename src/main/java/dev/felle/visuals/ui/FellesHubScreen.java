package dev.felle.visuals.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.menu.MenuBackground;
import dev.felle.visuals.menu.MenuSettings;
import dev.felle.visuals.music.MusicVisualizerClient;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.GlassControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** In-game settings hub. Controls apply live and settings are saved when the hub closes. */
public final class FellesHubScreen extends Screen {
    private enum Tab {
        MODULES("Modules", Glass.ICON_GRID), COSMETICS("Cosmetics", Glass.ICON_CAPE), SETTINGS("Settings", Glass.ICON_GEAR);
        final String label, prompt;
        final net.minecraft.resources.Identifier icon;
        Tab(String label, net.minecraft.resources.Identifier icon) {
            this.label = label;
            this.icon = icon;
            this.prompt = "Search " + label.toLowerCase(Locale.ROOT) + "...";
        }
    }

    static final int BRAND = 0x7FA8FF;
    private static final float ROW = 22, TOP = 34;
    private static final Map<String, Float> SCROLL = new HashMap<>();
    private static Tab lastTab = Tab.MODULES;
    private static String lastDetail;
    private static HubCategory lastCategory = HubCategory.ALL;
    private static String query = "";
    private final Map<Tab, String> tabQueries = new java.util.EnumMap<>(Tab.class);
    private boolean switchingSearch;
    // Labels and descriptions stay fixed for this screen. Switch values and row visibility stay live.
    private String matchedQuery;
    private List<Integer> matchedPages;
    private List<SettingHit> matchedSettings;
    private int nextSearchPage = 1;
    private CosmeticsLibrary.Filter cosmeticsFilter = CosmeticsLibrary.Filter.CAPES;
    private CosmeticsLibrary.CapeSource capeSource = CosmeticsLibrary.CapeSource.ALL;

    private final Screen parent;
    private List<HubPage> pages;
    private HubPage settingsPage;
    private int cosmeticsIndex = -1;
    private Tab tab = Tab.MODULES;
    /** Page index open in the Modules tab, or -1 for the card grid. */
    private int detail = -1;
    private HubCategory category = HubCategory.ALL;
    private String requestedPage;
    private EditBox search;
    private boolean swallowSlash, layoutReady, draggingScroll;
    private float scrollGrab;
    private float open, viewFade = 1, scroll, scrollTarget, contentHeight, closeHover;
    private float tabX = Float.NaN, tabW;
    private final float[] tabHover = new float[Tab.values().length];
    private long lastFrame;
    private GlassControl dragging;
    private int dragButton;
    private Hit playerPreviewBounds;
    private boolean draggingPlayerPreview;
    private double playerPreviewLastX, playerPreviewLastY;
    private ModuleCards cards;
    private final CosmeticsLibrary cosmeticsLibrary = new CosmeticsLibrary();
    private final List<Hit> hits = new ArrayList<>();
    private final List<Header> headers = new ArrayList<>();
    private final List<GlassControl> visibleControls = new ArrayList<>();
    private final List<GlassControl> pinnedControls = new ArrayList<>();
    private List<Row> clothShortcuts;
    private String hint = "";
    /** A row search jumped to: scrolled into view on the next frame, then highlighted for {@link #flash} seconds. */
    private Row pendingRow, flashRow;
    private float flash;

    // Layout of the last frame (GUI units).
    private float wx, wy, ww, wh, bodyTop, bodyBottom, cx, cw, viewTop, viewBottom;

    /** A clickable area registered while drawing. */
    private record Hit(float x, float y, float w, float h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record Header(Section section, float x, float y, float w) {}

    public FellesHubScreen(Screen parent, String pageId) {
        super(Component.literal("FellesVisuals"));
        this.parent = parent;
        this.requestedPage = pageId;
    }

    public static FellesHubScreen open(Screen parent) { return new FellesHubScreen(parent, null); }

    @Override protected void init() {
        releaseDrag();
        layoutReady = false;
        lastFrame = 0;
        if (pages == null) {
            pages = HubPages.build(this);
            cards = new ModuleCards(pages.size());
            cosmeticsIndex = indexOf("cosmetics");
            restore(requestedPage);
            requestedPage = null;
        }
        search = new EditBox(font, 0, 0, 100, 12, Component.literal("Search modules"));
        search.setBordered(false);
        search.setMaxLength(40);
        search.setTextColor(UiContext.TEXT);
        updateSearchBox();
        search.setResponder(this::onSearch);
        addRenderableWidget(search);
    }

    private void restore(String pageId) {
        String target = pageId != null ? pageId : lastTab == Tab.MODULES && lastDetail != null ? lastDetail : null;
        if ("clouds".equals(target)) target = "weather"; // Clouds are part of Clouds & Weather now.
        category = lastCategory;
        if (pageId == null && target == null) tab = lastTab;
        else if (target.equals("home") || target.equals("modules")) tab = Tab.MODULES;
        else if (target.equals("cosmetics")) tab = Tab.COSMETICS;
        else if (target.equals("settings")) tab = Tab.SETTINGS;
        else if (indexOf(target) > 0) {
            tab = Tab.MODULES;
            detail = indexOf(target);
            if (!category.contains(pages.get(detail))) category = HubCategory.ALL;
        } else tab = Tab.MODULES;
        scroll = scrollTarget = SCROLL.getOrDefault(viewKey(), 0f);
    }

    private int indexOf(String id) {
        for (int i = 0; i < pages.size(); i++) if (pages.get(i).id().equals(id)) return i;
        return -1;
    }

    // ------------------------------------------------------------------ rendering

    @Override public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        if (minecraft.level == null) {
            if (MenuSettings.get().replacePanorama || MenuSettings.active()) MenuBackground.draw(g, width, height, mouseX, mouseY, 1f);
            else super.extractBackground(g, mouseX, mouseY, a);
            return;
        }
        if (HubLook.get().blur) extractBlurredBackground(g);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min(0.25f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        open = HubLook.get().openingFade ? Glass.approach(open, 1f, dt, 12f) : 1f;
        viewFade = 1f;
        scroll = Glass.approach(scroll, scrollTarget, dt, 18f);
        if (Math.abs(scroll - scrollTarget) < .05f) scroll = scrollTarget;
        layout(dt);
        int accent = accent();
        hits.clear();
        pinnedControls.clear();
        cards.begin();
        hint = "";

        UiContext base = new UiContext(g, font, mouseX, mouseY, dt, accent, open, true);
        drawWindow(base);
        drawTopBar(base, mouseX, mouseY, dt);
        UiContext view = base.withFade(open * viewFade);
        switch (tab) {
            case MODULES -> {
                if (detail >= 0) drawDetail(base, pages.get(detail), false, mouseX, mouseY, dt);
                else drawGrid(view, mouseX, mouseY);
            }
            case COSMETICS -> drawCosmetics(base, mouseX, mouseY, dt);
            case SETTINGS -> drawDetail(base, settingsPage(), false, mouseX, mouseY, dt);
        }
        layoutReady = true;
        if (getFocused() instanceof EditBox box && !box.visible) setFocused(null);
        if (hint.isEmpty()) hint = cards.hint;
        drawHintBar(base);
        super.extractRenderState(g, mouseX, mouseY, a);
    }

    private HubPage settingsPage() {
        if (settingsPage == null) settingsPage = SettingsPage.create();
        return settingsPage;
    }

    private int accent() {
        return HubLook.get().accent(switch (tab) {
            case MODULES -> detail >= 0 ? pages.get(detail).accent() : BRAND;
            case COSMETICS -> cosmeticsIndex >= 0 ? pages.get(cosmeticsIndex).accent() : BRAND;
            case SETTINGS -> settingsPage().accent();
        });
    }

    private void layout(float dt) {
        float scale = HubLook.get().windowScale;
        float targetWidth = Math.clamp(width * .78f, 550, HubLook.BASE_WIDTH);
        float targetHeight = Math.clamp(height * .82f, 330, HubLook.BASE_HEIGHT);
        ww = Math.min(width - 16, Math.round(targetWidth * scale));
        wh = Math.min(height - 16, Math.round(targetHeight * scale));
        wx = (width - ww) / 2f;
        wy = (height - wh) / 2f;
        bodyTop = wy + TOP + 10;
        bodyBottom = wy + wh - 24;
        cx = wx + 16;
        cw = wx + ww - 16 - cx;
    }

    private void drawWindow(UiContext ui) {
        HubLook.get().drawWindow(ui, wx, wy, ww, wh);

    }

    // ---- top bar

    private void drawTopBar(UiContext ui, int mouseX, int mouseY, float dt) {
        float y = wy + 8;
        float brandRight = wx + 16 + font.width("FELLESVISUALS") + 8;
        String version = FabricLoader.getInstance().getModContainer("fellesvisuals").map(c -> "v" + c.getMetadata().getVersion().getFriendlyString()).orElse("");

        Tab[] all = Tab.values();
        boolean labels = ww >= 530;
        float[] widths = new float[all.length];
        float total = 0;
        for (int i = 0; i < all.length; i++) {
            widths[i] = labels ? font.width(all[i].label) + 30 : 24;
            total += widths[i] + (i > 0 ? 4 : 0);
        }
        float searchWidth = Math.clamp(ww * 0.19f, 62, 142);
        float closeLeft = wx + ww - 30;
        float tx = Math.max(brandRight + 6, wx + ww / 2 - total / 2);
        if (tx + total > closeLeft - searchWidth - 8) tx = closeLeft - searchWidth - 8 - total;
        if (brandRight + font.width(version) + 12 < tx - 4) {
            float vw = font.width(version) + 10;
            Glass.rect(ui.g(), brandRight, y + 3, vw, 12, 6, ui.c(0x1EFFFFFF));
            ui.text(version, brandRight + 5, y + 5, UiContext.TEXT_FAINT);
        }
        float brandX = wx + 16;
        String brand = ui.fit("FELLESVISUALS", tx - brandX - 6);
        for (int i = 0; i < brand.length(); i++) {
            String glyph = brand.substring(i, i + 1);
            ui.text(glyph, brandX, y + 5, Glass.lerp(0xFF9AF7FF, 0xFFE0A5FF, i / 12f));
            brandX += font.width(glyph);
        }
        drawSearch(ui, closeLeft - searchWidth - 2, y, searchWidth);
        float x = tx;
        for (int i = 0; i < all.length; i++) {
            Tab t = all[i];
            boolean selected = t == tab, over = hitTest(mouseX, mouseY, x, y - 1, widths[i], 20);
            tabHover[i] = Glass.approach(tabHover[i], over && !selected ? 1 : 0, dt, 16f);
            if (selected) {
                tabX = Float.isNaN(tabX) ? x : Glass.approach(tabX, x, dt, 16f);
                tabW = tabW == 0 ? widths[i] : Glass.approach(tabW, widths[i], dt, 16f);
            }
            if (tabHover[i] > 0.01f) Glass.rect(ui.g(), x, y - 1, widths[i], 20, 8, ui.c(Glass.withAlpha(0xFFFFFF, (int) (22 * tabHover[i]))));
            x += widths[i] + 4;
        }
        int accent = HubLook.get().accent(0x55DAE9);
        Glass.glow(ui.g(), tabX, y - 1, tabW, 20, 6, ui.c(Glass.withAlpha(accent, 0x30)));
        Glass.gradientPill(ui.g(), tabX, y - 1, tabW, 20, ui.c(0xD18B66DA), ui.c(Glass.withAlpha(accent, 0xB8)));
        Glass.outline(ui.g(), tabX, y - 1, tabW, 20, 10, ui.c(0xC9D4F6FF), ui.c(Glass.withAlpha(accent, 0x70)));
        x = tx;
        for (int i = 0; i < all.length; i++) {
            Tab t = all[i];
            boolean selected = t == tab;
            int color = selected ? UiContext.TEXT : Glass.lerp(UiContext.TEXT_DIM, UiContext.TEXT, tabHover[i]);
            Glass.image(ui.g(), t.icon, x + (labels ? 9 : 7), y + 4, 10, 10, ui.c(selected ? 0xFFFFFFFF : color));
            if (labels) ui.text(t.label, x + 23, y + 5, color);
            hits.add(new Hit(x, y - 1, widths[i], 20, () -> selectTab(t)));
            x += widths[i] + 4;
        }
        // Close.
        float size = 18, cxp = wx + ww - size - 10, cyp = y;
        boolean over = hitTest(mouseX, mouseY, cxp, cyp, size, size);
        closeHover = Glass.approach(closeHover, over ? 1 : 0, dt, 16f);
        Glass.rect(ui.g(), cxp, cyp, size, size, size / 2, ui.c(Glass.lerp(0x1AFFFFFF, 0x40FF6B6B, closeHover)));
        Glass.image(ui.g(), Glass.ICON_CLOSE, cxp + 4, cyp + 4, 10, 10, ui.c(Glass.lerp(UiContext.TEXT_DIM, UiContext.TEXT, closeHover)));
        hits.add(new Hit(cxp, cyp, size, size, this::onClose));
        if (over) hint = "Close · Esc";
        Glass.rect(ui.g(), wx + 12, wy + TOP, ww - 24, 1f / Glass.scale(), 0, ui.c(0x18FFFFFF));
    }

    private static boolean hitTest(double mx, double my, float x, float y, float w, float h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    private void drawSearch(UiContext ui, float x, float y, float w) {
        Glass.rect(ui.g(), x, y, w, 18, 5, ui.c(0x16FFFFFF));
        Glass.outline(ui.g(), x, y, w, 18, 5, ui.c(search.isFocused() ? 0xA075E9FF : 0x40FFFFFF), ui.c(0x18FFFFFF));
        Glass.image(ui.g(), Glass.ICON_SEARCH, x + 7, y + 5, 8, 8, ui.c(UiContext.TEXT_DIM));
        search.setX(Math.round(x + 20));
        search.setY(Math.round(y + 5));
        int fieldWidth = Math.max(1, Math.round(w - 24));
        if (search.getWidth() != fieldWidth) search.setWidth(fieldWidth);
        // The text itself still uses vanilla cursor placement. Icon and padding also focus it.
        hits.add(new Hit(x, y, w, 18, () -> {
            setFocused(search);
            search.setFocused(true);
        }));
        if (search.getValue().isEmpty() && !search.isFocused()) {
            ui.text(font.width(tab.prompt) <= w - 24 ? tab.prompt : ui.fit("Search", w - 24),
                    x + 20, y + 5, UiContext.TEXT_DIM);
        }
        if (hitTest(ui.mouseX(), ui.mouseY(), x, y, w, 18))
            hint = "Focus search with / or Ctrl+F.";
    }

    private float drawCategories(UiContext ui) {
        float x = cx, y = bodyTop;
        for (HubCategory group : HubCategory.values()) {
            float w = font.width(group.label) + 16;
            if (x + w > cx + cw && x > cx) {
                x = cx;
                y += 22;
            }
            boolean selected = group == category;
            boolean hovered = hitTest(ui.mouseX(), ui.mouseY(), x, y, w, 18);
            Glass.rect(ui.g(), x, y, w, 18, 9, ui.c(selected ? 0x3477CBFF : hovered ? 0x29FFFFFF : 0x14FFFFFF));
            Glass.outline(ui.g(), x, y, w, 18, 9, ui.c(selected ? 0xB097C9FF : 0x38FFFFFF), ui.c(0x14FFFFFF));
            ui.centered(group.label, x + w / 2, y + 5, selected ? UiContext.TEXT : UiContext.TEXT_DIM);
            hits.add(new Hit(x, y, w, 18, () -> selectCategory(group)));
            x += w + 6;
        }
        return y + 28;
    }

    /** Module page indices in {@code group} whose name or settings match {@code text}. */
    private List<Integer> modules(HubCategory group, String text) {
        // Show card matches on the first frame of a new query. Wait for a stable query before
        // preparing settings, then append secondary matches without reordering the first cards.
        if (!text.isEmpty() && text.equals(matchedQuery)
                && (nextSearchPage >= pages.size() || !prepareSearch())) return new ArrayList<>(matchedPages);
        boolean includeSettings = !text.isEmpty() && nextSearchPage >= pages.size();
        List<Integer> out = new ArrayList<>();
        List<Integer> bySetting = includeSettings ? new ArrayList<>() : List.of();
        for (int i = 1; i < pages.size(); i++) {
            HubPage page = pages.get(i);
            if (!listed(i) || !group.contains(page)) continue;
            if (HubCategory.matchesCard(page, text)) out.add(i);
            else if (includeSettings && HubCategory.matchesSetting(page, text)) bySetting.add(i);
        }
        if (!text.isEmpty()) {
            out.addAll(bySetting);
            matchedQuery = text;
            matchedPages = List.copyOf(out);
            matchedSettings = includeSettings ? settingMatches(text) : List.of();
        }
        return out;
    }

    /** Prepare unopened pages in short batches only while a settings search is active. */
    private boolean prepareSearch() {
        long start = System.nanoTime();
        while (nextSearchPage < pages.size()) {
            int index = nextSearchPage++;
            if (!listed(index) || pages.get(index).sectionsReady()) continue;
            pages.get(index).prepareSections();
            if (System.nanoTime() - start >= 1_000_000L) break;
        }
        return nextSearchPage >= pages.size();
    }

    /** Cosmetics has a tab of its own, so it is not also listed as a module. */
    private boolean listed(int index) { return index > 0 && index != cosmeticsIndex; }

    // ---- module grid

    private void drawGrid(UiContext ui, int mouseX, int mouseY) {
        String q = query.trim();
        List<Integer> shown = modules(q.isEmpty() ? category : HubCategory.ALL, q);
        if (q.isEmpty() && category == HubCategory.ALL) {
            int stretch = shown.indexOf(indexOf("stretch"));
            int motion = shown.indexOf(indexOf("motion"));
            if (stretch >= 0 && motion >= 0) java.util.Collections.swap(shown, stretch, motion);
        }
        List<SettingHit> settings = q.isEmpty() ? List.of() : matchedSettings.stream()
                .filter(SettingHit::visible).limit(40).toList();
        if (q.isEmpty()) viewTop = drawCategories(ui);
        else {
            ui.text(ui.fit(shown.size() + " modules / " + settings.size() + " settings", cw), cx, bodyTop + 4, UiContext.TEXT_DIM);
            viewTop = bodyTop + 22;
        }
        viewBottom = bodyBottom;
        boolean inView = mouseY >= viewTop && mouseY < viewBottom;
        UiContext inner = new UiContext(ui.g(), font, mouseX, mouseY, ui.dt(), ui.accent(), ui.fade(), inView);
        ui.g().enableScissor(Math.round(cx - 4), Math.round(viewTop), Math.round(cx + cw + 4), Math.round(viewBottom));
        float y = viewTop + 2 - scroll;
        float start = y;
        if (!shown.isEmpty()) y += cards.draw(inner, pages, shown, cx, y, cw, viewTop, viewBottom) + 14;
        if (!settings.isEmpty()) y = drawSettingHits(inner, settings, y, mouseX, mouseY);
        contentHeight = y - start + 6;
        if (!q.isEmpty() && nextSearchPage < pages.size()) {
            if (shown.isEmpty()) ui.centered("Searching settings…", cx + cw / 2, viewTop + 40, UiContext.TEXT_FAINT);
            else if (hint.isEmpty()) hint = "Searching settings…";
        } else if (shown.isEmpty() && settings.isEmpty()) {
            String empty = q.isEmpty() ? "No modules match these filters" : "Nothing matches \"" + q + "\"";
            ui.centered(ui.fit(empty, cw), cx + cw / 2, viewTop + 40, UiContext.TEXT_FAINT);
        }
        ui.g().disableScissor();
        clampScroll();
        scrollFades(ui);
    }

    /** One setting found by search: which module, which group, which row. */
    private record SettingHit(int page, Section section, Row row) {
        boolean visible() { return section.enabled().getAsBoolean() && row.visible().getAsBoolean(); }
    }

    /** Settings whose name (first) or description (after) contains {@code q}. */
    private List<SettingHit> settingMatches(String q) {
        String needle = q.toLowerCase(Locale.ROOT);
        List<SettingHit> byName = new ArrayList<>(), byHint = new ArrayList<>();
        for (int i = 1; i < pages.size(); i++) {
            if (!listed(i)) continue;
            for (Section section : pages.get(i).sections()) {
                for (Row row : section.rows()) {
                    if (row.label().toLowerCase(Locale.ROOT).contains(needle)) byName.add(new SettingHit(i, section, row));
                    else if (row.hint().toLowerCase(Locale.ROOT).contains(needle)) byHint.add(new SettingHit(i, section, row));
                }
            }
        }
        byName.addAll(byHint);
        return byName;
    }

    /** The "Settings" part of search results; a click opens the module at that setting. */
    private float drawSettingHits(UiContext ui, List<SettingHit> found, float y, int mouseX, int mouseY) {
        ui.text("SETTINGS", cx + 2, y, UiContext.TEXT_FAINT);
        y += 13;
        float rowH = 22;
        Glass.gradient(ui.g(), cx, y, cw, found.size() * rowH + 4, 10, ui.c(0x16FFFFFF), ui.c(0x0EFFFFFF));
        Glass.outline(ui.g(), cx, y, cw, found.size() * rowH + 4, 10, ui.c(0x24FFFFFF), ui.c(0x0AFFFFFF));
        y += 2;
        for (int i = 0; i < found.size(); i++) {
            SettingHit hit = found.get(i);
            HubPage page = pages.get(hit.page());
            float ry = y + i * rowH;
            if (ry + rowH < viewTop || ry > viewBottom) continue;
            boolean over = ui.interactive() && hitTest(mouseX, mouseY, cx, ry, cw, rowH) && mouseY >= viewTop && mouseY < viewBottom;
            if (over) {
                Glass.rect(ui.g(), cx + 3, ry + 1, cw - 6, rowH - 2, 8, ui.c(0x14FFFFFF));
                hint = hit.row().hint();
            }
            if (i > 0) Glass.rect(ui.g(), cx + 12, ry, cw - 24, 1f / Glass.scale(), 0, ui.c(0x12FFFFFF));
            Glass.image(ui.g(), page.icon(), cx + 10, ry + 4, 14, 14, ui.c(0xFF000000 | page.accent()));
            String path = page.title() + "  ›  " + hit.section().title();
            float pathW = Math.min(font.width(path), cw * 0.45f);
            String label = hit.row().label().isBlank() ? hit.row().hint() : hit.row().label();
            ui.text(ui.fit(label, cw - pathW - 60), cx + 32, ry + 7, UiContext.TEXT);
            ui.text(ui.fit(path, pathW), cx + cw - 26 - pathW, ry + 7, UiContext.TEXT_FAINT);
            Glass.image(ui.g(), Glass.ICON_RIGHT, cx + cw - 18, ry + 6, 9, 9, ui.c(over ? UiContext.TEXT : UiContext.TEXT_FAINT));
            float top = Math.max(ry, viewTop), bottom = Math.min(ry + rowH, viewBottom);
            if (bottom > top) hits.add(new Hit(cx, top, cw, bottom - top, () -> jumpTo(hit)));
        }
        return y + found.size() * rowH + 2;
    }

    /** Opens the setting's module, unfolds its group and scrolls the row into view with a brief highlight. */
    private void jumpTo(SettingHit hit) {
        HubPage page = pages.get(hit.page());
        if (HubUiState.folded(page.id(), hit.section().title())) HubUiState.toggle(page.id(), hit.section().title());
        openModule(hit.page());
        pendingRow = hit.row();
        flashRow = hit.row();
        flash = 1.8f;
    }

    private void heading(UiContext ui, String text, float x, float y) {
        ui.g().pose().pushMatrix();
        ui.g().pose().translate(x, y);
        ui.g().pose().scale(1.5f, 1.5f);
        ui.text(text, 0, 0, UiContext.TEXT);
        ui.g().pose().popMatrix();
    }

    // ---- cosmetics

    private void drawCosmetics(UiContext base, int mouseX, int mouseY, float dt) {
        float filterX = cx;
        float filterY = bodyTop;
        for (CosmeticsLibrary.Filter filter : CosmeticsLibrary.Filter.values()) {
            float chip = font.width(filter.label) + 12;
            if (filterX + chip > cx + cw && filterX > cx) {
                filterX = cx;
                filterY += 21;
            }
            cosmeticsChip(base, filter.label, filterX, filterY, chip, cosmeticsFilter == filter, () -> {
                cosmeticsFilter = filter;
                scroll = scrollTarget = 0;
            });
            filterX += chip + 4;
        }
        float libraryW = font.width("Cape library") + 12, importW = font.width("+ Import cape") + 12;
        float actionsX = cx + cw - libraryW - importW - 5;
        if (actionsX < filterX) filterY += 21;
        cosmeticsButton(base, "Cape library", actionsX, filterY, libraryW, () ->
                minecraft.gui.setScreen(new dev.felle.visuals.cosmetics.CapeLibraryScreen(this)));
        cosmeticsButton(base, "+ Import cape", actionsX + libraryW + 5, filterY, importW,
                dev.felle.visuals.cosmetics.CapeManager::pickFile);
        bodyTop = filterY + 29;
        float pw = Math.clamp(cw * 0.35f, 96, 270), px = cx;
        base.text("3D PLAYER PREVIEW", px + 2, bodyTop, UiContext.TEXT_DIM);
        cx = px + pw + 12;
        cw = wx + ww - 16 - cx;
        base.text(cosmeticsFilter.catalog() ? "COSMETICS CATALOG" : cosmeticsFilter.label.toUpperCase(Locale.ROOT),
                cx + 2, bodyTop, UiContext.TEXT_DIM);
        bodyTop += 14;
        HubLook look = HubLook.get();
        float controlsY = bodyBottom - 48;
        Glass.gradient(base.g(), px, bodyTop, pw, bodyBottom - bodyTop, 9, base.c(0x21FFFFFF), base.c(0x12070D12));
        Glass.outline(base.g(), px, bodyTop, pw, bodyBottom - bodyTop, 9, base.c(0x4CFFFFFF), base.c(0x24FFFFFF));
        String worn = CosmeticsLibrary.activeName(FellesVisualsClient.settings());
        String equipped = worn.equals("Nothing worn") ? worn : "Equipped · " + worn;
        String caption = base.fit(equipped, pw - 22);
        float badgeW = font.width(caption) + 12;
        Glass.rect(base.g(), px + (pw - badgeW) / 2, bodyTop + 6, badgeW, 16, 5, base.c(0x530C121A));
        base.centered(caption, px + pw / 2, bodyTop + 10, UiContext.TEXT);
        playerPreviewBounds = new Hit(px + 4, bodyTop + 23, pw - 8, Math.max(0, controlsY + 22 - bodyTop - 25), () -> {});
        if (playerPreviewBounds.h() >= 26)
            cosmeticsLibrary.drawWornPreview(base, px + 4, bodyTop + 23, px + pw - 4, controlsY + 20);
        float rowY = controlsY + 24;
        Glass.rect(base.g(), px + 6, rowY - 3, pw - 12, 1f / Glass.scale(), 0, base.c(0x30FFFFFF));
        base.text(base.fit("Tiles per row: " + look.cosmeticsPerRow, pw - 52), px + 7, rowY + 5, UiContext.TEXT_DIM);
        cosmeticsButton(base, "-", px + pw - 44, rowY, 18, () -> {
            look.cosmeticsPerRow = Math.max(2, look.cosmeticsPerRow - 1); HubLook.save();
        });
        cosmeticsButton(base, "+", px + pw - 24, rowY, 18, () -> {
            look.cosmeticsPerRow = Math.min(8, look.cosmeticsPerRow + 1); HubLook.save();
        });
        if (playerPreviewBounds.contains(mouseX, mouseY))
            hint = "Hold and drag in any direction to rotate the player.";
        if (hitTest(mouseX, mouseY, px, bodyTop + 5, pw, 18)) hint = equipped;
        viewTop = bodyTop;
        if (cosmeticsFilter == CosmeticsLibrary.Filter.CAPES) {
            float x = cx;
            for (var source : CosmeticsLibrary.CapeSource.values()) {
                float w = font.width(source.label) + 12;
                if (x + w > cx + cw && x > cx) { x = cx; viewTop += 20; }
                cosmeticsChip(base, source.label, x, viewTop, w, capeSource == source, () -> {
                    capeSource = source;
                    scroll = scrollTarget = 0;
                });
                x += w + 4;
            }
            viewTop += 21;
        }
        viewBottom = bodyBottom;
        if (clothShortcuts == null) {
            clothShortcuts = cosmeticsIndex < 0 ? List.of() : pages.get(cosmeticsIndex).sections().stream()
                    .filter(section -> section.title().equals("Cloth")).flatMap(section -> section.rows().stream())
                    .filter(row -> switch (row.label()) {
                        case "Cloth cloak", "Fabric weight", "Stiffness", "Wind response" -> true;
                        default -> false;
                    }).toList();
        }
        boolean showCloth = cosmeticsFilter == CosmeticsLibrary.Filter.CAPES && !FellesVisualsClient.settings().hideCapes
                && !clothShortcuts.isEmpty() && cw >= 300 && viewBottom - viewTop >= 150 && search.getValue().isBlank();
        if (showCloth) viewBottom -= 47;
        if (cosmeticsIndex >= 0) drawSections(base, pages.get(cosmeticsIndex), true, mouseX, mouseY, dt);
        if (showCloth) drawClothShortcuts(base.withAccent(HubLook.get().accent(0x55DAE9)));
    }

    private void drawClothShortcuts(UiContext ui) {
        float top = viewBottom + 5;
        Glass.rect(ui.g(), cx, top, cw, bodyBottom - top, 7, ui.c(0x21FFFFFF));
        Glass.outline(ui.g(), cx, top, cw, bodyBottom - top, 7, ui.c(0x47FFFFFF), ui.c(0x28FFFFFF));
        ui.text("CLOTH PHYSICS", cx + 7, top + 5, UiContext.TEXT_DIM);
        float x = cx + 7, width = (cw - 14) / clothShortcuts.size();
        for (Row row : clothShortcuts) {
            if (row.visible().getAsBoolean()) {
                ui.text(row.label(), x, top + 17, UiContext.TEXT);
                GlassControl control = row.control();
                control.at(x, top + 27, Math.min(width - 5, control.preferredWidth(font)), 12).render(ui);
                pinnedControls.add(control);
                if (control.contains(ui.mouseX(), ui.mouseY())) hint = row.hint();
            }
            x += width;
        }
    }

    private void cosmeticsChip(UiContext ui, String label, float x, float y, float w, boolean selected, Runnable action) {
        Glass.rect(ui.g(), x, y, w, 17, 8, ui.c(selected ? 0x5854BBCD : 0x1EFFFFFF));
        Glass.outline(ui.g(), x, y, w, 17, 8, ui.c(selected ? 0xE17CEEF5 : 0x45FFFFFF), ui.c(selected ? 0xA65BCEDC : 0x21FFFFFF));
        ui.centered(label, x + w / 2, y + 4, selected ? UiContext.TEXT : UiContext.TEXT_DIM);
        hits.add(new Hit(x, y, w, 17, action));
    }

    private void cosmeticsButton(UiContext ui, String label, float x, float y, float width, Runnable action) {
        new ButtonControl(ui.fit(label, width - 4), false, action).at(x, y, width, 18).render(ui);
        hits.add(new Hit(x, y, width, 18, action));
    }

    // ---- module detail (header and settings groups)

    private void drawDetail(UiContext base, HubPage current, boolean library, int mouseX, int mouseY, float dt) {
        drawHeader(base.withFade(open * viewFade), current, mouseX, mouseY);
        drawSections(base, current, library, mouseX, mouseY, dt);
    }

    private void drawHeader(UiContext ui, HubPage current, int mouseX, int mouseY) {
        float hy = bodyTop + (1 - viewFade) * 4;
        float x = cx;
        if (tab != Tab.COSMETICS) {
            String back = tab == Tab.SETTINGS ? "Settings" : "Modules";
            Glass.image(ui.g(), Glass.ICON_BACK, x, hy + 5, 10, 10, ui.c(UiContext.TEXT_DIM));
            ui.text(back + " /", x + 16, hy + 6, UiContext.TEXT_DIM);
            float backWidth = font.width(back + " /") + 22;
            hits.add(new Hit(x, hy, backWidth, 20, tab == Tab.SETTINGS ? () -> selectTab(Tab.MODULES) : this::backToGrid));
            x += backWidth;
        }
        String title = tab == Tab.SETTINGS ? "Appearance & General" : current.title();
        float textWidth = cx + cw - x - (current.master() == null ? 0 : 38);
        ui.text(ui.fit(title, textWidth), x, hy + 6, UiContext.TEXT);
        ui.text(ui.fit(current.status().get(), textWidth), x, hy + 19, UiContext.TEXT_DIM);
        if (current.master() != null) {
            current.master().at(cx + cw - 26, hy + 4, 26, 14).render(ui);
            if (current.master().contains(mouseX, mouseY)) hint = "Turn the whole module on or off.";
        }
        Glass.rect(ui.g(), cx, hy + 32, cw, 1f / Glass.scale(), 0, ui.c(0x26FFFFFF));
        viewTop = hy + 40;
        viewBottom = bodyBottom;
    }

    /** Rows are the standard height unless their control needs more (a colour wheel). */
    private static float rowHeight(Row row) { return Math.max(ROW, row.control().preferredHeight() + 8); }

    private void drawSections(UiContext base, HubPage current, boolean library, int mouseX, int mouseY, float dt) {
        boolean inView = mouseY >= viewTop && mouseY < viewBottom;
        UiContext ui = new UiContext(base.g(), font, mouseX, mouseY, dt, HubLook.get().accent(current.accent()), open * viewFade, inView);
        float left = cx, width = cw;
        base.g().enableScissor(Math.round(cx - 6), Math.round(viewTop), Math.round(cx + cw + 6), Math.round(viewBottom));
        float y = viewTop - scroll + (1 - viewFade) * 8;
        float start = y;
        if (library) {
            y = cosmeticsLibrary.draw(ui, left, y, width, mouseX, mouseY, inView, viewTop, viewBottom, search.getValue(), cosmeticsFilter, capeSource);
            if (!cosmeticsLibrary.hoverHint.isEmpty()) hint = cosmeticsLibrary.hoverHint;
        }
        headers.clear();
        visibleControls.clear();
        String filter = tab == Tab.SETTINGS || library ? search.getValue().strip().toLowerCase(Locale.ROOT) : "";
        int columns = library || cw < 520 ? 1 : current.id().equals("weather") && cw >= 735 ? 3 : 2;
        float[] columnY = new float[columns];
        java.util.Arrays.fill(columnY, y);
        for (Section section : current.sections()) {
            if (library && !cosmeticsFilter.showsSection(section.title())) continue;
            boolean sectionMatches = section.title().toLowerCase(Locale.ROOT).contains(filter);
            List<Row> rows = section.rows().stream().filter(row -> row.visible().getAsBoolean())
                    .filter(row -> sectionMatches || row.label().toLowerCase(Locale.ROOT).contains(filter)
                            || row.hint().toLowerCase(Locale.ROOT).contains(filter)).toList();
            boolean folded = isFolded(current, section);
            // A switched-off group still shows its header, or its own switch would vanish with its rows.
            if (rows.isEmpty() && !(sectionMatches && section.toggle() != null && folded)) continue;
            boolean fullWidth = rows.stream().anyMatch(row -> row.control() instanceof dev.felle.visuals.ui.control.PresetCards<?>);
            int column = 0;
            for (int i = 1; i < columns; i++) {
                if (columnY[i] < columnY[column]) column = i;
            }
            width = fullWidth ? cw : (cw - (columns - 1) * 10) / columns;
            left = fullWidth ? cx : cx + column * (width + 10);
            y = fullWidth ? tallest(columnY) : columnY[column];
            float cardH = 26;
            if (!folded) for (Row row : rows) cardH += rowHeight(row);
            Glass.gradient(ui.g(), left, y, width, cardH, 8, ui.c(0x22FFFFFF), ui.c(0x0FFFFFFF));
            Glass.outline(ui.g(), left, y, width, cardH, 8, ui.c(0x39FFFFFF), ui.c(0x12FFFFFF));
            if (fullWidth) java.util.Arrays.fill(columnY, y + cardH + 10);
            else columnY[column] = y + cardH + 10;
            y += 8;
            boolean headerOver = inView && mouseX >= left && mouseX < left + width && mouseY >= y - 3 && mouseY < y + 11;
            String heading = (folded ? "+  " : "-  ") + section.title().toUpperCase(Locale.ROOT);
            ui.text(ui.fit(heading, width - (section.toggle() == null ? 8 : 40)), left + 4, y, headerOver ? UiContext.TEXT_DIM : UiContext.TEXT_FAINT);
            if (section.toggle() != null) section.toggle().at(left + width - 32, y - 3, 26, 14).render(ui);
            headers.add(new Header(section, left, y - 3, width));
            if (headerOver && section.toggle() != null && section.toggle().contains(mouseX, mouseY)) hint = "Turn " + section.title().toLowerCase(Locale.ROOT) + " on or off.";
            else if (headerOver) hint = folded ? "Click to show these settings." : "Click to fold these settings away.";
            if (folded) continue;
            float ry = y + 14;
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                float rh = rowHeight(row);
                if (i > 0) ry += rowHeight(rows.get(i - 1));
                boolean over = inView && mouseX >= left && mouseX < left + width && mouseY >= ry && mouseY < ry + rh;
                if (row == pendingRow) {
                    scroll = scrollTarget = Math.max(0, ry - (viewTop - scroll) - 40);
                    pendingRow = null;
                }
                // Long pages such as key bindings have hundreds of rows. Only paint and register
                // controls inside the scissor, but still measure every row for jumps and scrolling.
                if (ry + rh <= viewTop || ry >= viewBottom) continue;
                if (row == flashRow && flash > 0) {
                    flash -= dt;
                    float pulse = Math.min(1, flash) * (0.6f + 0.4f * (float) Math.sin(flash * 9));
                    Glass.rect(ui.g(), left + 3, ry + 1, width - 6, rh - 2, 8, ui.c(Glass.withAlpha(HubLook.get().accent(current.accent()), Math.round(70 * pulse))));
                    Glass.outline(ui.g(), left + 3, ry + 1, width - 6, rh - 2, 8, ui.c(Glass.withAlpha(HubLook.get().accent(current.accent()), Math.round(200 * pulse))), ui.c(Glass.withAlpha(HubLook.get().accent(current.accent()), Math.round(90 * pulse))));
                }
                if (over) {
                    Glass.rect(ui.g(), left + 3, ry + 1, width - 6, rh - 2, 8, ui.c(0x0FFFFFFF));
                    hint = row.hint();
                }
                if (i > 0) Glass.rect(ui.g(), left + 12, ry, width - 24, 1f / Glass.scale(), 0, ui.c(0x14FFFFFF));
                GlassControl control = row.control();
                // A row without a label (a preview strip) uses the full card width.
                boolean wide = row.label().isEmpty();
                float pw = wide ? width - 20 : Math.min(control.preferredWidth(font), width * 0.6f);
                if (!wide) ui.text(ui.fit(row.label(), width - pw - 34), left + 12, ry + (ROW - 8) / 2, UiContext.TEXT);
                visibleControls.add(control);
                control.at(left + width - 10 - pw, ry + (wide ? 4 : 0), pw, wide ? rh - 8 : rh).render(ui);
            }
        }
        contentHeight = tallest(columnY) - start;
        if (contentHeight == 0 && !filter.isEmpty()) ui.text("No matching settings", cx + 8, viewTop + 6, UiContext.TEXT_DIM);
        base.g().disableScissor();
        clampScroll();
        scrollFades(base);
        if (library) cosmeticsLibrary.drawPopup(ui, viewTop, viewBottom);
    }

    private static float tallest(float[] positions) {
        float bottom = positions[0];
        for (float position : positions) bottom = Math.max(bottom, position);
        return bottom;
    }

    private void clampScroll() {
        float max = maxScroll();
        scrollTarget = Math.clamp(scrollTarget, 0, max);
        scroll = Math.clamp(scroll, 0, max);
        if (max == 0) draggingScroll = false;
    }

    private float maxScroll() {
        return Math.max(0, contentHeight - (viewBottom - viewTop));
    }

    private float thumbHeight() {
        float span = viewBottom - viewTop;
        return Math.max(12, span * span / contentHeight);
    }

    private boolean overScrollbar(double x, double y) {
        return maxScroll() > 0 && viewBottom - viewTop > 12
                && hitTest(x, y, cx + cw, viewTop, 8, viewBottom - viewTop);
    }

    private float thumbTop() {
        return viewTop + scroll / maxScroll() * (viewBottom - viewTop - thumbHeight());
    }

    private void dragScrollbar(double mouseY) {
        float travel = viewBottom - viewTop - thumbHeight();
        if (travel > 0) {
            float fraction = Math.clamp(((float) mouseY - viewTop - scrollGrab) / travel, 0f, 1f);
            scroll = scrollTarget = fraction * maxScroll();
        }
    }

    private void scrollFades(UiContext ui) {
        if (maxScroll() > 0 && viewBottom - viewTop > 12) {
            boolean hover = draggingScroll || overScrollbar(ui.mouseX(), ui.mouseY());
            Glass.rect(ui.g(), cx + cw + 3, viewTop, 3, viewBottom - viewTop, 1, ui.c(0x15FFFFFF));
            Glass.rect(ui.g(), cx + cw + 3, thumbTop(), 3, thumbHeight(), 1, ui.c(hover ? 0xC0FFFFFF : 0x70FFFFFF));
        }
        if (scroll > 1) ui.g().fillGradient(Math.round(cx - 6), Math.round(viewTop), Math.round(cx + cw + 6), Math.round(viewTop + 10), ui.c(0x400A0C14), 0);
        if (contentHeight - scroll > viewBottom - viewTop + 1)
            ui.g().fillGradient(Math.round(cx - 6), Math.round(viewBottom - 10), Math.round(cx + cw + 6), Math.round(viewBottom), 0, ui.c(0x400A0C14));
    }

    /** Folded by the user, or switched off with its own switch. */
    private static boolean isFolded(HubPage page, Section section) {
        return !section.enabled().getAsBoolean() || HubUiState.folded(page.id(), section.title());
    }

    private void drawHintBar(UiContext ui) {
        if (hint.isEmpty()) return;
        float y = wy + wh - 19, left = wx + 16, w = ww - 32;
        Glass.rect(ui.g(), left, y - 3, w, 1f / Glass.scale(), 0, ui.c(0x12FFFFFF));
        String text = hint;
        ui.text(ui.fit(text, w), left, y + 2, hint.isEmpty() ? UiContext.TEXT_FAINT : UiContext.TEXT_DIM);
    }

    // ------------------------------------------------------------------ navigation

    private void selectTab(Tab target) {
        if (target == tab) {
            if (tab == Tab.MODULES && detail >= 0) backToGrid();
            return;
        }
        remember();
        tab = target;
        search.setFocused(false);
        updateSearchBox();
        changedView();
    }

    private void selectCategory(HubCategory target) {
        if (target == category && query.isBlank()) return;
        remember();
        category = target;
        if (!query.isBlank()) search.setValue("");
        changedView();
    }

    private void openModule(int index) {
        if (tab == Tab.MODULES && detail == index) return;
        remember();
        tab = Tab.MODULES;
        updateSearchBox();
        detail = index;
        if (!category.contains(pages.get(index))) category = HubCategory.ALL;
        changedView();
    }

    private void backToGrid() {
        remember();
        detail = -1;
        changedView();
    }

    private void updateSearchBox() {
        switchingSearch = true;
        search.setValue(tab == Tab.MODULES ? query : tabQueries.getOrDefault(tab, ""));
        switchingSearch = false;
    }

    private void onSearch(String value) {
        if (switchingSearch) return;
        if (tab != Tab.MODULES) {
            tabQueries.put(tab, value);
            resetResults();
            return;
        }
        if (value.equals(query)) return;
        query = value;
        if (!value.isBlank() && (tab != Tab.MODULES || detail >= 0)) {
            remember();
            tab = Tab.MODULES;
            detail = -1;
            changedView();
        }
        resetResults();
    }

    private void resetResults() {
        layoutReady = false;
        scroll = scrollTarget = 0;
    }

    private void changedView() {
        releaseDrag();
        layoutReady = false;
        viewFade = 0;
        pendingRow = null;
        scroll = scrollTarget = SCROLL.getOrDefault(viewKey(), 0f);
    }

    private String viewKey() {
        return tab + ":" + (tab == Tab.MODULES ? (detail >= 0 ? pages.get(detail).id() : category.name()) : "");
    }

    private void remember() {
        if (pages == null) return;
        SCROLL.put(viewKey(), scrollTarget);
        lastTab = tab;
        lastDetail = detail >= 0 ? pages.get(detail).id() : null;
        lastCategory = category;
    }

    // ------------------------------------------------------------------ input

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!layoutReady) return false;
        if (draggingScroll || draggingPlayerPreview || dragging != null) {
            if (event.button() != dragButton) return false;
            releaseDrag(); // The previous release may have happened outside the window.
        }
        dragButton = event.button();
        double mx = event.x(), my = event.y();
        if (search.visible && search.isMouseOver(mx, my)) return super.mouseClicked(event, doubleClick);
        if (search.isFocused()) {
            search.setFocused(false);
            setFocused(null);
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) return cosmeticsPress(mx, my, true);
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        if (overScrollbar(mx, my)) {
            float offset = (float) my - thumbTop();
            scrollGrab = offset >= 0 && offset < thumbHeight() ? offset : thumbHeight() / 2;
            draggingScroll = true;
            dragScrollbar(my);
            return true;
        }
        for (Hit hit : hits) {
            if (hit.contains(mx, my)) { hit.action().run(); return true; }
        }
        if (tab == Tab.COSMETICS && playerPreviewBounds != null && playerPreviewBounds.contains(mx, my)) {
            HubLook.get().beginGrab();
            draggingPlayerPreview = true;
            playerPreviewLastX = mx;
            playerPreviewLastY = my;
            return true;
        }
        if (my < viewTop || my >= viewBottom) return pressControl(pinnedControls, mx, my) || headerMaster(mx, my);
        ModuleCards.Hit card = cards.at(mx, my);
        if (card != null) {
            HubPage page = pages.get(card.page());
            if (page.master() != null && page.master().contains(mx, my)) return page.master().mouseClicked(mx, my);
            openModule(card.page());
            return true;
        }
        HubPage current = detailPage();
        if (current == null) return false;
        if (cosmeticsPress(mx, my, false)) return true;
        for (Header header : headers) {
            if (mx < header.x() || mx >= header.x() + header.w() || my < header.y() || my >= header.y() + 14) continue;
            Section section = header.section();
            if (section.toggle() != null && section.toggle().contains(mx, my)) return section.toggle().mouseClicked(mx, my);
            HubUiState.toggle(current.id(), section.title());
            return true;
        }
        return pressControl(visibleControls, mx, my);
    }

    private boolean pressControl(List<GlassControl> controls, double mx, double my) {
        for (GlassControl control : controls) {
            if (control.contains(mx, my) && control.mouseClicked(mx, my)) {
                if (layoutReady) dragging = control;
                else control.mouseReleased();
                return true;
            }
        }
        return false;
    }

    private boolean headerMaster(double mx, double my) {
        HubPage current = detailPage();
        if (current != null && current.master() != null && current.master().contains(mx, my)) return current.master().mouseClicked(mx, my);
        return false;
    }

    /** The page whose settings are showing, or null on the module grid. */
    private HubPage detailPage() {
        return switch (tab) {
            case MODULES -> detail >= 0 ? pages.get(detail) : null;
            case COSMETICS -> cosmeticsIndex >= 0 ? pages.get(cosmeticsIndex) : null;
            case SETTINGS -> settingsPage();
        };
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (event.button() != dragButton) return false;
        if (draggingScroll) { dragScrollbar(event.y()); return true; }
        if (draggingPlayerPreview) {
            HubLook look = HubLook.get();
            look.previewYaw = (float) ((look.previewYaw - (event.x() - playerPreviewLastX) * 1.4) % 360 + 360) % 360;
            look.previewPitch = Math.clamp(look.previewPitch + (float) ((event.y() - playerPreviewLastY) * 1.0), -60f, 60f);
            playerPreviewLastX = event.x();
            playerPreviewLastY = event.y();
            return true;
        }
        if (dragging != null) { dragging.mouseDragged(event.x(), event.y()); return true; }
        return super.mouseDragged(event, dx, dy);
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        return (event.button() == dragButton && releaseDrag()) || super.mouseReleased(event);
    }

    private boolean releaseDrag() {
        if (draggingScroll) { draggingScroll = false; return true; }
        if (draggingPlayerPreview) { draggingPlayerPreview = false; HubLook.get().endGrab(); HubLook.save(); return true; }
        if (dragging != null) { dragging.mouseReleased(); dragging = null; return true; }
        return false;
    }

    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (draggingScroll || draggingPlayerPreview || dragging != null) return true;
        if (layoutReady && scrollY != 0 && x >= cx - 6 && x < cx + cw + 8 && y >= viewTop && y < viewBottom) {
            scrollTarget = Math.clamp(scrollTarget - (float) scrollY * 30, 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (search.isFocused()) {
            if (event.key() == InputConstants.KEY_ESCAPE) {
                search.setFocused(false);
                setFocused(null);
                return true;
            }
            return super.keyPressed(event);
        }
        boolean ctrlF = event.key() == InputConstants.KEY_F && event.hasControlDownWithQuirk();
        if (event.key() == InputConstants.KEY_SLASH || ctrlF) {
            focusSearch();
            swallowSlash = !ctrlF;
            return true;
        }
        if (event.key() == InputConstants.KEY_ESCAPE && tab == Tab.MODULES && detail >= 0) {
            backToGrid();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public boolean charTyped(CharacterEvent event) {
        if (swallowSlash && event.codepoint() == '/') {
            swallowSlash = false;
            return true;
        }
        swallowSlash = false;
        return super.charTyped(event);
    }

    private void focusSearch() {
        if (tab == Tab.MODULES && detail >= 0) backToGrid();
        setFocused(search);
        search.setFocused(true);
    }

    /** Dropped images go to capes. */
    @Override public void onFilesDrop(List<java.nio.file.Path> files) {
        for (java.nio.file.Path file : files) dev.felle.visuals.cosmetics.CapeManager.importFile(file);
        selectTab(Tab.COSMETICS);
    }

    /** Types {@code text} into the search box; used by the in-game smoke test. */
    public void searchFor(String text) { search.setValue(text); }

    /** Current page id ("home", "cosmetics", "settings" or the open module); used by the in-game smoke test. */
    public String currentPageId() {
        return switch (tab) {
            case MODULES -> detail >= 0 ? pages.get(detail).id() : "home";
            case COSMETICS -> "cosmetics";
            case SETTINGS -> "settings";
        };
    }

    /**
     * Centre (GUI units) of "nav:i" (page i: the Home tab for 0, else its sidebar row or card), "card:i" (the card of
     * module page i + 1) or "master" from the last frame; used by the in-game smoke test.
     */
    public double[] pointFor(String element) {
        if (element.equals("scrollbar")) {
            if (maxScroll() <= 0 || viewBottom - viewTop <= 12) return new double[] {0, 0};
            return new double[] {cx + cw + 4, thumbTop() + thumbHeight() / 2};
        }
        if (element.equals("master")) {
            GlassControl master = detailPage() != null ? detailPage().master() : null;
            return master == null ? new double[] {0, 0} : new double[] {master.x + master.w / 2, master.y + master.h / 2};
        }
        int index = Integer.parseInt(element.substring(element.indexOf(':') + 1));
        if (element.startsWith("nav") && index == 0) {
            Hit home = hits.stream().filter(h -> h.y() < bodyTop).findFirst().orElse(null);
            return home == null ? new double[] {0, 0} : new double[] {home.x() + home.w() / 2, home.y() + home.h() / 2};
        }
        int page = element.startsWith("card") ? index + 1 : index;
        ModuleCards.Hit card = cards.of(page);
        if (card != null) return new double[] {card.x() + card.w() / 3, card.y() + card.h() / 3};
        return new double[] {0, 0};
    }

    /** A press in the cosmetics list or its open colour wheel; the wheel then takes the drag. */
    private boolean cosmeticsPress(double mx, double my, boolean right) {
        if (tab != Tab.COSMETICS || my < viewTop || my >= viewBottom) return false;
        if (!cosmeticsLibrary.press(mx, my, right)) return false;
        dragging = cosmeticsLibrary.takeDrag();
        return true;
    }

    // ------------------------------------------------------------------ lifecycle

    @Override public void onClose() {
        save();
        minecraft.gui.setScreen(parent);
    }

    @Override public void removed() { remember(); releaseDrag(); layoutReady = false; save(); CosmeticsLibrary.release(); }

    @Override public boolean isPauseScreen() { return false; }

    private static void save() {
        FellesVisualsClient.saveSettings();
        MusicVisualizerClient.saveConfig();
        MenuSettings.save();
    }
}
