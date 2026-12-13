package dev.felle.visuals.cosmeticslab;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/**
 * Development-only Cosmetics Lab ({@code ./gradlew runCosmeticsLabClient}, never bundled). Opens a throwaway world,
 * shows your player with wings and bandana on a flat backdrop, and runs commands dropped into
 * {@code run-cosmetics/lab/commands.txt}, so cosmetics can be tuned and captured without restarting the game.
 * Java edits go in with {@code ./gradlew cosmeticsHotswap}; that also queues {@code reload} when shaders changed.
 * {@code lab/status.txt} reads {@code idle <id>} once a batch has finished; {@code lab/log.txt} records every command.
 *
 * <pre>
 * id &lt;token&gt;                 name this batch; reported in status.txt when it is done
 * set &lt;field&gt; &lt;value&gt;        any SkySettings field: wingsPattern FIRE, wingsColor #FF8800, bandanaAura false
 * config worldcolors &lt;field&gt; &lt;value&gt;   a World Colours setting
 * get &lt;field&gt;
 * poke &lt;class&gt; &lt;field&gt; &lt;index&gt;... &lt;value&gt;   write into a static float array live (see poke())
 * view yaw= pitch= zoom= lift= bg=#RRGGBB body=on|off   studio camera, any subset (yaw 0 faces you,
 *                            180 is the back; body=off leaves only the cosmetics, for exact masks)
 * spin &lt;deg/s&gt;               turntable speed; 0 holds still
 * pan &lt;deg/s&gt;                yaw in the world view, 0 to stop
 * motion &lt;preset|off&gt;        preview a motion preset without saving it
 * mode studio|back|front|first   flat backdrop, or third or first person in the world
 * time &lt;seconds&gt;|live        pin the cosmetic clock and world ticks for repeatable shots
 * wait &lt;ticks&gt;
 * hud on|off                 the HUD and first-person hand (hidden by default for clean shots)
 * capture &lt;name&gt;             lab/out/&lt;name&gt;.png, a centred square crop
 * shot &lt;name&gt;                lab/out/&lt;name&gt;.png, the whole window (for screens such as the Hat Lab)
 * hat on|off | select &lt;id&gt; | color #RRGGBB | place x y z pitch yaw roll scale | import &lt;path&gt;[|&lt;path&gt;...]
 * screen studio|hatlab|motionlab|killlab|portallab|uilab   the studio view, or one of the labs
 * hatlab view &lt;yaw&gt; &lt;pitch&gt; &lt;zoom&gt; | focus head|body   drive the open Hat Lab's stage
 * screenfield &lt;field&gt; &lt;value&gt;   set a boolean, int or float field on the open screen
 * turntable &lt;name&gt; &lt;count&gt;   evenly spaced turns, plus lab/out/&lt;name&gt;-sheet.png
 * reload                     reload resources (shader edits, after processResources)
 * cmd &lt;command&gt;              run a server command, e.g. cmd time set midnight
 * quit
 * </pre>
 */
public final class CosmeticsLabClient implements ClientModInitializer {
    private static final String WORLD_PREFIX = "FellesVisuals-Lab-";
    private static final int SHEET_TILE = 360;
    private final LabView view = new LabView();
    private final Deque<String> queue = new ArrayDeque<>();
    private final String runId = Long.toString(System.currentTimeMillis());
    private Path dir, out;
    private boolean created, positioned, ready, busy, reportPending;
    private int wait, setupWait;
    private int errors;
    private String token = "";
    private String mode = "studio";
    private float pan;
    private Field clock;

    @Override public void onInitializeClient() {
        if (!Boolean.getBoolean("fellesvisuals.cosmeticsLab")) return;
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            try { tick(client); }
            catch (Exception error) { error("tick", error); }
        });
    }

    private void tick(Minecraft client) throws Exception {
        if (dir == null) start(client);
        if (!created) { createWorld(client); return; }
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        client.getFramerateLimitTracker().onInputReceived();
        holdPlayer(client);
        if (!positioned) { if (--setupWait <= 0) position(client); return; }
        if (!ready) { if (--setupWait <= 0) becomeReady(client); return; }
        pollCommands();
        // The resource-reload screen keeps fading out after the reload itself has finished.
        if (busy || client.gui.overlay() != null) return;
        if (wait > 0) { wait--; return; }
        while (!queue.isEmpty() && !busy && wait <= 0) run(client, queue.pollFirst());
        if (queue.isEmpty() && !busy && wait <= 0 && reportPending) {
            reportPending = false;
            status("idle " + token + (errors > 0 ? " errors=" + errors : ""));
        }
    }

    // ------------------------------------------------------------------ setup

    private void start(Minecraft client) throws IOException {
        dir = client.gameDirectory.toPath().resolve("lab");
        out = dir.resolve("out");
        Files.createDirectories(out);
        // Classes on disk at launch are the ones loaded; the hot-swap task pushes anything newer.
        Files.writeString(dir.resolve("hotswap.stamp"), runId);
        Files.deleteIfExists(dir.resolve("commands.txt"));
        deleteOldWorlds(client.gameDirectory.toPath().resolve("saves"));
        status("starting " + runId);
        log("Lab starting, run " + runId);
    }

    private void deleteOldWorlds(Path saves) throws IOException {
        if (!Files.isDirectory(saves)) return;
        try (Stream<Path> worlds = Files.list(saves)) {
            for (Path world : worlds.filter(p -> p.getFileName().toString().startsWith(WORLD_PREFIX)).toList()) {
                try (Stream<Path> files = Files.walk(world)) {
                    for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
                }
            }
        }
    }

    private void createWorld(Minecraft client) {
        var screen = client.gui.screen();
        if (screen == null || client.gui.overlay() != null) return;
        if (!(screen instanceof TitleScreen || screen instanceof dev.felle.visuals.menu.FellesTitleScreen)) {
            // A fresh run directory opens on the first-launch accessibility screen; go straight past it.
            if (screen.getClass().getSimpleName().contains("Onboarding")) client.gui.setScreen(new TitleScreen());
            return;
        }
        created = true;
        client.options.pauseOnLostFocus = false;
        client.options.renderDistance().set(4);
        client.options.guiScale().set(2);
        client.options.fov().set(50);
        var settings = new LevelSettings("FellesVisuals Cosmetics Lab", GameType.CREATIVE,
            new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
        client.createWorldOpenFlows().createFreshLevel(WORLD_PREFIX + runId, settings, new WorldOptions(723155283L, false, false),
            WorldPresets::createNormalWorldDimensions, client.gui.screen());
        setupWait = 200;
    }

    private void position(Minecraft client) {
        positioned = true;
        if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
        var server = client.getSingleplayerServer();
        var id = client.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            var level = server.overworld();
            int x = player.blockPosition().getX(), z = player.blockPosition().getZ();
            double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) + 24;
            player.teleportTo(level, x + 0.5, y, z + 0.5, Set.of(), 0, 0, true);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        });
        serverCommand(client, "weather clear");
        serverCommand(client, "time set noon");
        serverCommand(client, "time pause");
        setupWait = 60;
    }

    private void becomeReady(Minecraft client) {
        ready = true;
        SkySettings s = FellesVisualsClient.settings();
        s.wingsEnabled = true; s.bandanaEnabled = true; s.capeEnabled = false;
        applyMode(client);
        status("ready " + runId);
        log("Ready: write commands to " + dir.resolve("commands.txt"));
    }

    /** Keeps the player still in the air; in the world views its facing is the camera's. */
    private void holdPlayer(Minecraft client) {
        var player = client.player;
        player.getAbilities().flying = true;
        player.setSprinting(false);
        player.setDeltaMovement(0, 0, 0);
        if (!mode.equals("studio")) {
            view.yaw += pan / 20f;
            player.setYRot(view.yaw);
            player.setYBodyRot(view.yaw);
            player.setYHeadRot(view.yaw);
            player.setXRot(view.pitch);
        }
    }

    // ------------------------------------------------------------------ commands

    private void pollCommands() throws IOException {
        Path file = dir.resolve("commands.txt");
        if (!Files.isRegularFile(file) || Files.size(file) == 0) return;
        // Leave a file that is still being written for the next tick.
        if (System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < 300) return;
        List<String> lines = Files.readAllLines(file);
        Files.delete(file);
        for (String line : lines) {
            String trimmed = line.strip();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) queue.addLast(trimmed);
        }
        if (!queue.isEmpty()) { reportPending = true; status("busy " + queue.size()); }
    }

    private void run(Minecraft client, String line) {
        String[] parts = line.split("\\s+");
        String args = line.length() > parts[0].length() ? line.substring(parts[0].length()).strip() : "";
        try {
            switch (parts[0].toLowerCase(Locale.ROOT)) {
                case "id" -> { token = args; errors = 0; }
                case "set" -> set(parts[1], args.substring(parts[1].length()).strip());
                case "config" -> config(parts[1], parts[2], args.substring(parts[1].length()).strip().substring(parts[2].length()).strip());
                case "get" -> log(parts[1] + " = " + SkySettings.class.getField(parts[1]).get(FellesVisualsClient.settings()));
                case "poke" -> poke(parts);
                case "view" -> view(parts);
                case "spin" -> view.spin = Float.parseFloat(parts[1]);
                case "pan" -> pan = Float.parseFloat(parts[1]);
                case "motion" -> {
                    var config = dev.felle.visuals.motion.MotionBlur.CONFIG;
                    if (args.equalsIgnoreCase("off")) config.enabled = false;
                    else {
                        var preset = dev.felle.visuals.motion.MotionBlur.preset(args);
                        if (preset == null) throw new IllegalArgumentException("Unknown preset " + args);
                        preset.applyTo(config);
                        config.enabled = true;
                    }
                }
                case "mode" -> { mode = parts[1].toLowerCase(Locale.ROOT); applyMode(client); wait = 4; }
                case "time" -> time(client, parts[1]);
                case "wait" -> wait = Integer.parseInt(parts[1]);
                case "hud" -> { if (client.gui.hud.isHidden() == parts[1].equals("on")) client.gui.hud.toggle(); }
                case "capture" -> capture(client, parts[1]);
                case "widgets" -> widgets(client, parts);
                case "style" -> dev.felle.visuals.uilab.GlassUi.settings().selectTemplate(Integer.parseInt(parts[1]));
                case "widgetstyle" -> client.gui.setScreen(new dev.felle.visuals.uilab.hud.HudStyleScreen(null, Integer.parseInt(parts[1])));
                case "ui" -> assign(dev.felle.visuals.uilab.GlassUi.settings(), parts[1], args.substring(parts[1].length()).strip());
                case "key" -> { var key = client.gui.screen(); if (key != null) key.keyPressed(new net.minecraft.client.input.KeyEvent(Integer.parseInt(parts[1]), 0, 0)); }
                case "click" -> click(client, Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                        parts.length > 3 ? Integer.parseInt(parts[3]) : com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
                case "shot" -> capture(client, parts[1], false);
                case "hit" -> dev.felle.visuals.uilab.hud.HudData.INSTANCE.damaged(-1, client.player.getId());
                case "tier" -> log(dev.felle.visuals.GraphicsTiers.choose(dev.felle.visuals.GraphicsTier.fromName(parts[1])));
                case "fps" -> log("fps " + client.getFps() + " " + client.getWindow().getWidth() + "x" + client.getWindow().getHeight());
                case "wxstats" -> log("blizzard " + dev.felle.visuals.weather.WeatherController.blizzard() + " snowfall " + dev.felle.visuals.weather.WeatherController.snowfall() + " wind " + dev.felle.visuals.weather.WeatherController.windStrength() + " rain " + client.level.getRainLevel(1f) + " precip " + client.level.getPrecipitationAt(client.player.blockPosition()));
                case "tierundo" -> log(String.valueOf(dev.felle.visuals.GraphicsTiers.undoChoice()));
                case "hat" -> hat(parts);
                case "screen" -> client.gui.setScreen(switch (parts[1]) {
                    case "hatlab" -> new dev.felle.visuals.ui.lab.HatLabScreen(null);
                    case "motionlab" -> new dev.felle.visuals.motion.MotionLabScreen(null);
                    case "killlab" -> new dev.felle.visuals.killlab.KillLabScreen(null);
                    case "portallab" -> new dev.felle.visuals.portal.PortalLabScreen(null);
                    case "uilab" -> new dev.felle.visuals.uilab.UiLabScreen(null);
                    case "hudeditor" -> new dev.felle.visuals.uilab.hud.HudEditorScreen(null);
                    case "hub" -> new dev.felle.visuals.ui.FellesHubScreen(null, "interface");
                    case "pause" -> new net.minecraft.client.gui.screens.PauseScreen(true);
                    case "inventory" -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player);
                    default -> new LabScreen(view);
                });
                case "hatlab" -> hatLab(client, parts);
                case "screenfield" -> screenField(client, parts[1], parts[2]);
                case "turntable" -> turntable(parts[1], Integer.parseInt(parts[2]));
                case "sheet" -> sheet(parts[1], Integer.parseInt(parts[2]));
                case "reload" -> reload(client);
                case "cmd" -> { serverCommand(client, args); wait = 10; }
                case "cmdnow" -> serverCommand(client, args);
                case "quit" -> client.stop();
                default -> throw new IllegalArgumentException("unknown command");
            }
            log("> " + line);
        } catch (Exception error) { error(line, error); }
    }

    /** {@code widgets preset <name> | theme <name> | vanilla <field> <value>}: the HUD under test. */
    private void widgets(Minecraft client, String[] parts) throws ReflectiveOperationException {
        var profile = dev.felle.visuals.uilab.hud.HudRuntime.profile();
        switch (parts[1]) {
            case "preset" -> profile.widgets = dev.felle.visuals.uilab.hud.HudProfile.preset(parts[2]);
            case "theme" -> profile.theme = dev.felle.visuals.uilab.hud.HudProfile.theme(parts[2]);
            case "vanilla" -> assign(profile, parts[2], parts[3]);
            case "add" -> profile.widgets.add(dev.felle.visuals.uilab.hud.HudProfile.catalogue().stream()
                    .filter(w -> w.name.equalsIgnoreCase(parts[2])).findFirst().orElseThrow().copy());
            default -> throw new IllegalArgumentException("widgets preset|theme|vanilla");
        }
        dev.felle.visuals.uilab.hud.HudRuntime.use(profile);
    }

    /** A press and release at GUI coordinates on the open screen. */
    private void click(Minecraft client, double x, double y, int button) {
        var screen = client.gui.screen();
        if (screen == null) throw new IllegalStateException("no screen is open");
        var event = new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(button, 0));
        screen.mouseClicked(event, false);
        screen.mouseReleased(event);
    }

    private void config(String which, String name, String value) throws ReflectiveOperationException {
        switch (which) {
            case "worldcolors" -> { assign(dev.felle.visuals.worldcolor.WorldColors.CONFIG, name, value); dev.felle.visuals.worldcolor.WorldColors.changed(); }
            default -> throw new IllegalArgumentException("config is worldcolors");
        }
    }

    private void set(String name, String value) throws ReflectiveOperationException { assign(FellesVisualsClient.settings(), name, value); }

    private void assign(Object target, String name, String value) throws ReflectiveOperationException {
        Field field = target.getClass().getField(name);
        Class<?> type = field.getType();
        Object parsed;
        if (type == boolean.class) parsed = Boolean.parseBoolean(value);
        else if (type == int.class) parsed = parseInt(value);
        else if (type == float.class) parsed = Float.parseFloat(value);
        else if (type == double.class) parsed = Double.parseDouble(value);
        else if (type == String.class) parsed = value;
        else if (type.isEnum()) parsed = enumValue(type, value);
        else throw new IllegalArgumentException("cannot set a " + type.getSimpleName());
        field.set(target, parsed);
    }

    /**
     * {@code poke <class> <field> <index>... <value>}: writes into a static float array (or float field) in the
     * running game, e.g. {@code poke dev.felle.visuals.cosmetics.WingSkeleton$Build ARMOURED.rest 3 0 0.95}.
     * A dotted field walks enum constants or nested fields first. Static initialisers never re-run on hot swap,
     * so this is how table values are tuned live.
     */
    private void poke(String[] parts) throws ReflectiveOperationException {
        Object target = null;
        Class<?> type = Class.forName(parts[1]);
        String[] path = parts[2].split("\\.");
        for (int i = 0; i < path.length; i++) {
            Field field = type.getDeclaredField(path[i]);
            field.setAccessible(true);
            if (i == path.length - 1 && parts.length == 4) { field.setFloat(target, Float.parseFloat(parts[3])); return; }
            target = field.get(target);
            type = target.getClass();
        }
        for (int i = 3; i < parts.length - 2; i++) target = java.lang.reflect.Array.get(target, Integer.parseInt(parts[i]));
        java.lang.reflect.Array.setFloat(target, Integer.parseInt(parts[parts.length - 2]), Float.parseFloat(parts[parts.length - 1]));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValue(Class<?> type, String value) {
        return Enum.valueOf((Class) type, value.toUpperCase(Locale.ROOT));
    }

    private static int parseInt(String value) {
        String v = value.toLowerCase(Locale.ROOT);
        if (v.startsWith("#")) return (int) Long.parseLong(v.substring(1), 16);
        if (v.startsWith("0x")) return (int) Long.parseLong(v.substring(2), 16);
        return Integer.parseInt(v);
    }

    private void view(String[] parts) {
        for (int i = 1; i < parts.length; i++) {
            String[] kv = parts[i].split("=", 2);
            if (kv.length != 2) throw new IllegalArgumentException("expected key=value, got " + parts[i]);
            switch (kv[0].toLowerCase(Locale.ROOT)) {
                case "yaw" -> view.yaw = Float.parseFloat(kv[1]);
                case "pitch" -> view.pitch = Float.parseFloat(kv[1]);
                case "zoom" -> view.zoom = Float.parseFloat(kv[1]);
                case "lift" -> view.lift = Float.parseFloat(kv[1]);
                case "bg" -> view.background = 0xFF000000 | parseInt(kv[1]);
                case "body" -> view.body = !kv[1].equalsIgnoreCase("off");
                default -> throw new IllegalArgumentException("unknown view key " + kv[0]);
            }
        }
        wait = Math.max(wait, 2);
    }

    private void applyMode(Minecraft client) {
        switch (mode) {
            case "studio" -> client.gui.setScreen(new LabScreen(view));
            case "back", "front", "first" -> {
                client.gui.setScreen(null);
                client.options.setCameraType(switch (mode) {
                    case "back" -> CameraType.THIRD_PERSON_BACK;
                    case "front" -> CameraType.THIRD_PERSON_FRONT;
                    default -> CameraType.FIRST_PERSON;
                });
            }
            default -> {
                // "hub:<page id>" opens the settings hub on that page, over the world.
                if (!mode.startsWith("hub:")) throw new IllegalArgumentException("mode is studio, back, front, first or hub:<page>");
                client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(null, mode.substring(4)));
            }
        }
    }

    /** Pins FxWriter's clock (cosmetic motion) and freezes world ticks (the shaders' GameTime). */
    private void time(Minecraft client, String value) throws ReflectiveOperationException {
        if (clock == null) {
            clock = Class.forName("dev.felle.visuals.cosmetics.FxWriter").getDeclaredField("fixedSeconds");
            clock.setAccessible(true);
        }
        boolean live = value.equalsIgnoreCase("live");
        clock.setFloat(null, live ? Float.NaN : Float.parseFloat(value));
        serverCommand(client, live ? "tick unfreeze" : "tick freeze");
        wait = 4;
    }

    private void hat(String[] parts) {
        var hats = dev.felle.visuals.cosmetics.hat.Hats.settings();
        switch (parts[1]) {
            case "on", "off" -> hats.enabled = parts[1].equals("on");
            case "select" -> hats.selected = parts[2];
            case "color" -> hats.setColor(hats.selected, parseInt(parts[2]));
            case "place" -> hats.setTransform(hats.selected, new dev.felle.visuals.cosmetics.hat.HatTransform(Float.parseFloat(parts[2]),
                Float.parseFloat(parts[3]), Float.parseFloat(parts[4]), Float.parseFloat(parts[5]), Float.parseFloat(parts[6]),
                Float.parseFloat(parts[7]), Float.parseFloat(parts[8])));
            case "import" -> dev.felle.visuals.cosmetics.hat.Hats.importFiles(java.util.Arrays.stream(String.join(" ", java.util.Arrays.copyOfRange(parts, 2, parts.length))
                .split("[|]")).map(String::strip).map(Path::of).toList());
            default -> throw new IllegalArgumentException("hat on|off|select|color|place|import");
        }
        log("hat: " + dev.felle.visuals.cosmetics.hat.Hats.status(hats.selected) + " " + dev.felle.visuals.cosmetics.hat.Hats.takeMessage());
    }

    /** Drives the open Hat Lab: its protected view target and its head/body framing, by reflection. */
    private void hatLab(Minecraft client, String[] parts) throws ReflectiveOperationException {
        if (!(client.gui.screen() instanceof dev.felle.visuals.ui.lab.HatLabScreen lab)) throw new IllegalStateException("the Hat Lab is not open");
        if (parts[1].equals("view")) {
            var method = dev.felle.visuals.ui.lab.LabShell.class.getDeclaredMethod("setViewTarget", float.class, float.class, float.class);
            method.setAccessible(true);
            method.invoke(lab, Float.parseFloat(parts[2]), Float.parseFloat(parts[3]), Float.parseFloat(parts[4]));
        } else if (parts[1].equals("focus")) {
            Field field = dev.felle.visuals.ui.lab.HatLabScreen.class.getDeclaredField("headFocus");
            field.setAccessible(true);
            field.setBoolean(lab, parts[2].equals("head"));
        }
        wait = 20;
    }

    /** Sets a field on the open screen (boolean, int or float), e.g. a lab's preview switches. */
    private void screenField(Minecraft client, String name, String value) throws ReflectiveOperationException {
        Object screen = client.gui.screen();
        if (screen == null) throw new IllegalStateException("no screen is open");
        // A dotted name walks into fields first: "s.enabled" sets enabled on the screen's settings object s.
        while (name.contains(".")) {
            String head = name.substring(0, name.indexOf('.'));
            screen = fieldOf(screen, head).get(screen);
            name = name.substring(head.length() + 1);
        }
        Field target = fieldOf(screen, name);
        if (target.getType() == boolean.class) target.setBoolean(screen, Boolean.parseBoolean(value));
        else if (target.getType() == int.class) target.setInt(screen, Integer.parseInt(value));
        else target.setFloat(screen, Float.parseFloat(value));
    }

    private static Field fieldOf(Object owner, String name) throws NoSuchFieldException {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Look in the superclass.
            }
        }
        throw new NoSuchFieldException(name);
    }

    private void capture(Minecraft client, String name) { capture(client, name, true); }

    private void capture(Minecraft client, String name, boolean square) {
        busy = true;
        String file = "lab-" + runId + "-" + name + ".png";
        Screenshot.grab(client.gameDirectory, file, client.gameRenderer.mainRenderTarget(), 1, message -> client.execute(() -> {
            try {
                Path shot = client.gameDirectory.toPath().resolve("screenshots").resolve(file);
                BufferedImage image = ImageIO.read(shot.toFile());
                int side = Math.min(image.getWidth(), image.getHeight());
                BufferedImage crop = square ? image.getSubimage((image.getWidth() - side) / 2, (image.getHeight() - side) / 2, side, side) : image;
                ImageIO.write(crop, "png", out.resolve(name + ".png").toFile());
                Files.deleteIfExists(shot);
            } catch (Exception error) { error("capture " + name, error); }
            busy = false;
            wait = 1;
        }));
    }

    private void turntable(String name, int count) {
        view.spin = 0;
        float start = view.yaw;
        queue.addFirst("sheet " + name + " " + count);
        for (int i = count - 1; i >= 0; i--) {
            queue.addFirst("capture " + name + "-" + i);
            queue.addFirst("view yaw=" + (start + i * 360f / count) % 360f);
        }
    }

    private void sheet(String name, int count) throws IOException {
        int columns = count <= 4 ? count : (int) Math.ceil(Math.sqrt(count));
        int rows = (count + columns - 1) / columns;
        BufferedImage sheet = new BufferedImage(columns * SHEET_TILE, rows * SHEET_TILE, BufferedImage.TYPE_INT_RGB);
        var g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        for (int i = 0; i < count; i++) {
            Path tile = out.resolve(name + "-" + i + ".png");
            if (!Files.isRegularFile(tile)) continue;
            g.drawImage(ImageIO.read(tile.toFile()), (i % columns) * SHEET_TILE, (i / columns) * SHEET_TILE, SHEET_TILE, SHEET_TILE, null);
        }
        g.dispose();
        ImageIO.write(sheet, "png", out.resolve(name + "-sheet.png").toFile());
    }

    private void reload(Minecraft client) {
        busy = true;
        client.reloadResourcePacks().whenComplete((ignored, failure) -> client.execute(() -> {
            if (failure != null) error("reload", failure);
            busy = false;
            wait = 10;
        }));
    }

    private static void serverCommand(Minecraft client, String command) {
        var server = client.getSingleplayerServer();
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
    }

    // ------------------------------------------------------------------ reporting

    private void status(String text) {
        if (dir == null) return;
        try { Files.writeString(dir.resolve("status.txt"), text + System.lineSeparator()); }
        catch (IOException ignored) {}
    }

    private void log(String text) {
        if (dir == null) return;
        try {
            Files.writeString(dir.resolve("log.txt"), LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + " " + text + System.lineSeparator(),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {}
    }

    private void error(String what, Throwable error) {
        errors++;
        log("ERROR " + what + ": " + error);
    }
}
