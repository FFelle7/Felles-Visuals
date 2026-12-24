package dev.felle.visuals.uilab.hud;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The HUD's pure parts: the text format, where widgets sit, snapping, and profiles surviving sharing. */
public final class HudTests {
    private static int checks;

    public static void main(String[] args) {
        template();
        lifecycle();
        layout();
        profiles();
        styles();
        unreadable();
        grid();
        crosshair();
        System.out.println("HUD tests passed: " + checks + " checks");
    }

    static void lifecycle() {
        HudData data = HudData.INSTANCE;
        Object world = new Object();
        check(data.syncLevel(world) && !data.live(world), "a new world waits for the first sample");
        data.inWorld = data.combat = data.sneaking = true;
        data.combo = 4;
        data.server = "previous";
        for (int i = 0; i < 4; i++) data.pace.add(5);
        check(!data.syncLevel(world) && data.live(world) && data.combo == 4, "same level preserves current stats");
        check(!data.live(new Object()), "the previous world cannot paint in a new level");
        data.suspend();
        check(!data.live(world) && data.combo == 4, "temporarily hidden widgets keep current events");
        check(data.syncLevel(null) && !data.syncLevel(null), "disconnect releases the world exactly once");
        check(!data.combat && !data.sneaking && data.combo == 0 && data.server.isEmpty() && data.pace.at(19) == 0,
                "disconnect clears rule, text and movement state");

        var widget = HudProfile.text("While sneaking", "{if sneaking}Sneaking{/if}", HudLayout.Anchor.TOP_LEFT, 0, 0);
        var view = new HudWidgetView(widget);
        check(view.empty, "a widget waits for its first refresh");
        for (int pass = 0; pass < 3; pass++) {
            view.empty = false; // The common refresh path resets this before dispatching to the widget.
            view.text(null, data); // No font is needed when every line is hidden.
            check(view.empty, "an empty template stays hidden on cache hits");
        }
        widget.rule = HudProfile.Rule.SNEAKING;
        HudRuntime.refresh(null, data, view, false);
        check(!view.broken && view.empty, "a hidden rule skips the entire widget refresh");
    }

    private static final class Fake implements HudTemplate.Values {
        final Map<String, Double> values;
        Fake(Map<String, Double> values) { this.values = values; }
        @Override public boolean known(String name) { return values.containsKey(name); }
        @Override public double number(String name) { return values.get(name); }
        @Override public String text(String name) { return Long.toString(Math.round(values.get(name))); }
    }

    private static String plain(HudTemplate template, HudTemplate.Values values) {
        return template.render(values).stream().map(line -> line.stream().map(HudTemplate.Span::text).collect(Collectors.joining()))
                .collect(Collectors.joining("|"));
    }

    private static void template() {
        Fake v = new Fake(Map.of("fps", 144.0, "totems", 1.0, "combat", 0.0));
        check(plain(HudTemplate.parse("{fps} FPS"), v).equals("144 FPS"), "variable");
        check(plain(HudTemplate.parse("{nope} {fps"), v).equals("{nope} {fps"), "mistakes stay visible");
        check(plain(HudTemplate.parse("{if totems<2}LOW{else}ok{/if}"), v).equals("LOW"), "less than");
        check(plain(HudTemplate.parse("{if totems >= 2}many{else}few{/if}"), v).equals("few"), "spaces and >=");
        check(plain(HudTemplate.parse("{if combat}fight{else}calm{/if}"), v).equals("calm"), "boolean");
        check(plain(HudTemplate.parse("{if !combat}calm{/if}"), v).equals("calm"), "negation");
        check(plain(HudTemplate.parse("{if totems==1}{if fps>100}both{/if}{/if}"), v).equals("both"), "nesting");
        check(plain(HudTemplate.parse("a\\n{if combat}b{/if}\\nc"), v).equals("a|c"), "a line left empty by a condition is dropped");
        check(plain(HudTemplate.parse("{if combat}never closed"), v).equals(""), "unclosed condition");
        check(plain(HudTemplate.parse("{/if}x{else}"), v).equals("{/if}x{else}"), "stray closers stay as text");
        List<List<HudTemplate.Span>> coloured = HudTemplate.parse("{#FF5555}red{/#}white").render(v);
        check(coloured.getFirst().size() == 2 && coloured.getFirst().get(0).color() == 0xFF5555 && coloured.getFirst().get(1).color() == -1, "colour");
        check(HudTemplate.parse("{fps}{if totems<2}{ping}{/if}").variables().equals(java.util.Set.of("fps", "totems", "ping")), "variables read");
        check(HudTemplate.parse(null).render(v).isEmpty(), "null source");
    }

    private static void layout() {
        for (HudLayout.Anchor anchor : HudLayout.Anchor.values()) {
            float x = HudLayout.position(640, 80, anchor.fx, HudLayout.offset(640, 80, anchor.fx, 123));
            check(Math.abs(x - 123) < 1e-3, "offset round trip " + anchor);
        }
        // Anchored to the right, a widget that grows keeps its right edge where it was.
        float offset = HudLayout.offset(640, 80, 1, 556);
        check(Math.abs(HudLayout.position(640, 120, 1, offset) + 120 - 636) < 1e-3, "grows inward");
        // And it stays in the corner at another window size.
        check(Math.abs(HudLayout.position(960, 80, 1, offset) + 80 - 956) < 1e-3, "keeps its corner");
        check(HudLayout.anchorFor(10, 10, 640, 360) == HudLayout.Anchor.TOP_LEFT, "top left");
        check(HudLayout.anchorFor(320, 180, 640, 360) == HudLayout.Anchor.CENTER, "centre");
        check(HudLayout.anchorFor(630, 350, 640, 360) == HudLayout.Anchor.BOTTOM_RIGHT, "bottom right");
        float[] guides = {4, 320, 636};
        HudLayout.Snap middle = HudLayout.snap(278, 80, guides, 3, 4);
        check(middle.position() == 280 && middle.guide() == 320, "centre snaps to the middle");
        HudLayout.Snap none = HudLayout.snap(100, 80, guides, 3, 4);
        check(none.position() == 100 && Float.isNaN(none.guide()), "no guide in reach");
        HudLayout.Snap right = HudLayout.snap(553, 80, guides, 3, 4);
        check(right.position() == 556, "right edge snaps");
        check(HudLayout.clamp(-5, 80, 640) == 0 && HudLayout.clamp(600, 80, 640) == 560, "kept on screen");
    }

    private static void profiles() {
        HudProfile legacy = HudProfile.fromJson("{\"widgets\":[]}");
        check(legacy.enabled, "old widget layouts stay active");
        legacy.enabled = false;
        check(!HudProfile.fromJson(legacy.toJson()).enabled, "HUD toggle survives restart");
        HudProfile p = new HudProfile();
        p.widgets = HudProfile.preset("PvP");
        p.theme = HudProfile.theme("Neon");
        p.effectTimers = true;
        check(!p.widgets.isEmpty(), "preset has widgets");
        HudProfile back = HudProfile.unshare(p.share());
        check(back != null && back.widgets.size() == p.widgets.size() && back.theme.name.equals("Neon") && back.effectTimers, "share code round trip");
        check(back.toJson().equals(p.normalize().toJson()), "nothing lost in sharing");
        check(HudProfile.unshare(p.toJson()) != null, "plain JSON is accepted");
        check(HudProfile.unshare("hello") == null && HudProfile.unshare("FVHUD1:!!!") == null && HudProfile.unshare("{}") == null, "rubbish is refused");
        HudProfile wild = HudProfile.fromJson("{\"widgets\":[{\"type\":\"TEXT\",\"x\":1e9,\"scale\":99,\"anchor\":\"NOPE\",\"items\":[\"Bad Id\"]},{\"type\":\"UNKNOWN\"},null],\"theme\":{\"opacity\":7}}");
        check(wild != null && wild.widgets.size() == 1, "unknown widgets dropped");
        HudProfile.Widget w = wild.widgets.getFirst();
        check(w.x == 4096 && w.scale == 3 && w.anchor == HudLayout.Anchor.TOP_LEFT && w.items.isEmpty(), "values clamped");
        check(wild.theme.opacity == 1, "theme clamped");
        for (String preset : HudProfile.PRESETS) check(HudProfile.preset(preset).size() <= HudProfile.MAX_WIDGETS, "preset " + preset);
        for (HudProfile.Widget offered : HudProfile.catalogue()) {
            HudProfile.Widget copy = offered.copy();
            check(copy != offered && copy.type == offered.type && copy.text.equals(offered.text) && copy.items.equals(offered.items), "copy " + offered.name);
        }
        check("My HUD".equals(HudRuntime.safeName("My HUD../\\")) && HudRuntime.safeName("../..") == null, "profile file names are safe");
    }

    private static void styles() {
        HudProfile hud = new HudProfile();
        HudProfile.Widget widget = HudProfile.text("FPS", "{fps}", HudLayout.Anchor.TOP_LEFT, 4, 4);
        hud.widgets.add(widget);
        check(widget.style == null && hud.look(widget) == hud.theme, "a widget follows the HUD theme at first");
        hud.theme.radius = 7;
        widget.ownStyle(hud.theme);
        check(hud.look(widget) != hud.theme && hud.look(widget).radius == 7, "its own style starts as a copy, so nothing jumps");
        widget.style.radius = 2;
        widget.style.surface = HudProfile.Surface.VANILLA;
        widget.style.font = HudProfile.Typeface.NUNITO;
        check(hud.theme.radius == 7 && hud.theme.surface == HudProfile.Surface.GLASS, "editing it leaves the HUD theme alone");
        widget.align = HudProfile.Align.RIGHT;
        widget.flow = HudProfile.Flow.ROW;
        widget.spacing = 5;
        widget.labels = false;
        HudProfile.Widget copy = widget.copy();
        copy.style.radius = 9;
        check(widget.style.radius == 2 && copy.align == HudProfile.Align.RIGHT && copy.spacing == 5 && !copy.labels,
                "a duplicate takes its own copy of every setting");
        HudProfile shared = HudProfile.unshare(hud.share());
        HudProfile.Widget back = shared.widgets.getFirst();
        check(back.style != null && back.style.radius == 2 && back.style.font == HudProfile.Typeface.NUNITO
                && back.style.surface == HudProfile.Surface.VANILLA && back.flow == HudProfile.Flow.ROW, "styles travel in share codes");
        widget.followHud();
        check(hud.look(widget) == hud.theme, "back to following the HUD");

        HudProfile old = HudProfile.fromJson("{\"widgets\":[{\"type\":\"TEXT\",\"text\":\"hi\"}],\"theme\":{\"name\":\"Neon\"}}");
        HudProfile.Widget plain = old.widgets.getFirst();
        check(plain.style == null && plain.labels && plain.align == HudProfile.Align.LEFT && plain.flow == HudProfile.Flow.AUTO
                && old.theme.padding == 3 && old.theme.outlineStrength == 1, "older profiles load with the defaults");

        HudProfile wild = HudProfile.fromJson("{\"widgets\":[{\"type\":\"TEXT\",\"spacing\":999,\"length\":-5,\"align\":\"SIDEWAYS\","
                + "\"style\":{\"opacity\":7,\"padding\":-3,\"panelShadow\":9,\"surface\":\"WOOD\",\"labelColor\":-1}}]}");
        HudProfile.Widget w = wild.widgets.getFirst();
        check(w.spacing == 20 && w.length == 80 && w.align == HudProfile.Align.LEFT, "widget options clamped");
        check(w.style.opacity == 1 && w.style.padding == 0 && w.style.panelShadow == 1 && w.style.surface == HudProfile.Surface.GLASS
                && w.style.labelColor == -1, "widget style clamped");

        check(HudProfile.catalogue().stream().anyMatch(w2 -> w2.type == HudProfile.Type.SCOREBOARD), "a restylable scoreboard is offered");
        check(HudProfile.THEMES.size() == 12, "twelve HUD styles");
        var field = HudProfile.preset("Field");
        check(field.size() == 4 && field.stream().anyMatch(w2 -> w2.type == HudProfile.Type.PACE)
            && field.stream().anyMatch(w2 -> w2.type == HudProfile.Type.WEATHER), "Field instruments");
        var history = new SpeedHistory();
        for (int i = 0; i < 84; i++) history.add(i);
        check(history.at(0) == 5.5f && history.at(19) == 81.5f, "rolling four-second speed average");
        history.clear();
        check(history.at(19) == 0, "new level clears history");
        java.util.Set<String> distinct = new java.util.HashSet<>();
        for (String name : HudProfile.THEMES) {
            HudProfile.Theme theme = HudProfile.theme(name);
            check(theme.name.equals(name), "theme keeps its name " + name);
            distinct.add(theme.surface + "/" + theme.background + "/" + theme.opacity + "/" + theme.radius + "/" + theme.accent
                    + "/" + theme.vanillaTint + "/" + theme.text + "/" + theme.outline);
        }
        check(distinct.size() == HudProfile.THEMES.size(), "no two themes look the same");
    }

    private static void grid() {
        check(HudLayout.grid(13, 8) == 16 && HudLayout.grid(11, 8) == 8, "to the nearest grid line");
        check(HudLayout.grid(13.4f, 0) == 13.4f, "no grid, no change");
    }

    /** Pixels a shape covers, as "x,y"; the centre pixel is 0,0. */
    private static java.util.Set<String> pixels(int[][] rects) {
        java.util.Set<String> covered = new java.util.HashSet<>();
        for (int[] r : rects) {
            for (int x = r[0]; x < r[2]; x++) for (int y = r[1]; y < r[3]; y++) covered.add(x + "," + y);
        }
        return covered;
    }

    private static boolean symmetric(java.util.Set<String> covered) {
        for (String pixel : covered) {
            String[] at = pixel.split(",");
            int x = Integer.parseInt(at[0]), y = Integer.parseInt(at[1]);
            if (!covered.contains(-x + "," + y) || !covered.contains(x + "," + -y) || !covered.contains(y + "," + x)) return false;
        }
        return true;
    }

    private static void crosshair() {
        var dot = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.DOT, 5, 3, 3));
        check(dot.size() == 9 && dot.contains("0,0") && symmetric(dot), "a centred 3x3 dot");
        var cross = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.CROSS, 4, 2, 1));
        check(cross.size() == 16 && symmetric(cross), "four arms of four: " + cross.size());
        check(!cross.contains("0,0") && !cross.contains("2,0") && cross.contains("3,0") && cross.contains("6,0") && !cross.contains("7,0"),
                "the gap is left open and the arms stop");
        var closed = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.CROSS, 4, 0, 1));
        check(closed.contains("0,0") && closed.size() == 17 && symmetric(closed), "no gap: a plus with its centre");
        var circle = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.CIRCLE, 6, 0, 1));
        check(symmetric(circle) && circle.contains("6,0") && circle.contains("0,-6") && !circle.contains("0,0") && !circle.contains("3,0"),
                "a ring of radius six");
        check(HudCrosshair.shape(HudProfile.CrosshairStyle.VANILLA, 5, 2, 1).length == 0, "vanilla draws nothing of ours");
        var crossDot = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.CROSS_DOT, 4, 2, 1));
        check(crossDot.contains("0,0") && !crossDot.contains("2,0") && crossDot.contains("3,0") && symmetric(crossDot), "cross with a centre dot");
        var x = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.X, 4, 1, 1));
        check(x.size() == 16 && x.contains("2,2") && x.contains("-5,-5") && !x.contains("1,1") && !x.contains("0,0") && symmetric(x), "four diagonal arms");
        var t = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.T, 4, 2, 1));
        check(t.contains("0,3") && !t.contains("0,-3") && t.contains("3,0") && t.contains("-3,0"), "a T has no top arm");
        var square = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.SQUARE, 5, 0, 1));
        check(symmetric(square) && square.contains("5,5") && square.contains("0,5") && !square.contains("0,0") && !square.contains("4,0"), "a hollow square");
        var arrow = pixels(HudCrosshair.shape(HudProfile.CrosshairStyle.CHEVRON, 4, 0, 1));
        check(arrow.contains("2,2") && arrow.contains("-2,2") && !arrow.contains("2,-2"), "an arrow points up from below");
        check(pixels(HudCrosshair.withDot(HudCrosshair.shape(HudProfile.CrosshairStyle.CIRCLE, 6, 0, 1), 1)).contains("0,0"), "a ring can carry a dot");
        check(HudCrosshair.shape(HudProfile.CrosshairStyle.IMAGE, 5, 2, 1).length == 0, "the picture is drawn, not filled");
        var brackets = pixels(HudCrosshair.brackets(8, 3));
        check(symmetric(brackets) && brackets.contains("8,8") && brackets.contains("6,8") && !brackets.contains("5,8")
                && !brackets.contains("0,8"), "four corners, open sides");

        check(HudCrosshair.markerAlpha(0) == 255 && HudCrosshair.markerAlpha(HudCrosshair.MARKER_MILLIS) == 0, "marker fades out");
        check(HudCrosshair.markerAlpha(-5) == 0 && HudCrosshair.markerAlpha(HudCrosshair.MARKER_MILLIS / 2) > 0, "only just after a hit");

        HudProfile profile = new HudProfile();
        profile.crosshairStyle = HudProfile.CrosshairStyle.CIRCLE;
        profile.crosshairSize = 500;
        profile.crosshairThickness = 0;
        profile.gridSize = -3;
        profile.hitMarkers = true;
        profile.tntTimers = true;
        profile.teamMarkers = true;
        profile.targetBrackets = true;
        HudProfile back = HudProfile.unshare(profile.normalize().share());
        check(back != null && back.crosshairStyle == HudProfile.CrosshairStyle.CIRCLE && back.hitMarkers && back.tntTimers
                && back.teamMarkers, "combat settings travel with a shared HUD");
        // FClient leaves out everything that marks the player you aim at, also when a shared HUD asks for it.
        boolean fclient = dev.felle.visuals.Combined.FCLIENT;
        check(back.targetBrackets != fclient, "target brackets only outside FClient");
        HudProfile aimed = HudProfile.fromJson("{\"widgets\":[{\"type\":\"TARGET\"},{\"type\":\"TEXT\",\"text\":\"hi\"}],\"crosshairHighlight\":true}");
        check(aimed.widgets.size() == (fclient ? 1 : 2) && aimed.crosshairHighlight != fclient, "target widgets and highlights only outside FClient");
        check(!fclient || HudProfile.catalogue().stream().noneMatch(w -> w.type == HudProfile.Type.TARGET), "FClient offers no target widget");
        check(back.crosshairSize == (fclient ? 32 : 15) && back.crosshairThickness == 1 && back.gridSize == 0, "and are kept in range");
        HudProfile old = HudProfile.fromJson("{\"widgets\":[]}");
        check(old != null && old.crosshairStyle == HudProfile.CrosshairStyle.VANILLA && !old.hitMarkers && old.crosshairSize == 4,
                "an older HUD keeps vanilla's crosshair and has nothing new switched on");
    }

    private static void unreadable() {
        try {
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("fv-hud");
            java.nio.file.Path file = dir.resolve("hud.json");
            java.nio.file.Files.writeString(file, "{\"widgets\": [ this is broken");
            HudRuntime.keepUnreadable(file);
            java.nio.file.Path kept = dir.resolve("hud.json.unreadable");
            check(java.nio.file.Files.exists(kept) && java.nio.file.Files.readString(kept).contains("this is broken"),
                    "an unreadable HUD file is kept before a new one is written over it");
            java.nio.file.Files.delete(kept);
            java.nio.file.Files.delete(file);
            HudRuntime.keepUnreadable(file);
            check(!java.nio.file.Files.exists(kept), "nothing to keep when there was no file");
            java.nio.file.Files.delete(dir);
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
}
