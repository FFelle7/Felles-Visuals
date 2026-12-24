package dev.felle.visuals.menu;

import com.mojang.realmsclient.RealmsMainScreen;
import dev.felle.visuals.ui.FellesHubScreen;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.UiContext;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.CommonButtons;
import net.minecraft.client.gui.components.PlainTextButton;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.screens.CreditsAndAttributionScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The FellesVisuals main menu: a painted scene from the mod's skies over the mirror arena floor, the wordmark and
 * a column of glass buttons. The scene picker sits at the bottom; "Vanilla menu" switches back to Minecraft's.
 */
public final class FellesTitleScreen extends Screen {
    private static final Component COPYRIGHT = Component.translatable("title.credits");
    private static boolean firstOpen = true;
    private final List<MenuButton> controls = new ArrayList<>();
    private MenuButton singleplayer, multiplayer, realms, hub, options, quit, previousScene, nextScene, vanilla;
    private float open, intro, hintFade;
    private long lastFrame;
    private String hint = "";
    /** Minecraft's own logo, for the Default button style. */
    private final net.minecraft.client.gui.components.LogoRenderer logo = new net.minecraft.client.gui.components.LogoRenderer(false);

    public FellesTitleScreen() {
        super(Component.literal("Felle's Visuals"));
        intro = firstOpen ? 0 : 1;
        firstOpen = false;
    }

    /** The startup overlay already crossfades this screen. Avoid a second black veil over its buttons. */
    public void useLoadingOverlayFade() {
        intro = open = 1;
    }

    @Override public boolean shouldCloseOnEsc() { return false; }

    @Override protected void init() {
        controls.clear();
        boolean online = minecraft.allowsMultiplayer();
        singleplayer = add(new MenuButton(() -> Component.translatable("menu.singleplayer").getString(), Glass.ICON_PLAY, MenuButton.Style.GLASS, () -> true,
                () -> minecraft.gui.setScreen(new SelectWorldScreen(this))));
        multiplayer = add(new MenuButton(() -> Component.translatable("menu.multiplayer").getString(), Glass.ICON_GLOBE, MenuButton.Style.GLASS, () -> online,
                () -> minecraft.gui.setScreen(minecraft.options.skipMultiplayerWarning ? new JoinMultiplayerScreen(this) : new SafetyScreen(this))));
        realms = add(new MenuButton(() -> Component.translatable("menu.online").getString(), Glass.ICON_STAR, MenuButton.Style.GLASS, () -> online,
                () -> minecraft.gui.setScreen(new RealmsMainScreen(this))));
        hub = add(new MenuButton(() -> "FellesVisuals", Glass.ICON_SKY, MenuButton.Style.PRIMARY, () -> true,
                () -> minecraft.gui.setScreen(FellesHubScreen.open(this))));
        options = add(new MenuButton(() -> Component.translatable("menu.options").getString(), Glass.ICON_GEAR, MenuButton.Style.GLASS, () -> true,
                () -> minecraft.gui.setScreen(new OptionsScreen(this, minecraft.options))));
        quit = add(new MenuButton(() -> Component.translatable("menu.quit").getString(), Glass.ICON_POWER, MenuButton.Style.GLASS, () -> true, minecraft::stop));
        previousScene = add(MenuButton.icon(Glass.ICON_LEFT, () -> setTheme(MenuSettings.get().theme.previous())));
        nextScene = add(MenuButton.icon(Glass.ICON_RIGHT, () -> setTheme(MenuSettings.get().theme.next())));
        vanilla = add(new MenuButton("Vanilla menu", MenuButton.Style.CHIP, () -> {
            MenuSettings.get().customMenu = false;
            MenuSettings.save();
            minecraft.gui.setScreen(new TitleScreen());
        }));

        SpriteIconButton language = addRenderableWidget(CommonButtons.language(20,
                b -> minecraft.gui.setScreen(new LanguageSelectScreen(this, minecraft.options, minecraft.getLanguageManager())), true));
        language.setPosition(8, height - 30);
        SpriteIconButton accessibility = addRenderableWidget(CommonButtons.accessibility(20,
                b -> minecraft.gui.setScreen(new AccessibilityOptionsScreen(this, minecraft.options)), true));
        accessibility.setPosition(32, height - 30);
        int copyrightWidth = font.width(COPYRIGHT);
        addRenderableWidget(new PlainTextButton(width - copyrightWidth - 4, height - 11, copyrightWidth, 10, COPYRIGHT,
                b -> minecraft.gui.setScreen(new CreditsAndAttributionScreen(this)), font));
    }

    private MenuButton add(MenuButton button) {
        controls.add(button);
        return button;
    }

    private static void setTheme(MenuTheme theme) {
        MenuSettings.get().theme = theme;
        MenuSettings.save();
    }

    // ------------------------------------------------------------------ rendering

    @Override public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        MenuBackground.draw(g, width, height, mouseX, mouseY, 1f);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : (now - lastFrame) / 1e9f;
        lastFrame = now;
        intro = Math.min(1, intro + dt / 0.8f);
        open = Glass.approach(open, 1, dt, 10f);
        float fade = smooth(intro) * open;
        MenuTheme theme = MenuSettings.get().theme;
        UiContext ui = new UiContext(g, font, mouseX, mouseY, dt, theme.accent, fade, true);
        hint = "";
        layout(fade);

        float titleH = Math.clamp(height * 0.13f, 26f, 76f);
        float titleY = Math.max(10, singleplayer.y - titleH - 30) + (1 - fade) * 8;
        String tagline = "Minecraft " + SharedConstants.getCurrentVersion().name() + "  ·  FellesVisuals " + version();
        if (MenuSettings.get().defaultButtons()) {
            // Minecraft's own logo and edition strip, as on its title screen, with the tagline under them.
            int logoY = Math.max(4, Math.round(singleplayer.y) - 64);
            logo.extractRenderState(g, width, fade, logoY);
            shadowed(ui, tagline, width / 2f - font.width(tagline) / 2f, logoY + 54, 0xFFFFFFFF);
        } else {
            Glass.glow(g, width / 2f - titleH * 2, titleY + titleH * 0.3f, titleH * 4, titleH * 0.4f, titleH, ui.c(Glass.withAlpha(theme.accent, 0x30)));
            if (!MenuBackground.drawTitle(g, width / 2f, titleY, titleH, Glass.fade(0xFFFFFFFF, fade))) {
                ui.centered("Felle's Visuals", width / 2f, titleY + titleH / 2 - 4, UiContext.TEXT);
            }
            shadowed(ui, tagline, width / 2f - font.width(tagline) / 2f, titleY + titleH - titleH * 0.12f, 0xFFD8DAE6);
        }

        for (MenuButton button : controls) {
            button.render(ui);
        }
        drawScenePicker(ui, theme);
        shadowed(ui, "Minecraft " + SharedConstants.getCurrentVersion().name(), 58, height - 24, UiContext.TEXT_DIM);
        shadowed(ui, "Fabric · " + FabricLoader.getInstance().getAllMods().size() + " mods", 58, height - 14, UiContext.TEXT_DIM);
        hoverHints(mouseX, mouseY);
        if (keyFocus != null) {
            int ring = 0xFF000000 | theme.accent;
            Glass.outline(g, keyFocus.x - 2, keyFocus.y - 2, keyFocus.w + 4, keyFocus.h + 4, 4, ui.c(ring), ui.c(ring));
            if (hint.isEmpty()) hoverHints(Math.round(keyFocus.x + keyFocus.w / 2), Math.round(keyFocus.y + keyFocus.h / 2));
        }
        hintFade = Glass.approach(hintFade, hint.isEmpty() ? 0 : 1, dt, 12f);
        if (!hint.isEmpty()) ui.withFade(fade * hintFade).centered(hint, width / 2f, previousScene.y - 13, UiContext.TEXT_DIM);

        super.extractRenderState(g, mouseX, mouseY, a);
        if (intro < 1) g.fill(0, 0, width, height, Glass.fade(0xFF000000, 1 - smooth(intro)));
    }

    private static float smooth(float t) { return t * t * (3 - 2 * t); }

    /** Menu text follows the same optional font shadow as the hub; with Minecraft's own buttons it is always shadowed. */
    private static void shadowed(UiContext ui, String text, float x, float y, int color) {
        if (MenuSettings.get().defaultButtons()) ui.g().text(ui.font(), text, Math.round(x), Math.round(y), ui.c(color), true);
        else ui.text(text, x, y, color);
    }

    private void layout(float fade) {
        float bw = Math.min(220, width - 40), bh = 22, gap = 5, rise = (1 - fade) * 10;
        float column = 4 * (bh + gap) + bh;
        float top = Math.max(height * 0.42f, height / 2f - column / 2 + 24) + rise;
        float x = (width - bw) / 2;
        singleplayer.at(x, top, bw, bh);
        multiplayer.at(x, top + (bh + gap), bw, bh);
        realms.at(x, top + 2 * (bh + gap), bw, bh);
        hub.at(x, top + 3 * (bh + gap), bw, bh);
        float half = (bw - gap) / 2;
        options.at(x, top + 4 * (bh + gap), half, bh);
        quit.at(x + half + gap, top + 4 * (bh + gap), half, bh);

        float pickerY = height - 38;
        previousScene.at(width / 2f - 80, pickerY, 18, 18);
        nextScene.at(width / 2f + 62, pickerY, 18, 18);
        float vw = vanilla.preferredWidth(font);
        vanilla.at(width - vw - 8, height - 32, vw, 16);
    }

    /** "‹  Norrland  ›" with one dot per scene underneath. */
    private void drawScenePicker(UiContext ui, MenuTheme theme) {
        float x = width / 2f - 58, y = previousScene.y, w = 116, h = 18;
        switch (MenuSettings.get().buttonStyle) {
            case OUTLINED -> {
                Glass.rect(ui.g(), x, y, w, h, h / 2, ui.c(0x22FFFFFF));
                Glass.outline(ui.g(), x, y, w, h, h / 2, ui.c(0xB0FFFFFF), ui.c(0x50FFFFFF));
            }
            case SOLID -> Glass.rect(ui.g(), x, y, w, h, h / 2, ui.c(0xF21E2129));
            case DEFAULT -> ui.g().blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
                net.minecraft.resources.Identifier.withDefaultNamespace("widget/button_disabled"), Math.round(x), Math.round(y), Math.round(w), Math.round(h), ui.c(0xFFFFFFFF));
            default -> {
                Glass.rect(ui.g(), x, y, w, h, h / 2, ui.c(0xFF1A1E2C));
                Glass.outline(ui.g(), x, y, w, h, h / 2, ui.c(0x30FFFFFF), ui.c(0x0CFFFFFF));
            }
        }
        Glass.circle(ui.g(), x + 11, y + h / 2, 2.5f, ui.c(0xFF000000 | theme.accent));
        String label = theme.label;
        ui.centered(ui.fit(label, w - 26), x + w / 2 + 4, y + 5, UiContext.TEXT);
        MenuTheme[] all = MenuTheme.values();
        float dots = all.length * 8 - 4;
        for (int i = 0; i < all.length; i++) {
            boolean current = all[i] == theme;
            float dx = width / 2f - dots / 2 + i * 8;
            Glass.rect(ui.g(), dx, y + h + 5, current ? 8 : 4, 3, 1.5f, ui.c(current ? 0xFF000000 | theme.accent : 0x50FFFFFF));
        }
    }

    private void hoverHints(int mouseX, int mouseY) {
        MenuTheme theme = MenuSettings.get().theme;
        if (previousScene.contains(mouseX, mouseY) || nextScene.contains(mouseX, mouseY)) hint = "Scene: " + theme.description;
        else if (vanilla.contains(mouseX, mouseY)) hint = "Switch to Minecraft's own menu (turn this one back on in FellesVisuals › Settings)";
        else if (hub.contains(mouseX, mouseY)) hint = "Skies, weather, cosmetics and every other FellesVisuals module";
    }

    private static String version() {
        return FabricLoader.getInstance().getModContainer("fellesvisuals").map(c -> "v" + c.getMetadata().getVersion().getFriendlyString()).orElse("");
    }

    // ------------------------------------------------------------------ input

    /** The button the keyboard is on. */
    private MenuButton keyFocus;

    /** Tab and the arrows walk the buttons, Enter or Space uses one. */
    @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int key = event.key();
        int step = switch (key) {
            case com.mojang.blaze3d.platform.InputConstants.KEY_TAB -> event.hasShiftDown() ? -1 : 1;
            case com.mojang.blaze3d.platform.InputConstants.KEY_DOWN, com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT -> 1;
            case com.mojang.blaze3d.platform.InputConstants.KEY_UP, com.mojang.blaze3d.platform.InputConstants.KEY_LEFT -> -1;
            default -> 0;
        };
        if (step != 0) {
            int at = keyFocus == null ? step > 0 ? -1 : controls.size() : controls.indexOf(keyFocus);
            do at += step; while (at >= 0 && at < controls.size() && !controls.get(at).enabled());
            boolean leaving = at < 0 || at >= controls.size();
            // Past the last button comes the credits line, which is an ordinary widget.
            if (leaving && getFocused() == null && key == com.mojang.blaze3d.platform.InputConstants.KEY_TAB) {
                keyFocus = null;
                return super.keyPressed(event);
            }
            if (leaving) {
                at = step > 0 ? 0 : controls.size() - 1;
                while (!controls.get(at).enabled()) at += step;
            }
            setFocused(null);
            keyFocus = controls.get(at);
            return true;
        }
        if (keyFocus != null && (key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER
                || key == com.mojang.blaze3d.platform.InputConstants.KEY_SPACE)) {
            keyFocus.mouseClicked(keyFocus.x, keyFocus.y);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // A click to skip a dark intro must not also activate an unseen button (including Quit).
        if (intro < 0.5f || open < 0.25f) {
            intro = open = 1;
            return true;
        }
        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
            keyFocus = null;
            for (MenuButton button : controls) {
                if (button.contains(event.x(), event.y()) && button.mouseClicked(event.x(), event.y())) return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (scrollY == 0 || y < previousScene.y - 20) return super.mouseScrolled(x, y, scrollX, scrollY);
        setTheme(scrollY < 0 ? MenuSettings.get().theme.next() : MenuSettings.get().theme.previous());
        return true;
    }
}
