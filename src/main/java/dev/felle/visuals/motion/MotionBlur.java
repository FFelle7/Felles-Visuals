package dev.felle.visuals.motion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.felle.visuals.ambience.AmbiencePost;
import java.nio.charset.StandardCharsets;
import dev.felle.visuals.SettingsFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Motion blur with two real engines (a time-based frame blend and a directional streak along the camera's turn)
 * that can be mixed, driven by a response curve over camera speed and per-action amounts, with a sharp zone kept
 * around the crosshair. Everything is in seconds, so the look holds at any frame rate.
 */
public final class MotionBlur {
    public enum Engine {
        TEMPORAL("Blend"), DIRECTIONAL("Streak"), HYBRID("Hybrid");
        public final String label;
        Engine(String label) { this.label = label; }
    }

    /** Camera turn speeds (degrees per second) the five curve points stand for: still, slow, medium, fast, flick. */
    public static final float[] CURVE_SPEEDS = {0f, 60f, 180f, 400f, 800f};
    public static final String[] CURVE_LABELS = {"Still", "Slow", "Medium", "Fast", "Flick"};

    public static final class Config {
        public boolean enabled = false;
        /** Frame-blend exposure 0..2 (8..98 ms); kept under its old name so saved settings carry over. */
        public float strength = 0.3f, smoothing = 0.5f, threshold = 0.3f;
        public Engine engine = Engine.DIRECTIONAL;
        /** Directional streak length 0..2. */
        public float streak = 0.8f;
        /** How much blur each camera speed in {@link #CURVE_SPEEDS} gets, 0..1. */
        public float[] curve = {0f, 0.3f, 0.6f, 0.88f, 1f};
        /** Blur from moving rather than turning, 0..1: walking, sprinting, flying (elytra). */
        public float walk = 0.25f, sprint = 0.45f, fly = 0.75f;
        /** How much blur steps back while fighting (swinging, hit or charging), 0..1. */
        public float combatClarity = 0.35f;
        /** Sharp zone round the crosshair: radius (0..0.45 of the screen height) and its soft edge. */
        public float clarityRadius = 0f, clarityFeather = 0.15f;
        /** How much of a turn streaks sideways and up/down, 0..1.5. */
        public float horizontal = 1f, vertical = 1f;
        /** Fade the exposure at its ends, and keep it from crossing silhouettes. */
        public float softness = 0.65f, edgeGuard = 0.85f;
        public String preset = "Natural";

        public void normalize() {
            strength = bound(strength, 0, 2, 0.5f);
            smoothing = bound(smoothing, 0, 1, 0.5f);
            threshold = bound(threshold, 0, 5, 0.3f);
            if (engine == null) engine = Engine.TEMPORAL;
            streak = bound(streak, 0, 2, 0.6f);
            if (curve == null || curve.length != 5) curve = new float[] {0.05f, 0.3f, 0.6f, 0.85f, 1f};
            for (int i = 0; i < 5; i++) curve[i] = bound(curve[i], 0, 1, 0.5f);
            walk = bound(walk, 0, 1, 0.3f);
            sprint = bound(sprint, 0, 1, 0.5f);
            fly = bound(fly, 0, 1, 0.8f);
            combatClarity = bound(combatClarity, 0, 1, 0.5f);
            clarityRadius = bound(clarityRadius, 0, 0.45f, 0f);
            clarityFeather = bound(clarityFeather, 0.02f, 0.4f, 0.15f);
            horizontal = bound(horizontal, 0, 1.5f, 1f);
            vertical = bound(vertical, 0, 1.5f, 1f);
            softness = bound(softness, 0, 1, 0.65f);
            edgeGuard = bound(edgeGuard, 0, 1, 0.85f);
            // Profiles saved under a preset that no longer exists keep their values, as a custom profile.
            if (preset == null || !preset.equals("Custom") && PRESETS.stream().noneMatch(p -> p.name().equals(preset))) preset = "Custom";
        }

        private static float bound(float v, float a, float b, float fallback) { return Float.isFinite(v) ? Math.clamp(v, a, b) : fallback; }

        public Config copy() { return GSON.fromJson(GSON.toJson(this), Config.class); }
    }

    /**
     * A named look that sets every control: engine, trail, streak, response curve, movement, combat clarity, the
     * sharp centre and the streak direction. Streak seconds are 0.022 x streak at full response, so 0.4 is about a
     * 180 degree shutter at 60 fps (8 ms) and 1.0 a film shutter at 24 fps (22 ms).
     */
    public record Preset(String name, String about, Engine engine, float exposure, float streak, float[] curve, float walk, float sprint,
                         float fly, float combat, float clarity, float feather, float horizontal, float vertical) {
        public void applyTo(Config c) {
            c.engine = engine; c.strength = exposure; c.streak = streak; c.curve = curve.clone();
            c.walk = walk; c.sprint = sprint; c.fly = fly; c.combatClarity = combat;
            c.clarityRadius = clarity; c.clarityFeather = feather; c.horizontal = horizontal; c.vertical = vertical;
            c.softness = switch (name) { case "Glide" -> 0.94f; case "Heavy", "Speed Rush" -> 0.32f; default -> 0.65f; };
            c.edgeGuard = switch (name) { case "Clean PvP", "Smooth PvP", "Glide" -> 1f; case "Heavy" -> 0.45f; default -> 0.85f; };
            c.preset = name;
            c.normalize();
        }
    }

    public static final List<Preset> PRESETS = List.of(
        new Preset("Clean PvP", "Built for aiming: small corrections stay perfectly sharp, only real flicks get a short, crisp streak. "
                + "A sharp circle round the crosshair, less up-and-down smear, and blur steps almost fully back while you fight.",
            Engine.DIRECTIONAL, 0.2f, 0.4f, new float[] {0f, 0f, 0.12f, 0.5f, 0.85f}, 0f, 0.08f, 0.35f, 0.9f, 0.2f, 0.1f, 1f, 0.6f),
        new Preset("Smooth PvP", "Smoothness with zero lag: every turn gets a crisp, noticeable streak so high refresh rates feel silky fluid, "
                + "while the crosshair area stays clear and fights stay readable.",
            Engine.DIRECTIONAL, 0.25f, 1.05f, new float[] {0f, 0.28f, 0.58f, 0.85f, 1f}, 0.14f, 0.36f, 0.7f, 0.45f, 0.1f, 0.14f, 1f, 0.9f),
        new Preset("Natural", "Like a real camera with a 180 degree shutter: smooth, visible blur that grows with how fast you turn and move and stops "
                + "the moment you stop. The everyday choice.",
            Engine.DIRECTIONAL, 0.3f, 1.25f, new float[] {0f, 0.42f, 0.74f, 0.94f, 1f}, 0.32f, 0.58f, 0.85f, 0.25f, 0f, 0.15f, 1f, 1f),
        new Preset("Cinematic", "Film motion for recording and exploring: long streaks on pans plus a light exposure trail, "
                + "strongest when sprinting and flying.",
            Engine.HYBRID, 0.45f, 1.15f, new float[] {0f, 0.4f, 0.8f, 1f, 1f}, 0.35f, 0.6f, 1f, 0.15f, 0f, 0.15f, 1f, 1f),
        new Preset("Heavy", "As much blur as it gets: long streaks and a deep exposure trail on every movement. Dramatic; not for fighting.",
            Engine.HYBRID, 1f, 1.7f, new float[] {0.05f, 0.55f, 0.9f, 1f, 1f}, 0.55f, 0.85f, 1f, 0f, 0f, 0.15f, 1.1f, 1f),
        new Preset("Speed Rush", "Built around speed: calm while walking and aiming, long streaks and a forward rush when sprinting, "
                + "flying or flicking, with a clear center to steer through.",
            Engine.DIRECTIONAL, 0.3f, 1.8f, new float[] {0f, 0.08f, 0.4f, 0.85f, 1f}, 0.05f, 0.9f, 1f, 0.5f, 0.12f, 0.18f, 1f, 0.9f),
        new Preset("Glide", "Soft, tapered pans with a clear center. Keeps silhouettes crisp against bright skies and fades out on small corrections.",
            Engine.DIRECTIONAL, 0.3f, 1.08f, new float[] {0f, 0.08f, 0.56f, 0.93f, 1f}, 0.16f, 0.53f, 0.96f, 0.66f, 0.085f, 0.19f, 1f, 0.82f),
        new Preset("Dream Echo", "Fading afterimages of earlier frames for montages and creative shots. Not for play.",
            Engine.TEMPORAL, 1.8f, 0.4f, new float[] {0.7f, 0.85f, 1f, 1f, 1f}, 0.8f, 0.9f, 1f, 0f, 0f, 0.15f, 1f, 1f));

    /** The presets on the hub's cards; the lab lists them all. */
    public static final List<String> CARDS = List.of("Clean PvP", "Smooth PvP", "Natural", "Glide", "Cinematic", "Heavy");

    public static Preset preset(String name) {
        return PRESETS.stream().filter(p -> p.name().equals(name)).findFirst().orElse(null);
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CODE_PREFIX = "FVMB1:";
    public static final Config CONFIG = load();
    private static float lastYaw, lastPitch, smoothedTurn, smoothedYawRate, smoothedPitchRate, smoothedRadial;
    private static double lastX, lastY, lastZ;
    private static Object lastLevel;
    private static final FrameSource source = new FrameSource();
    private static boolean tracked;

    private MotionBlur() {}

    /** Resolved when used, so the maths below also runs outside the game (tests). */
    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals-motion.json"); }

    private static Config load() {
        // The standalone curve tests have no game or configuration directory.
        if (!FabricLoader.getInstance().isModLoaded("minecraft")) return new Config();
        try { return read(path()); }
        catch (IOException | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger("FellesVisuals").warn("Could not load motion blur settings ({})", e.getClass().getSimpleName());
        }
        return new Config();
    }

    static Config read(Path file) throws IOException {
        Config c = SettingsFiles.read(file, text -> GSON.fromJson(text, Config.class));
        if (c == null) return new Config();
        c.normalize();
        return c;
    }

    static void write(Path file, Config c) throws IOException {
        c.normalize();
        SettingsFiles.write(file, GSON.toJson(c));
    }

    public static void save() {
        try { write(path(), CONFIG); }
        catch (Exception e) { org.slf4j.LoggerFactory.getLogger("FellesVisuals").warn("Could not save motion blur settings", e); }
    }

    // ------------------------------------------------------------------ the maths (pure, shared with the lab)

    /** The frame blend's shutter in seconds for an exposure 0..2. */
    public static float shutterSeconds(float strength) { return 0.008f + strength * 0.045f; }

    /** What the curve gives at a camera turn speed (degrees per second), between its points. */
    public static float curveAt(float[] curve, float degreesPerSecond) {
        float v = Math.max(0f, degreesPerSecond);
        for (int i = 0; i + 1 < CURVE_SPEEDS.length; i++) {
            if (v <= CURVE_SPEEDS[i + 1]) {
                float t = (v - CURVE_SPEEDS[i]) / (CURVE_SPEEDS[i + 1] - CURVE_SPEEDS[i]);
                t = t * t * (3 - 2 * t);
                return curve[i] + (curve[i + 1] - curve[i]) * t;
            }
        }
        return curve[curve.length - 1];
    }

    /**
     * How much blur this moment gets, 0..1: the larger of the turn's curve value and the movement's own amount,
     * reduced while fighting.
     *
     * @param moving 0 still, else the amount of the current kind of movement (walk, sprint or fly)
     */
    public static float response(Config c, float turnDegreesPerSecond, float moving, boolean fighting) {
        float r = Math.max(curveAt(c.curve, turnDegreesPerSecond), moving);
        return Math.clamp(r * (fighting ? 1f - c.combatClarity : 1f), 0f, 1f);
    }

    /** What each frame keeps of the last, from elapsed seconds: the same trail duration at any frame rate. */
    public static float keep(Config c, float response, float dt) {
        if (response <= 0.001f || c.engine == Engine.DIRECTIONAL) return 0f;
        return (float) Math.exp(-dt / (shutterSeconds(c.strength) * response));
    }

    /** The directional streak, as screen fractions, for a turn of (yaw, pitch) degrees per second. */
    public static float[] streak(Config c, float response, float yawRate, float pitchRate, float verticalFov, float aspect) {
        if (c.engine == Engine.TEMPORAL || response <= 0.001f) return new float[2];
        float seconds = 0.022f * c.streak * response;
        float x = yawRate * seconds / Math.max(1f, verticalFov * aspect) * c.horizontal;
        float y = pitchRate * seconds / Math.max(1f, verticalFov) * c.vertical;
        return new float[] {Math.clamp(x, -0.12f, 0.12f), Math.clamp(y, -0.12f, 0.12f)};
    }

    // ------------------------------------------------------------------ share codes

    public static String shareCode(Config c) {
        return CODE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(new Gson().toJson(c).getBytes(StandardCharsets.UTF_8));
    }

    /** The profile a share code holds, or null when the text is not one. */
    public static Config fromShareCode(String code) {
        if (code == null) return null;
        String text = code.strip();
        if (!text.startsWith(CODE_PREFIX)) return null;
        try {
            Config c = new Gson().fromJson(new String(Base64.getUrlDecoder().decode(text.substring(CODE_PREFIX.length())), StandardCharsets.UTF_8), Config.class);
            if (c == null) return null;
            c.normalize();
            return c;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Copies every setting (not the on/off switch) from one profile into the live one. */
    public static void adopt(Config from) {
        Config c = CONFIG;
        c.strength = from.strength; c.engine = from.engine; c.streak = from.streak; c.curve = from.curve.clone();
        c.walk = from.walk; c.sprint = from.sprint; c.fly = from.fly; c.combatClarity = from.combatClarity;
        c.clarityRadius = from.clarityRadius; c.clarityFeather = from.clarityFeather; c.horizontal = from.horizontal; c.vertical = from.vertical;
        c.softness = from.softness; c.edgeGuard = from.edgeGuard;
        c.preset = from.preset;
        c.normalize();
    }

    // ------------------------------------------------------------------ in game

    static boolean cameraCut(float deltaYaw, float deltaPitch) {
        return Math.abs(wrap(deltaYaw)) > 75 || Math.abs(deltaPitch) > 65;
    }

    /** Never reproject a different camera or aspect ratio into the next frame.
     * Keep only the entity id so the tracker cannot retain a previous level through its camera. */
    static final class FrameSource {
        private Object view;
        private Engine engine;
        private int entity, width, height;

        boolean changed(Object view, Engine engine, int entity, int width, int height) {
            boolean changed = view != this.view || engine != this.engine || entity != this.entity
                || width != this.width || height != this.height;
            this.view = view;
            this.engine = engine;
            this.entity = entity;
            this.width = width;
            this.height = height;
            return changed;
        }
    }

    public static boolean usesHistory(Config c) { return c.enabled && c.engine != Engine.DIRECTIONAL; }

    public static boolean usesReprojection(Config c) { return c.enabled && c.engine != Engine.TEMPORAL; }

    public static void reset() {
        tracked = false;
        lastLevel = null;
        smoothedTurn = smoothedYawRate = smoothedPitchRate = smoothedRadial = 0;
    }

    public static void update(AmbiencePost.Look look, float dt) {
        var client = Minecraft.getInstance();
        Config c = CONFIG;
        look.motionX = look.motionY = look.motionRadial = 0;
        look.temporalMix = 0;
        look.depthShutterScale = 0;
        look.depthHoriz = c.horizontal;
        look.depthVert = c.vertical;
        look.clarityRadius = c.clarityRadius;
        look.clarityFeather = c.clarityFeather;
        look.edgeGuard = c.engine == Engine.TEMPORAL ? 0f : c.edgeGuard;
        look.softness = c.softness;
        var player = client.player;
        if (!c.enabled || player == null || client.level == null || dt <= 0 || dt >= 0.1f) {
            if (tracked) reset();
            return;
        }
        // Use the per-render-frame interpolated camera pose rather than 20 TPS player.getX/Y/Z
        // so high-refresh displays (144/240/360+ FPS) never see 20 Hz velocity stutter.
        var cam = client.gameRenderer.mainCamera();
        var camPos = cam.position();
        float yaw = cam.yRot(), pitch = cam.xRot();
        double x = camPos.x, y = camPos.y, z = camPos.z;
        // Teleports, respawns and new worlds start clean: no smear from where you were.
        var target = client.gameRenderer.mainRenderTarget();
        int cameraId = cam.entity() == null ? Integer.MIN_VALUE : cam.entity().getId();
        boolean changed = source.changed(client.options.getCameraType(), c.engine, cameraId, target.width, target.height);
        boolean jumped = !tracked || client.level != lastLevel || changed
            || cameraCut(yaw - lastYaw, pitch - lastPitch) || Math.abs(x - lastX) + Math.abs(y - lastY) + Math.abs(z - lastZ) > 8;
        float rawYawRate = jumped ? 0 : wrap(yaw - lastYaw) / dt;
        float rawPitchRate = jumped ? 0 : (pitch - lastPitch) / dt;
        double dx = jumped ? 0 : (x - lastX);
        double dz = jumped ? 0 : (z - lastZ);
        double dy = jumped ? 0 : (y - lastY);
        double speed = jumped ? 0 : Math.sqrt(dx * dx + dz * dz + dy * dy) / dt;
        lastYaw = yaw; lastPitch = pitch; lastX = x; lastY = y; lastZ = z; lastLevel = client.level; tracked = true;
        if (jumped) {
            smoothedTurn = smoothedYawRate = smoothedPitchRate = smoothedRadial = 0;
            return;
        }
        // Fast, frame-rate-independent velocity smoothing (~20 ms time constant) bridges 125 Hz mouse-polling gaps
        // at 240-1000+ FPS so high-FPS panning never drops out between USB reports.
        float velAlpha = 1f - (float) Math.exp(-dt * 52f);
        smoothedYawRate += (rawYawRate - smoothedYawRate) * velAlpha;
        smoothedPitchRate += (rawPitchRate - smoothedPitchRate) * velAlpha;
        float turn = (float) Math.hypot(smoothedYawRate, smoothedPitchRate);
        smoothedTurn += (turn - smoothedTurn) * (1f - (float) Math.exp(-dt * 36f));
        // Deadzone tiny sub-pixel drift so stationary scenes stay 100% razor sharp.
        if (Math.abs(smoothedYawRate) < 1.5f) smoothedYawRate = 0f;
        if (Math.abs(smoothedPitchRate) < 1.5f) smoothedPitchRate = 0f;
        float moving = player.isFallFlying() ? c.fly * (float) Math.min(1, speed / 25)
            : player.isSprinting() ? c.sprint * (float) Math.min(1, speed / 5.6) : c.walk * (float) Math.min(1, speed / 4.3);
        boolean fighting = player.hurtTime > 0 || player.getAttackStrengthScale(0f) < 0.9f;
        float r = response(c, smoothedTurn, moving, fighting);
        look.temporalMix = keep(c, r, dt);
        float fov = client.options.fov().get();
        float[] s = streak(c, r, smoothedYawRate, smoothedPitchRate, fov, target.width / (float) Math.max(1, target.height));
        look.motionX = s[0];
        look.motionY = s[1];
        // Subtle forward radial zoom blur when moving forward in DIRECTIONAL/HYBRID modes (zero temporal lag).
        float targetRadial = 0f;
        if (c.engine != Engine.TEMPORAL && moving > 0.01f && speed > 0.5) {
            float yawRad = (float) Math.toRadians(yaw);
            double fwdX = -Math.sin(yawRad), fwdZ = Math.cos(yawRad);
            double fwdSpeed = (dx * fwdX + dz * fwdZ) / dt;
            if (fwdSpeed > 0.5) {
                float combatScale = fighting ? 1f - c.combatClarity : 1f;
                targetRadial = Math.clamp((float) (fwdSpeed / 22.0) * moving * c.streak * combatScale * 0.032f, 0f, 0.045f);
            }
        }
        smoothedRadial += (targetRadial - smoothedRadial) * (1f - (float) Math.exp(-dt * 25f));
        look.motionRadial = smoothedRadial < 0.0002f || r <= 0.001f || c.engine == Engine.TEMPORAL ? 0f : smoothedRadial;
        // Depth-aware camera reprojection shutter scale (frame-rate independent: shutterSeconds / dt).
        // Allow higher scale factors so 500-2000 FPS keeps the full camera shutter instead of clamping away half the blur.
        if (c.engine != Engine.TEMPORAL && r > 0.001f && dt > 0.0001f) {
            float shutterSec = 0.022f * c.streak * r;
            look.depthShutterScale = Math.clamp(shutterSec / dt, 0f, 64f);
        }
    }

    private static float wrap(float degrees) { return ((degrees % 360f) + 540f) % 360f - 180f; }
}
