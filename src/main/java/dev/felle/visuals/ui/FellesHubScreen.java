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
        MODULES("Mods", "Search modules", Glass.ICON_GRID), COSMETICS("Locker", "Search cosmetics", Glass.ICON_CAPE),
        FRIENDS("Friends", "Search friends", Glass.ICON_FRIENDS), PROFILES("Profiles", "Search modules", Glass.ICON_PROFILES), KEYS("Keys", "Search keys", Glass.ICON_KEYS),
        SETTINGS("Settings", "Search settings", Glass.ICON_GEAR);
        static final Tab[] ALL = values();
        final String label, prompt;
        final net.minecraft.resources.Identifier icon;
        Tab(String label, String prompt, net.minecraft.resources.Identifier icon) {
            this.label = label;
            this.icon = icon;
            this.prompt = prompt;
        }
    }

    static final int BRAND = UiContext.BRAND & 0xFFFFFF;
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
    private int cosmeticsIndex = -1, profilesIndex = -1, keysIndex = -1, fitsIndex = -1;
    /** The locker shows saved outfits instead of the catalog. */
    private boolean lockerFits;
    /** The pages of the Friends tab, in the order of its rail, and the one that is open. */
    private List<HubPage> friendsPages = List.of();
    private int friendsAt;
    private static int lastFriends;
    /** The page whose groups the Settings tab was opened at, until the player goes elsewhere. */
    private String openedAt;
    private Tab tab = Tab.MODULES;
    /** Page index open in the Modules tab, or -1 for the card grid. */
    private int detail = -1;
    private HubCategory category = HubCategory.ALL;
    private String requestedPage;
    private EditBox search;
    private boolean swallowSlash, layoutReady, draggingScroll;
    private float scrollGrab;
    private float open, viewFade = 1, scroll, scrollTarget, contentHeight, closeHover, searchGlow;
    /** Frames drawn since the window was laid out. */
    private int warm;
    private float tabX = Float.NaN, tabW;
    private final float[] tabHover = new float[Tab.ALL.length];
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
        warm = 0;
        if (leaving == this) leaving = null;
        if (pages == null) {
            pages = HubPages.build(this);
            cards = new ModuleCards(pages.size());
            cosmeticsIndex = indexOf("cosmetics");
            profilesIndex = indexOf("interface/profiles");
            keysIndex = indexOf("interface/bindings");
            fitsIndex = indexOf("interface/fits");
            friendsPages = pages.stream().filter(page -> HubPlaces.of(page.id()) == HubPlaces.FRIENDS).toList();
            friendsAt = Math.min(lastFriends, Math.max(0, friendsPages.size() - 1));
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
        else if (target.equals("friends") && !friendsPages.isEmpty()) tab = Tab.FRIENDS;
        else if (indexOf(target) > 0) land(indexOf(target));
        else tab = Tab.MODULES;
        scroll = scrollTarget = SCROLL.getOrDefault(viewKey(), 0f);
    }

    /** Goes to where a page lives: its card's page, its tab, the locker or its groups on the Settings tab. */
    private void land(int index) {
        HubPage page = pages.get(index);
        openedAt = null;
        switch (HubPlaces.of(page.id())) {
            case PROFILES -> tab = Tab.PROFILES;
            case KEYS -> tab = Tab.KEYS;
            case FRIENDS -> {
                tab = Tab.FRIENDS;
                friendsAt = friendsPages.indexOf(page);
            }
            case LOCKER -> {
                tab = Tab.COSMETICS;
                lockerFits = true;
            }
            case SETTINGS -> {
                tab = Tab.SETTINGS;
                openedAt = page.id();
                if (!page.sections().isEmpty() && !page.sections().getFirst().rows().isEmpty()) show(page.sections().getFirst().rows().getFirst());
            }
            default -> {
                tab = Tab.MODULES;
                detail = index;
                if (!category.contains(page)) category = HubCategory.ALL;
            }
        }
    }

    /** Scrolls the open page to {@code row}, unfolds its group and marks it for a moment. */
    private void show(Row row) {
        HubPage current = detailPage();
        if (current == null) return;
        for (Section section : current.sections())
            if (section.rows().contains(row) && HubUiState.folded(current.id(), section.title())) HubUiState.toggle(current.id(), section.title());
        pendingRow = flashRow = row;
        flash = 1.8f;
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
        Motion.backdrop(open);
        if (HubLook.get().blur) extractBlurredBackground(g);
        dim(g);
    }

    /** The game steps back a little, so the window in front of it holds the eye. */
    private void dim(GuiGraphicsExtractor g) {
        g.fillGradient(0, 0, width, height, Glass.fade(0x2405040A, open), Glass.fade(0x5405040A, open));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min(0.25f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        // Building the first page can take longer than the whole opening, so its first frames count as short ones.
        if (warm < 2) {
            warm++;
            dt = Math.min(dt, .034f);
        }
        if (leaving != this) open = Motion.opening(open, dt);
        viewFade = Motion.settle(viewFade, 1, dt, Motion.ARRIVE);
        turn = Motion.settle(turn, 1, dt, Motion.ARRIVE);
        scroll = Glass.approach(scroll, scrollTarget, dt, 18f);
        if (Math.abs(scroll - scrollTarget) < .05f) scroll = scrollTarget;
        layout(dt);
        int accent = accent();
        hits.clear();
        pinnedControls.clear();
        cards.begin();
        hint = "";

        Motion.push(g, wx + ww / 2, wy + wh / 2, open);
        UiContext base = new UiContext(g, font, mouseX, mouseY, dt, accent, open, true);
        drawWindow(base);
        drawTopBar(base, mouseX, mouseY, dt);
        UiContext view = viewFade == 1 ? base : base.withFade(open * viewFade);
        // The locker's previews are released as it closes, so only its window fades out.
        if (leaving != this || tab != Tab.COSMETICS) switch (tab) {
            case MODULES -> {
                if (detail >= 0) drawDetail(base, pages.get(detail), false, mouseX, mouseY, dt);
                else drawGrid(view, mouseX, mouseY);
            }
            case COSMETICS -> drawCosmetics(base, mouseX, mouseY, dt);
            case FRIENDS -> {
                friendsRail(base);
                drawDetail(base, detailPage(), false, mouseX, mouseY, dt);
            }
            case PROFILES, KEYS, SETTINGS -> drawDetail(base, detailPage(), false, mouseX, mouseY, dt);
        }
        layoutReady = true;
        if (getFocused() instanceof EditBox box && !box.visible) setFocused(null);
        if (hint.isEmpty()) hint = cards.hint;
        drawHintBar(base);
        // Vanilla text boxes cannot fade, so they go at once when the window closes.
        if (leaving != this) {
            super.extractRenderState(g, mouseX, mouseY, a);
        }
        g.pose().popMatrix();
    }

    private HubPage settingsPage() {
        if (settingsPage == null) settingsPage = withClientGroups(SettingsPage.create());
        return settingsPage;
    }

    /** The settings of pages that are not modules, as groups of the Settings tab; the rows are the pages' own. */
    private HubPage withClientGroups(HubPage own) {
        List<Section> sections = new ArrayList<>(own.sections());
        int at = Math.min(2, sections.size());
        for (HubPage page : pages) {
            if (HubPlaces.of(page.id()) != HubPlaces.SETTINGS) continue;
            for (int i = 0; i < page.sections().size(); i++) {
                Section section = page.sections().get(i);
                sections.add(at++, i > 0 ? new Section(page.title() + " · " + section.title(), section.toggle(), section.enabled(), section.rows())
                        : page.master() instanceof dev.felle.visuals.ui.control.ToggleControl toggle
                        ? new Section(page.title(), toggle, toggle::value, section.rows()) : new Section(page.title(), section.rows()));
            }
        }
        return new HubPage(own.id(), own.title(), own.subtitle(), own.icon(), own.accent(), own.master(), own.status(), List.copyOf(sections));
    }

    private int accent() {
        return HubLook.get().accent(switch (tab) {
            case MODULES -> detail >= 0 ? pages.get(detail).accent() : BRAND;
            case COSMETICS -> cosmeticsIndex >= 0 ? pages.get(cosmeticsIndex).accent() : BRAND;
            case FRIENDS, PROFILES, KEYS, SETTINGS -> detailPage().accent();
        });
    }

    /** FClient's own color, or the player's: tabs, choices, focus and the pointer's highlights. */
    private static int brand() { return HubLook.get().accent(BRAND); }

    private boolean available(Tab t) {
        return switch (t) {
            case FRIENDS -> !friendsPages.isEmpty();
            case PROFILES -> profilesIndex > 0;
            case KEYS -> keysIndex > 0;
            default -> true;
        };
    }

    /** Draws the list of the Friends tab's pages and leaves the rest of the window to the open one. */
    private void friendsRail(UiContext ui) {}

    /** Opens a page of the Friends tab. What was searched on the last one is over. */
    private void openFriends(int index) {
        if (index == friendsAt) return;
        remember();
        friendsAt = index;
        tabQueries.remove(Tab.FRIENDS);
        updateSearchBox();
        changedView();
    }

    /** What is typed on the Friends tab; its lists look for names themselves. */
    String friendsQuery() { return tabQueries.getOrDefault(Tab.FRIENDS, ""); }

    /** Whether typing narrows the open page down to the settings that match. */
    private boolean filtersRows() { return tab == Tab.SETTINGS || tab == Tab.FRIENDS && detailPage().id().equals("friends/privacy"); }

    /** The locker's catalog is open, rather than its saved outfits. */
    private boolean library() { return tab == Tab.COSMETICS && !lockerFits; }

    /** Typing in these tabs searches all modules; the others search themselves. */
    private boolean findsModules() { return tab == Tab.MODULES || tab == Tab.PROFILES; }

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

        Tab[] all = java.util.Arrays.stream(Tab.ALL).filter(this::available).toArray(Tab[]::new);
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
        boolean over = hitTest(ui.mouseX(), ui.mouseY(), x, y, w, 18);
        searchGlow = Motion.settle(searchGlow, search.isFocused() ? 1 : over ? .35f : 0, ui.dt(), Motion.HOVER);
        int lit = brand() | 0xFF000000;
        if (searchGlow > .5f) Glass.glow(ui.g(), x, y, w, 18, 5, ui.c(Glass.withAlpha(lit, Math.round(60 * searchGlow))));
        Glass.rect(ui.g(), x, y, w, 18, 5, ui.c(0x8C08080F));
        Glass.outline(ui.g(), x, y, w, 18, 5, ui.c(Glass.lerp(0x34FFFFFF, Glass.withAlpha(lit, 0xD0), searchGlow)), ui.c(Glass.lerp(0x16FFFFFF, Glass.withAlpha(lit, 0x80), searchGlow)));
        Glass.image(ui.g(), Glass.ICON_SEARCH, x + 7, y + 5, 8, 8, ui.c(Glass.lerp(UiContext.TEXT_DIM, UiContext.TEXT, searchGlow)));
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
        if (over) hint = "Focus search with / or Ctrl+F.";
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
            if (!searchable(index) || pages.get(index).sectionsReady()) continue;
            pages.get(index).prepareSections();
            if (System.nanoTime() - start >= 1_000_000L) break;
        }
        return nextSearchPage >= pages.size();
    }

    /** Whether a page is a module with a card. Cosmetics, profiles, keys and other client pages have places of their own. */
    private boolean listed(int index) { return searchable(index) && HubPlaces.of(pages.get(index).id()) == HubPlaces.GRID; }

    /** Settings are found wherever their page lives. */
    private boolean searchable(int index) { return index > 0 && index != cosmeticsIndex; }

    /** A page or window that is not a module, offered above the cards when a search names it. */
    private record Place(String label, String about, net.minecraft.resources.Identifier icon, String words, Runnable open) {}

    private List<Place> places;
    private List<Place> found = List.of();
    private String foundFor = "";
    private boolean foundExactly;
    private float placesHeight;

    private List<Place> places() {
        if (places != null) return places;
        List<Place> all = new ArrayList<>();
        for (int i = 1; i < pages.size(); i++) {
            HubPage page = pages.get(i);
            int index = i;
            if (searchable(i) && HubPlaces.of(page.id()) != HubPlaces.GRID)
                all.add(new Place(page.title(), page.subtitle(), page.icon(), HubPlaces.words(page.id()), () -> openModule(index)));
        }
        all.add(new Place("HUD Editor", "Move and restyle what is on screen", Glass.ICON_LAYOUT, "hud editor|edit hud|hud|arrange widgets|move hud", this::editHud));
        all.add(new Place("Locker", "Capes, wings, hats and auras", Glass.ICON_CAPE, "locker|cosmetics|capes|wings|headwear|auras", () -> {
            lockerFits = false;
            selectTab(Tab.COSMETICS);
        }));
        all.add(new Place("Settings", "Appearance, motion and main menu", Glass.ICON_GEAR,
                "settings|options|appearance|reduced motion|accent color|main menu|menu background|window size", () -> selectTab(Tab.SETTINGS)));
        return places = List.copyOf(all);
    }

    /** The places {@code text} names, the best first; worked out once per search. */
    private List<Place> placesFor(String text) {
        if (text.equals(foundFor)) return found;
        foundFor = text;
        String needle = text.toLowerCase(Locale.ROOT);
        List<Place> exact = new ArrayList<>(), near = new ArrayList<>();
        for (Place place : places()) {
            int match = HubPlaces.match(place.words(), needle);
            if (match == 2) exact.add(place);
            else if (match == 1) near.add(place);
        }
        foundExactly = !exact.isEmpty();
        exact.addAll(near);
        return found = exact.size() > 4 ? List.copyOf(exact.subList(0, 4)) : List.copyOf(exact);
    }

    /** Leaves the search behind and goes to {@code place}. */
    private void go(Place place) {
        search.setFocused(false);
        setFocused(null);
        query = "";
        updateSearchBox();
        place.open().run();
    }

    private float drawPlaces(UiContext ui, List<Place> list, float y) {
        ui.text("GO TO", cx + 2, y, UiContext.TEXT_DIM);
        y += 12;
        float rowH = 24;
        for (int i = 0; i < list.size(); i++) {
            Place place = list.get(i);
            float ry = y + i * (rowH + 3);
            boolean over = ui.interactive() && hitTest(ui.mouseX(), ui.mouseY(), cx, ry, cw, rowH);
            int lit = brand() | 0xFF000000;
            ui.card(cx, ry, cw, rowH);
            Glass.rect(ui.g(), cx, ry, cw, rowH, UiContext.CARD_RADIUS, ui.c(Glass.withAlpha(lit, over ? 0x3C : 0x1E)));
            if (place == keyFocus) focusRing(ui, cx + 1, ry + 1, cw - 2, rowH - 2);
            Glass.image(ui.g(), place.icon(), cx + 9, ry + 6, 12, 12, ui.c(lit));
            ui.text(place.label(), cx + 28, ry + 8, UiContext.TEXT);
            float at = cx + 28 + font.width(place.label()) + 10;
            if (at + font.width(place.about()) < cx + cw - 24) ui.text(place.about(), at, ry + 8, UiContext.TEXT_DIM);
            Glass.image(ui.g(), Glass.ICON_RIGHT, cx + cw - 18, ry + 7, 9, 9, ui.c(over ? UiContext.TEXT : UiContext.TEXT_DIM));
            float top = Math.max(ry, viewTop), bottom = Math.min(ry + rowH, viewBottom);
            if (bottom > top) hits.add(new Hit(cx, top, cw, bottom - top, () -> go(place)));
            if (over) hint = place.about() + ".";
        }
        return y + list.size() * (rowH + 3) + 7;
    }

    private void editHud() { minecraft.gui.setScreen(new dev.felle.visuals.uilab.hud.HudEditorScreen(this)); }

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
        List<Place> named = q.isEmpty() ? List.of() : placesFor(q);
        if (!named.isEmpty()) y = drawPlaces(inner, named, y);
        placesHeight = y - start;
        if (!shown.isEmpty()) y += cards.draw(inner, pages, shown, cx, y, cw, viewTop, viewBottom, viewFade) + 14;
        if (keyFocus instanceof Integer page) {
            ModuleCards.Hit card = cards.of(page);
            if (card != null) focusRing(ui, card.x() + 1, card.y() + 1, card.w() - 2, card.h() - 2);
        }
        gridShown = shown;
        if (!settings.isEmpty()) y = drawSettingHits(inner, settings, y, mouseX, mouseY);
        contentHeight = y - start + 6;
        if (!q.isEmpty() && nextSearchPage < pages.size()) {
            if (shown.isEmpty() && named.isEmpty()) ui.centered("Searching settings…", cx + cw / 2, viewTop + 40, UiContext.TEXT_DIM);
            else if (hint.isEmpty()) hint = "Searching settings…";
        } else if (shown.isEmpty() && settings.isEmpty() && named.isEmpty()) {
            if (q.isEmpty()) drawEmpty(ui, "No modules match these filters", "Every module here is hidden by a filter.", "Show all", this::showAll);
            else drawEmpty(ui, "Nothing matches \"" + q + "\"", "Try a shorter word, or clear the search.", "Clear search", CLEAR_SEARCH);
        }
        ui.g().disableScissor();
        clampScroll();
        scrollFades(ui);
    }

    /** Clears whatever filters the grid has. */
    private void showAll() { resetResults(); }

    /** One setting found by search: which module, which group, which row. */
    private record SettingHit(int page, Section section, Row row) {
        boolean visible() { return section.enabled().getAsBoolean() && row.visible().getAsBoolean(); }
    }

    /** Settings whose name (first) or description (after) contains {@code q}. */
    private List<SettingHit> settingMatches(String q) {
        String needle = q.toLowerCase(Locale.ROOT);
        List<SettingHit> byName = new ArrayList<>(), byHint = new ArrayList<>();
        for (int i = 1; i < pages.size(); i++) {
            if (!searchable(i)) continue;
            // The other Friends pages hold players, not settings.
            if (HubPlaces.of(pages.get(i).id()) == HubPlaces.FRIENDS && !pages.get(i).id().equals("friends/privacy")) continue;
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
        ui.text("SETTINGS", cx + 2, y, UiContext.TEXT_DIM);
        y += 13;
        float rowH = 22;
        ui.card(cx, y, cw, found.size() * rowH + 4);
        y += 2;
        for (int i = 0; i < found.size(); i++) {
            SettingHit hit = found.get(i);
            HubPage page = pages.get(hit.page());
            float ry = y + i * rowH;
            if (ry + rowH < viewTop || ry > viewBottom) continue;
            boolean over = ui.interactive() && hitTest(mouseX, mouseY, cx, ry, cw, rowH) && mouseY >= viewTop && mouseY < viewBottom;
            if (over) {
                Glass.rect(ui.g(), cx + 3, ry + 1, cw - 6, rowH - 2, UiContext.BUTTON_RADIUS, ui.c(0x14FFFFFF));
                hint = hit.row().hint();
            }
            if (i > 0) Glass.rect(ui.g(), cx + 12, ry, cw - 24, 1f / Glass.scale(), 0, ui.c(0x12FFFFFF));
            Glass.image(ui.g(), page.icon(), cx + 10, ry + 4, 14, 14, ui.c(0xFF000000 | page.accent()));
            String path = page.title() + "  ›  " + hit.section().title();
            float pathW = font.width(path);
            String label = hit.row().label().isBlank() ? hit.row().hint() : hit.row().label();
            if (font.width(label) + pathW + 66 <= cw) {
                ui.text(label, cx + 32, ry + 7, UiContext.TEXT);
                ui.text(path, cx + cw - 26 - pathW, ry + 7, UiContext.TEXT_FAINT);
            } else {
                // Too narrow for both side by side: where it lives goes under what it is.
                ui.text(ui.fit(label, cw - 58), cx + 32, ry + 2, UiContext.TEXT);
                if (pathW > cw - 58) path = page.title();
                ui.text(ui.fit(path, cw - 58), cx + 32, ry + 11, UiContext.TEXT_FAINT);
            }
            Glass.image(ui.g(), Glass.ICON_RIGHT, cx + cw - 18, ry + 6, 9, 9, ui.c(over ? UiContext.TEXT : UiContext.TEXT_FAINT));
            float top = Math.max(ry, viewTop), bottom = Math.min(ry + rowH, viewBottom);
            if (bottom > top) hits.add(new Hit(cx, top, cw, bottom - top, () -> jumpTo(hit)));
        }
        return y + found.size() * rowH + 2;
    }

    /** Opens the setting's module, unfolds its group and scrolls the row into view with a brief highlight. */
    private void jumpTo(SettingHit hit) {
        openModule(hit.page());
        show(hit.row());
    }

    /** A page's title, half as large again where it fits, always on whole pixels; {@code y} is the middle of the line. */
    private void heading(UiContext ui, String text, float x, float y, float room) {
        float pixel = Glass.scale(), size = Math.max(1, (float) Math.floor(Math.min(1.5f, room / Math.max(1, font.width(text))) * pixel) / pixel);
        ui.g().pose().pushMatrix();
        ui.g().pose().translate(Math.round(x), Math.round(y - 4 * size));
        ui.g().pose().scale(size, size);
        ui.text(size == 1 ? ui.fit(text, room) : text, 0, 0, UiContext.TEXT);
        ui.g().pose().popMatrix();
    }

    /** Points right while a group is folded and down when it is open. */
    private static void chevron(UiContext ui, float centerX, float centerY, float down, int color) {
        ui.g().pose().pushMatrix();
        ui.g().pose().translate(centerX, centerY);
        ui.g().pose().rotate((float) Math.PI / 2 * down);
        Glass.image(ui.g(), Glass.ICON_RIGHT, -4, -4, 8, 8, ui.c(color));
        ui.g().pose().popMatrix();
    }

    // ---- cosmetics

    private void drawCosmetics(UiContext base, int mouseX, int mouseY, float dt) {
        float filterX = cx;
        float filterY = bodyTop;
        for (CosmeticsLibrary.Filter filter : CosmeticsLibrary.Filter.values()) {
            if (filter == CosmeticsLibrary.Filter.BADGES && !dev.felle.visuals.cosmetics.NameBadges.available()) continue;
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
        base.text(cosmeticsFilter.catalog() && !lockerFits ? "Catalog" : lockerFits ? "Saved outfits" : cosmeticsFilter.label,
                cx + 2, bodyTop, UiContext.TEXT_DIM);
        bodyTop += 14;
        HubLook look = HubLook.get();
        float controlsY = bodyBottom - 48;
        base.card(px, bodyTop, pw, bodyBottom - bodyTop);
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
        base.text(TILES[Math.clamp(look.cosmeticsPerRow, 2, 8)], px + 7, rowY + 5, UiContext.TEXT_DIM);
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
        if (library() && cosmeticsFilter == CosmeticsLibrary.Filter.CAPES) {
            float x = cx;
            for (var source : CosmeticsLibrary.CapeSource.values()) {
                float w = font.width(source.label) + 12;
                if (x + w > cx + cw && x > cx) { x = cx; viewTop += 20; }
                cosmeticsChip(base, source.label, x, viewTop, w, capeSource == source, () -> {
                    capeSource = source;
                    scroll = scrollTarget = 0;
                    viewFade = 0;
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
        boolean showCloth = library() && cosmeticsFilter == CosmeticsLibrary.Filter.CAPES && !FellesVisualsClient.settings().hideCapes
                && !clothShortcuts.isEmpty() && cw >= 300 && viewBottom - viewTop >= 150 && search.getValue().isBlank();
        if (showCloth) viewBottom -= 47;
        if (lockerFits) drawSections(base, pages.get(fitsIndex), false, mouseX, mouseY, dt);
        else if (cosmeticsIndex >= 0) drawSections(base, pages.get(cosmeticsIndex), true, mouseX, mouseY, dt);
        if (showCloth) drawClothShortcuts(base);
    }

    private void drawClothShortcuts(UiContext ui) {
        float top = viewBottom + 5;
        ui.card(cx, top, cw, bodyBottom - top);
        ui.text("Cloth physics", cx + 7, top + 5, UiContext.TEXT_DIM);
        float x = cx + 7, width = (cw - 14) / clothShortcuts.size();
        for (Row row : clothShortcuts) {
            if (row.visible().getAsBoolean()) {
                ui.text(ui.fit(clothLabel(row.label(), width - 5), width - 5), x, top + 17, UiContext.TEXT);
                GlassControl control = row.control();
                control.at(x, top + 27, Math.min(width - 5, control.preferredWidth(font)), 12).render(ui);
                pinnedControls.add(control);
                if (control.contains(ui.mouseX(), ui.mouseY())) hint = row.hint();
            }
            x += width;
        }
    }

    /** The first or last word says enough where four settings share a narrow strip. */
    private String clothLabel(String label, float width) {
        if (font.width(label) <= width) return label;
        return switch (label) {
            case "Cloth cloak" -> "Cloth";
            case "Fabric weight" -> "Weight";
            case "Wind response" -> "Wind";
            default -> label;
        };
    }

    private void cosmeticsChip(UiContext ui, String label, float x, float y, float w, boolean selected, Runnable action) {
        int lit = brand() | 0xFF000000;
        boolean over = hitTest(ui.mouseX(), ui.mouseY(), x, y, w, 17);
        Glass.rect(ui.g(), x, y, w, 17, 5, ui.c(selected ? Glass.withAlpha(lit, 0x4C) : over ? 0x30FFFFFF : 0x18FFFFFF));
        Glass.outline(ui.g(), x, y, w, 17, 5, ui.c(selected ? Glass.withAlpha(lit, 0xD0) : 0x34FFFFFF), ui.c(selected ? Glass.withAlpha(lit, 0x70) : 0x14FFFFFF));
        ui.centered(label, x + w / 2, y + 4, selected ? UiContext.TEXT : UiContext.TEXT_DIM);
        hits.add(new Hit(x, y, w, 17, action));
    }

    private static final String[] TILES = {"", "", "Per row: 2", "Per row: 3", "Per row: 4", "Per row: 5", "Per row: 6", "Per row: 7", "Per row: 8"};
    private final ButtonControl fewer = new ButtonControl("-", false, () -> {}), more = new ButtonControl("+", false, () -> {});

    private void cosmeticsButton(UiContext ui, String label, float x, float y, float width, Runnable action) {
        ButtonControl button = label.equals("-") ? fewer : more;
        button.at(x, y, width, 18).render(ui);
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
        if (tab == Tab.MODULES) {
            boolean over = hitTest(mouseX, mouseY, x, hy, 20, 20);
            Glass.rect(ui.g(), x, hy + 1, 18, 18, 5, ui.c(over ? 0x38FFFFFF : 0x18FFFFFF));
            Glass.outline(ui.g(), x, hy + 1, 18, 18, 5, ui.c(over ? 0x80FFFFFF : 0x34FFFFFF), ui.c(0x14FFFFFF));
            Glass.image(ui.g(), Glass.ICON_BACK, x + 4, hy + 5, 10, 10, ui.c(over ? UiContext.TEXT : UiContext.TEXT_DIM));
            hits.add(new Hit(x, hy, 20, 20, this::backToGrid));
            if (over) hint = "Back to all modules · Esc";
            x += 26;
        }
        String title = current.title();
        float textWidth = cx + cw - x - (current.master() == null ? 0 : 38);
        heading(ui, title, x, hy + 10, textWidth - 4);
        if (current.master() != null) {
            current.master().at(cx + cw - 26, hy + 4, 26, 14).render(ui);
            if (current.master().contains(mouseX, mouseY)) hint = "Turn the whole module on or off.";
        }
        // The description may take three lines. The status follows it, or gets a line once it no longer fits;
        // it then stays there, so a changing number never moves the page.
        String about = current.subtitle(), status = current.status().get();
        float ly = hy + 24, end = 0;
        for (String line : TextLines.of(font, about, cw, 3)) {
            ui.text(line, cx, ly, UiContext.TEXT_DIM);
            end = font.width(line);
            ly += 10;
        }
        if (statusPage != current || statusWidth != cw) { statusPage = current; statusWidth = cw; statusBelow = false; }
        if (!status.isEmpty()) {
            if (end + 14 + font.width(status) > cw) statusBelow = true;
            if (statusBelow) {
                ui.text(ui.fit(status, cw), cx, ly, UiContext.TEXT);
                ly += 10;
            } else {
                Glass.circle(ui.g(), cx + end + 7, ly - 6, 1, ui.c(UiContext.TEXT_DIM));
                ui.text(status, cx + end + 14, ly - 10, UiContext.TEXT);
            }
        }
        Glass.rect(ui.g(), cx, ly + 3, cw, 1f / Glass.scale(), 0, ui.c(0x26FFFFFF));
        viewTop = ly + 11;
        viewBottom = bodyBottom;
    }

    private HubPage statusPage;
    private float statusWidth;
    private boolean statusBelow;

    /** How a row's label and control share the card; kept until the width, the font or the control's size changes. */
    private static final class RowFit {
        float width = -1, preferred, control;
        int font;
        boolean changed, stacked;
        String[] label;
    }

    private final Map<Row, RowFit> rowFits = new java.util.IdentityHashMap<>();

    /** Whether the row is offered its own reset button. */
    private static boolean changed(GlassControl control) { return false; }

    /** Why a listed setting cannot do anything yet, or null when it can. */
    private static String unavailable(Row row) { return null; }

    /**
     * The label comes first: the control gives up its spare width, then the label takes two lines, and only then
     * does the control move to a line of its own. Rows out of view reuse what was worked out before.
     */
    private RowFit fit(Row row, float width, boolean live) {
        RowFit fit = rowFits.computeIfAbsent(row, key -> new RowFit());
        int revision = TextLines.revision(font);
        if (!live && fit.width == width && fit.font == revision) return fit;
        GlassControl control = row.control();
        float preferred = control.preferredWidth(font);
        boolean changed = changed(control);
        if (fit.width == width && fit.font == revision && fit.preferred == preferred && fit.changed == changed) return fit;
        fit.width = width;
        fit.font = revision;
        fit.preferred = preferred;
        fit.changed = changed;
        fit.stacked = false;
        if (row.label().isEmpty()) {
            fit.control = width - 20;
            return fit;
        }
        float space = width - 34 - (changed ? 42 : 0), label = font.width(row.label());
        float least = Math.min(preferred, control.minimumWidth(font));
        fit.control = Math.max(least, Math.min(preferred, space - label));
        int lines = 1;
        if (label > space - fit.control) {
            lines = 2;
            // Two lines of label leave the control more of the width it asked for.
            fit.control = Math.max(least, Math.min(preferred, space - label * .6f - 8));
            if (!TextLines.fits(font, row.label(), space - fit.control, 2)) fit.control = least;
            if (!TextLines.fits(font, row.label(), space - fit.control, 2)) {
                fit.stacked = true;
                fit.control = Math.min(preferred, width - 22);
            }
        }
        fit.label = TextLines.of(font, row.label(), fit.stacked ? width - 24 - (changed ? 42 : 0) : space - fit.control, fit.stacked ? 1 : lines);
        return fit;
    }

    /** Rows are the standard height unless their control needs more (a colour wheel). */
    private float rowHeight(Row row, float width) {
        return Math.max(ROW, row.control().preferredHeight(font, width - 20) + 8) + (fit(row, width, false).stacked ? 13 : 0);
    }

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
        Row hovered = null;
        visibleControls.clear();
        String filter = filtersRows() || library ? search.getValue().strip().toLowerCase(Locale.ROOT) : "";
        int columns = library || cw < 520 || tab == Tab.FRIENDS ? 1 : current.id().equals("weather") && cw >= 735 ? 3 : 2;
        float[] columnY = new float[columns];
        java.util.Arrays.fill(columnY, y);
        for (Section section : current.sections()) {
            if (library && !cosmeticsFilter.showsSection(section.title())) continue;
            // A group without a title stands on its own: no heading, nothing to fold, and always there.
            boolean bare = section.title().isEmpty();
            boolean sectionMatches = bare || section.title().toLowerCase(Locale.ROOT).contains(filter);
            List<Row> rows = section.rows().stream().filter(row -> row.visible().getAsBoolean())
                    .filter(row -> sectionMatches || row.label().toLowerCase(Locale.ROOT).contains(filter)
                            || row.hint().toLowerCase(Locale.ROOT).contains(filter)).toList();
            boolean folded = isFolded(current, section);
            // A switched-off group still shows its header, or its own switch would vanish with its rows.
            if (rows.isEmpty() && !(sectionMatches && section.toggle() != null && folded)) continue;
            // A group that was just folded or unfolded glides to its new height; its rows show as far as they fit.
            float shown = section == turning ? folded ? 1 - turn : turn : folded ? 0 : 1;
            boolean fullWidth = rows.stream().anyMatch(row -> row.control() instanceof dev.felle.visuals.ui.control.PresetCards<?>);
            int column = 0;
            for (int i = 1; i < columns; i++) {
                if (columnY[i] < columnY[column]) column = i;
            }
            width = fullWidth ? cw : (cw - (columns - 1) * 10) / columns;
            left = fullWidth ? cx : cx + column * (width + 10);
            y = fullWidth ? tallest(columnY) : columnY[column];
            float cardH = bare ? 8 : 26;
            if (shown > 0) for (Row row : rows) cardH += rowHeight(row, width) * shown;
            if (folded && pendingRow != null && section.rows().contains(pendingRow)) {
                // Switched off, so the setting itself cannot show; its group's switch can.
                scroll = scrollTarget = Math.max(0, y - (viewTop - scroll) - 20);
                pendingRow = null;
            }
            ui.card(left, y, width, cardH);
            float cardBottom = y + cardH;
            if (fullWidth) java.util.Arrays.fill(columnY, y + cardH + 10);
            else columnY[column] = y + cardH + 10;
            y += bare ? -10 : 8;
            boolean headerOver = !bare && inView && mouseX >= left && mouseX < left + width && mouseY >= y - 3 && mouseY < y + 11;
            if (revealFocus && section == keyFocus) {
                if (y < viewTop + 6 || y > viewBottom - 40) scrollTarget = Math.max(0, scroll + y - viewTop - 20);
                revealFocus = false;
            }
            int titleColor = headerOver ? 0xFFFFFFFF : 0xFFE4E5EE;
            if (!bare) {
                chevron(ui, left + 11, y + 4, shown, headerOver ? UiContext.TEXT : UiContext.TEXT_DIM);
                ui.text(ui.fit(section.title(), width - (section.toggle() == null ? 26 : 58)), left + 20, y, titleColor);
            }
            if (section == keyFocus) focusRing(ui, left + 1, y - 4, width - 2, 15);
            if (section.toggle() != null) section.toggle().at(left + width - 32, y - 3, 26, 14).render(ui);
            if (!bare) headers.add(new Header(section, left, y - 3, width));
            if (headerOver && section.toggle() != null && section.toggle().contains(mouseX, mouseY)) hint = "Turn " + section.title().toLowerCase(Locale.ROOT) + " on or off.";
            else if (headerOver) hint = folded ? "Click to show these settings." : "Click to fold these settings away.";
            if (shown == 0) continue;
            float ry = y + 14;
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                float rh = rowHeight(row, width);
                if (i > 0) ry += rowHeight(rows.get(i - 1), width);
                boolean over = inView && mouseX >= left && mouseX < left + width && mouseY >= ry && mouseY < ry + rh;
                if (row == pendingRow) {
                    scroll = scrollTarget = Math.max(0, ry - (viewTop - scroll) - 40);
                    pendingRow = null;
                }
                if (revealFocus && row == keyFocus) {
                    float room = Math.min(40, (viewBottom - viewTop - rh) / 2);
                    if (ry < viewTop + room) scrollTarget = Math.max(0, scroll + ry - viewTop - room);
                    else if (ry + rh > viewBottom - room) scrollTarget = scroll + ry + rh - viewBottom + room;
                    revealFocus = false;
                }
                // Long pages such as key bindings have hundreds of rows. Only paint and register
                // controls inside the scissor, but still measure every row for jumps and scrolling.
                if (ry + rh <= viewTop || ry >= viewBottom) continue;
                if (shown < 1 && ry + rh > cardBottom) continue;
                if (row == flashRow && flash > 0) {
                    flash -= dt;
                    float pulse = Math.min(1, flash) * (Motion.reduced() ? .8f : 0.6f + 0.4f * (float) Math.sin(flash * 9));
                    Glass.rect(ui.g(), left + 3, ry + 1, width - 6, rh - 2, UiContext.BUTTON_RADIUS, ui.c(Glass.withAlpha(HubLook.get().accent(current.accent()), Math.round(70 * pulse))));
                    Glass.outline(ui.g(), left + 3, ry + 1, width - 6, rh - 2, UiContext.BUTTON_RADIUS, ui.c(Glass.withAlpha(HubLook.get().accent(current.accent()), Math.round(200 * pulse))), ui.c(Glass.withAlpha(HubLook.get().accent(current.accent()), Math.round(90 * pulse))));
                }
                if (over || row == keyFocus) {
                    if (over) hovered = row;
                    if (row != hoverRow && over) {
                        hoverRow = row;
                        hoverGlow = 0;
                    }
                    if (row == hoverRow) hoverGlow = Motion.settle(hoverGlow, 1, dt, Motion.HOVER);
                    int alpha = Math.round(0x15 * (row == hoverRow ? hoverGlow : 1));
                    Glass.rect(ui.g(), left + 3, ry + 1, width - 6, rh - 2, UiContext.BUTTON_RADIUS, ui.c(Glass.withAlpha(0xFFFFFF, alpha)));
                    hint = row.hint();
                }
                if (i > 0) Glass.rect(ui.g(), left + 12, ry, width - 24, 1f / Glass.scale(), 0, ui.c(0x14FFFFFF));
                GlassControl control = row.control();
                // A row without a label (a preview strip) uses the full card width.
                boolean wide = row.label().isEmpty();
                control.focused = row == keyFocus;
                RowFit fit = fit(row, width, true);
                float pw = fit.control, controlY = fit.stacked ? ry + 11 : ry, controlH = fit.stacked ? rh - 11 : rh;
                if (row == keyFocus) focusRing(ui, left + 2, ry + 1, width - 4, rh - 2);
                String missing = unavailable(row);
                if (missing != null) {
                    if (over || row == keyFocus) hint = missing;
                    rowLabel(ui, fit, left + 12, ry, UiContext.TEXT_FAINT);
                    control.at(left + width - 10 - pw, controlY, pw, controlH).render(ui.withFade(ui.fade() * UiContext.UNAVAILABLE));
                    continue;
                }
                if (!wide) rowLabel(ui, fit, left + 12, ry, UiContext.TEXT);
                visibleControls.add(control);
                control.at(left + width - 10 - pw, controlY + (wide ? 4 : 0), pw, wide ? rh - 8 : controlH).render(ui);
                if ((over || row == keyFocus) && !control.hint().isEmpty()) hint = control.hint();
            }
        }
        if (hovered == null) hoverRow = null;
        contentHeight = tallest(columnY) - start;
        if (contentHeight == 0 && (!filter.isEmpty() || tab == Tab.KEYS && !keyQuery.isEmpty()))
            drawEmpty(base, "No settings match", "Try a shorter word, or clear the search.", "Clear search", CLEAR_SEARCH);
        base.g().disableScissor();
        clampScroll();
        scrollFades(base);
        if (library) cosmeticsLibrary.drawPopup(ui, viewTop, viewBottom);
    }

    private static void rowLabel(UiContext ui, RowFit fit, float x, float y, int color) {
        float ly = fit.stacked ? y + 4 : y + ROW / 2 - (fit.label.length > 1 ? 9 : 4);
        for (String line : fit.label) {
            ui.text(line, x, ly, color);
            ly += 9;
        }
    }

    /** The row under the pointer, and how far its highlight has come up. */
    private Row hoverRow;
    private float hoverGlow;
    /** The group that was folded or unfolded last, and how far it has got. */
    private Section turning;
    private float turn = 1;

    private void fold(HubPage page, Section section) {
        HubUiState.toggle(page.id(), section.title());
        turning = section;
        turn = 0;
    }

    private static void focusRing(UiContext ui, float x, float y, float w, float h) {
        int color = brand() | 0xFF000000;
        Glass.outline(ui.g(), x, y, w, h, UiContext.BUTTON_RADIUS, ui.c(color), ui.c(color));
    }

    private final Runnable CLEAR_SEARCH = () -> search.setValue("");
    private ButtonControl emptyButton;
    private String emptyLabel = "";

    /** What an empty page says, why it is empty, and the way out. */
    private void drawEmpty(UiContext ui, String title, String why, String label, Runnable action) {
        float center = cx + cw / 2, y = viewTop + Math.clamp((viewBottom - viewTop - 74) / 3, 6, 60);
        Glass.image(ui.g(), Glass.ICON_SEARCH, center - 8, y, 16, 16, ui.c(UiContext.TEXT_FAINT));
        y += 22;
        for (String line : TextLines.of(font, title, cw - 16, 2)) { ui.centered(line, center, y, UiContext.TEXT); y += 10; }
        y += 2;
        for (String line : TextLines.of(font, why, cw - 16, 2)) { ui.centered(line, center, y, UiContext.TEXT_DIM); y += 10; }
        if (!label.equals(emptyLabel)) {
            emptyLabel = label;
            emptyButton = new ButtonControl(label, false, () -> {});
        }
        float w = emptyButton.preferredWidth(font);
        if (y + 22 > viewBottom) return;
        emptyButton.at(center - w / 2, y + 4, w, 16).render(ui);
        hits.add(new Hit(center - w / 2, y + 4, w, 16, action));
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
            Glass.rect(ui.g(), cx + cw + 3, viewTop, 3, viewBottom - viewTop, 1, ui.c(0x12FFFFFF));
            Glass.rect(ui.g(), cx + cw + 3, thumbTop(), 3, thumbHeight(), 1, ui.c(draggingScroll ? brand() | 0xFF000000 : hover ? 0xC0FFFFFF : 0x60FFFFFF));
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
        HintBar.draw(ui, hint, left, y + 2, w);
    }

    // ------------------------------------------------------------------ navigation

    private void selectTab(Tab target) {
        if (target == tab) {
            if (tab == Tab.MODULES && detail >= 0) backToGrid();
            return;
        }
        remember();
        tab = target;
        openedAt = null;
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

    /** Follows a link from one page to another. */
    static void openPage(String id) {
        if (net.minecraft.client.Minecraft.getInstance().gui.screen() instanceof FellesHubScreen hub && hub.indexOf(id) >= 0) hub.openModule(hub.indexOf(id));
    }

    private void openModule(int index) {
        HubPlaces place = HubPlaces.of(pages.get(index).id());
        if (place != HubPlaces.GRID && place != HubPlaces.NESTED) {
            remember();
            changedView();
            land(index);
            updateSearchBox();
            if (openedAt == null) scroll = scrollTarget = SCROLL.getOrDefault(viewKey(), 0f);
            return;
        }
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
        search.setValue(findsModules() ? query : tabQueries.getOrDefault(tab, ""));
        switchingSearch = false;
    }

    private void onSearch(String value) {
        if (switchingSearch) return;
        if (!findsModules()) {
            tabQueries.put(tab, value);
            if (tab == Tab.KEYS) keyQuery = value.strip().toLowerCase(Locale.ROOT);
            // Saved outfits are few; what is typed here looks through the catalog.
            if (lockerFits && !value.isBlank()) lockerFits = false;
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
        cards.refresh();
        turning = null;
        pendingRow = null;
        keyFocus = null;
        scroll = scrollTarget = SCROLL.getOrDefault(viewKey(), 0f);
    }

    private String viewKey() {
        return tab + ":" + (tab == Tab.MODULES ? (detail >= 0 ? pages.get(detail).id() : category.name()) : tab == Tab.FRIENDS ? friendsPages.get(friendsAt).id() : lockerFits && tab == Tab.COSMETICS ? "fits" : "");
    }

    private void remember() {
        if (pages == null) return;
        SCROLL.put(viewKey(), scrollTarget);
        if (tab == Tab.MODULES && detail >= 0) {
            boolean changed = false;
            for (Section section : pages.get(detail).sections()) for (Row row : section.rows()) changed |= changed(row.control());
            HubUiState.configured(pages.get(detail).id(), changed);
        }
        lastTab = tab;
        lastFriends = friendsAt;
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
            fold(current, section);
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
            case COSMETICS -> lockerFits ? pages.get(fitsIndex) : cosmeticsIndex >= 0 ? pages.get(cosmeticsIndex) : null;
            case FRIENDS -> friendsPages.get(friendsAt);
            case PROFILES -> pages.get(profilesIndex);
            case KEYS -> pages.get(keysIndex);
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
            // Enter goes straight to a place named in full, such as "profiles", or to the only thing found.
            if (enter(event) && tab == Tab.MODULES && detail < 0 && !query.isBlank()) {
                List<Place> named = placesFor(query.trim());
                if (!named.isEmpty() && (foundExactly || gridShown.isEmpty())) {
                    go(named.getFirst());
                    sound();
                    return true;
                }
            }
            // Down, Tab or Enter leaves the box for the first result.
            if (event.key() == InputConstants.KEY_DOWN || event.key() == InputConstants.KEY_TAB || enter(event)) {
                search.setFocused(false);
                setFocused(null);
                keyFocus = null;
                return moveFocus(1, 0);
            }
            return super.keyPressed(event);
        }
        if (navigate(event)) return true;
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

    // ---- keyboard: Tab and the arrows move, Enter or Space uses, Esc goes back

    /** What the keyboard is on: a {@link Row} or {@link Section} of the open page, or a page number on the grid. */
    private Object keyFocus;
    private List<Integer> gridShown = List.of();

    private static boolean enter(KeyEvent event) {
        return event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER;
    }

    private boolean navigate(KeyEvent event) {
        boolean page = detailPage() != null;
        int key = event.key();
        if (event.hasControlDownWithQuirk()) {
            if (key != InputConstants.KEY_TAB) return false;
            int step = event.hasShiftDown() ? -1 : 1, next = tab.ordinal();
            do next = Math.floorMod(next + step, Tab.ALL.length); while (!available(Tab.ALL[next]));
            selectTab(Tab.ALL[next]);
            return true;
        }
        if (key == InputConstants.KEY_TAB) return moveFocus(event.hasShiftDown() ? -1 : 1, 0);
        if (key == InputConstants.KEY_DOWN) return moveFocus(1, 1);
        if (key == InputConstants.KEY_UP) return moveFocus(-1, 1);
        if (key == InputConstants.KEY_PAGEDOWN || key == InputConstants.KEY_PAGEUP) {
            scrollTarget = Math.clamp(scrollTarget + (key == InputConstants.KEY_PAGEDOWN ? 1 : -1) * (viewBottom - viewTop - 24), 0, maxScroll());
            return true;
        }
        if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
            int direction = key == InputConstants.KEY_LEFT ? -1 : 1;
            if (library() || !page) return moveFocus(direction, 0);
            return keyFocus instanceof Row row && unavailable(row) == null && row.control().step(direction);
        }
        if (!enter(event) && key != InputConstants.KEY_SPACE) return false;
        return useFocus(key == InputConstants.KEY_SPACE, event.hasShiftDown());
    }

    /** Moves by {@code direction} items, or by whole rows of tiles when {@code rows} is 1. */
    private boolean moveFocus(int direction, int rows) {
        if (library() && cosmeticsLibrary.move(direction, rows == 1)) {
            float[] tile = cosmeticsLibrary.focused();
            if (tile[0] < viewTop) scrollTarget = Math.max(0, scroll + tile[0] - viewTop - 20);
            else if (tile[1] > viewBottom) scrollTarget = Math.min(maxScroll(), scroll + tile[1] - viewBottom + 6);
            return true;
        }
        HubPage current = detailPage();
        if (current == null) {
            // Places a search names come first, one to a line, then the cards.
            List<Place> named = query.isBlank() ? List.of() : placesFor(query.trim());
            int before = named.size(), total = before + gridShown.size();
            if (total == 0) return true;
            int cols = Math.max(1, cards.columns);
            int at = keyFocus instanceof Place place ? named.indexOf(place) : keyFocus instanceof Integer page ? gridShown.indexOf(page) : -1;
            if (at >= 0 && keyFocus instanceof Integer) at += before;
            int next = at < 0 ? 0 : at + direction;
            if (at >= before && rows == 1) {
                next = at + direction * cols;
                if (next < before) next = before > 0 ? before - 1 : at;
            }
            if (next < 0 || next >= total) next = rows == 1 ? at : Math.floorMod(next, total);
            if (next < before) {
                keyFocus = named.get(next);
                scrollTarget = 0;
                return true;
            }
            keyFocus = gridShown.get(next - before);
            float top = placesHeight + (next - before) / cols * (ModuleCards.CARD_H + ModuleCards.GAP), view = viewBottom - viewTop;
            if (top < scrollTarget) scrollTarget = top;
            else if (top + ModuleCards.CARD_H + 6 > scrollTarget + view) scrollTarget = top + ModuleCards.CARD_H + 6 - view;
            return true;
        }
        List<Object> stops = stops(current);
        if (stops.isEmpty()) return true;
        int at = stops.indexOf(keyFocus);
        keyFocus = stops.get(at < 0 ? (direction > 0 ? 0 : stops.size() - 1) : Math.floorMod(at + direction, stops.size()));
        revealFocus = true;
        return true;
    }

    private boolean revealFocus;

    /** Every group and setting of the page in reading order. */
    private List<Object> stops(HubPage page) {
        String filter = !filtersRows() && !library() ? "" : search.getValue().strip().toLowerCase(Locale.ROOT);
        List<Object> out = new ArrayList<>();
        for (Section section : page.sections()) {
            if (library() && !cosmeticsFilter.showsSection(section.title())) continue;
            boolean bare = section.title().isEmpty();
            boolean all = bare || section.title().toLowerCase(Locale.ROOT).contains(filter);
            List<Row> rows = section.rows().stream().filter(row -> row.visible().getAsBoolean())
                    .filter(row -> all || row.label().toLowerCase(Locale.ROOT).contains(filter) || row.hint().toLowerCase(Locale.ROOT).contains(filter)).toList();
            boolean folded = isFolded(page, section);
            if (rows.isEmpty() && !(all && section.toggle() != null && folded)) continue;
            if (!bare) out.add(section);
            if (!folded) out.addAll(rows);
        }
        if (tab == Tab.FRIENDS) out.addAll(friendsPages);
        return out;
    }

    private boolean useFocus(boolean space, boolean options) {
        if (library() && cosmeticsLibrary.use(options)) return true;
        HubPage current = detailPage();
        if (current == null) {
            if (keyFocus instanceof Place place) {
                go(place);
                sound();
                return true;
            }
            if (!(keyFocus instanceof Integer index) || !gridShown.contains(index)) return false;
            GlassControl master = pages.get(index).master();
            if (space && master != null) master.press();
            else openModule(index);
            sound();
            return true;
        }
        if (keyFocus instanceof HubPage page) {
            openFriends(friendsPages.indexOf(page));
            keyFocus = page;
            sound();
            return true;
        }
        if (keyFocus instanceof Section section) {
            if (section.toggle() != null) section.toggle().press();
            else fold(current, section);
            sound();
            return true;
        }
        if (!(keyFocus instanceof Row row) || unavailable(row) != null) return false;
        if (textBox(row.control()) instanceof EditBox box) {
            setFocused(box);
            box.setFocused(true);
        } else if (!row.control().press()) return false;
        sound();
        return true;
    }

    private static void sound() {}

    /** The typing box of a control that has one. */
    private static EditBox textBox(GlassControl control) { return null; }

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

    /** What is typed on the Keys tab, in lower case; its rows filter themselves by action and key. */
    String keyQuery() { return keyQuery; }
    private String keyQuery = "";

    /** The id of the open page, or "home", "cosmetics" or "settings"; used by the in-game smoke test. */
    public String currentPageId() {
        return switch (tab) {
            case MODULES -> detail >= 0 ? pages.get(detail).id() : "home";
            case COSMETICS -> lockerFits ? "interface/fits" : "cosmetics";
            case FRIENDS, PROFILES, KEYS -> detailPage().id();
            case SETTINGS -> openedAt != null ? openedAt : "settings";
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
        if (!library() || my < viewTop || my >= viewBottom) return false;
        if (!cosmeticsLibrary.press(mx, my, right)) return false;
        dragging = cosmeticsLibrary.takeDrag();
        return true;
    }

    // ------------------------------------------------------------------ lifecycle

    private static final long LEAVE = 110_000_000L;
    private static FellesHubScreen leaving;
    private static long leftAt;

    /** Whether a closed hub is still fading out over the game. */
    public static boolean leaving() { return leaving != null && System.nanoTime() - leftAt < LEAVE; }

    /** The window fades out as part of the HUD, so the player has the controls back from the moment it closes. */
    public static void drawLeaving(GuiGraphicsExtractor g) {
        FellesHubScreen hub = leaving;
        if (hub == null) return;
        float left = 1 - (System.nanoTime() - leftAt) / (float) LEAVE;
        if (left <= 0 || hub.minecraft.gui.screen() != null || hub.width != g.guiWidth() || hub.height != g.guiHeight()) {
            leaving = null;
            return;
        }
        hub.open = left * left;
        hub.dim(g);
        hub.extractRenderState(g, -1, -1, 0);
    }

    @Override public void onClose() {
        save();
        if (parent == null && minecraft.level != null && open == 1 && HubLook.get().openingMotion && !Motion.reduced()) {
            leaving = this;
            leftAt = System.nanoTime();
        }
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
