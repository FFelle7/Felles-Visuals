package dev.felle.visuals.ui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;
import org.apache.logging.log4j.LogManager;

/** Appearance shared by the hub and the lab windows. Independent of Interface's in-game HUD theme. */
public final class HubLook {
    public enum AccentMode {
        MODULE("Module colors"), CUSTOM("Custom color");
        public final String label;
        AccentMode(String label) { this.label = label; }
    }

    public enum Size {
        COMPACT("Compact", 700, 410), NORMAL("Normal", 800, 460), LARGE("Large", 960, 560);
        public final String label;
        public final int width, height;
        Size(String label, int width, int height) { this.label = label; this.width = width; this.height = height; }
    }

    public static final int BASE_WIDTH = 800, BASE_HEIGHT = 460;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static HubLook instance;
    public int background = 0x151926, customAccent = 0x7FA8FF;
    public float opacity = .72f, cornerRadius = 14, outlineStrength = 1;
    public boolean blur = true;
    /** Kept so older files load; {@link #openingMotion} replaces it. */
    public boolean openingFade = false;
    /** Windows grow and fade in, and the hub fades out over the game when it closes. */
    public boolean openingMotion = true;
    /** Nothing in the menus slides, fades or glides. Resetting the look leaves this alone. */
    public boolean reducedMotion = false;
    public AccentMode accentMode = AccentMode.MODULE;
    /** Kept so older files load; {@link #windowScale} replaces it. */
    public Size size = Size.NORMAL;
    /** Window size as a share of the 800 x 460 base, 0.6..1.3, always clamped to the screen. */
    public float windowScale = 1f;
    /** How many cosmetic tiles share a row, 2..8. */
    public int cosmeticsPerRow = 4;
    /** The large equipped-player preview turns by itself; off lets you rotate that character by dragging. */
    public boolean spinPreviews = true;
    /** The yaw and pitch the preview is held at. */
    public float previewYaw = 200f, previewPitch = 0f;
    public transient boolean previewGrabbed;
    private transient long spinStartedNanos = Long.MIN_VALUE;
    private transient long tileSpinStartedNanos = Long.MIN_VALUE;

    public float tilePreviewYaw(boolean cape) { return tilePreviewYaw(cape, System.nanoTime()); }

    /** Library tiles keep their own motion; capes retain their fixed rear view. */
    float tilePreviewYaw(boolean cape, long now) {
        if (cape) return 158f;
        if (tileSpinStartedNanos == Long.MIN_VALUE) tileSpinStartedNanos = now;
        return wrapYaw(200f + (float) (((now - tileSpinStartedNanos) / 1e9 * 12) % 360));
    }

    public float previewYaw() { return previewYaw(System.nanoTime()); }

    /** Use elapsed double precision time so rotation stays smooth after long system uptimes. */
    float previewYaw(long now) {
        if (!spinPreviews || previewGrabbed) return previewYaw;
        if (spinStartedNanos == Long.MIN_VALUE) spinStartedNanos = now;
        return wrapYaw(previewYaw + (float) (((now - spinStartedNanos) / 1e9 * 12) % 360));
    }

    public void beginGrab() {
        previewYaw = previewYaw(System.nanoTime());
        previewGrabbed = true;
    }

    public void endGrab() {
        previewGrabbed = false;
        spinStartedNanos = System.nanoTime();
    }

    public void setSpinPreviews(boolean spin) { setSpinPreviews(spin, System.nanoTime()); }

    void setSpinPreviews(boolean spin, long now) {
        if (spin == spinPreviews) return;
        previewYaw = previewYaw(now);
        spinPreviews = spin;
        spinStartedNanos = now;
    }

    public void resetPreviewAngle() { resetPreviewAngle(System.nanoTime()); }

    void resetPreviewAngle(long now) {
        previewYaw = 200f;
        spinStartedNanos = now;
    }

    private static float wrapYaw(float yaw) { return ((yaw % 360f) + 360f) % 360f; }

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals/hub-look.json"); }
    public static HubLook get() {
        if (instance == null) {
            instance = load(file());
            Motion.still = instance.reducedMotion;
        }
        return instance;
    }

    public static void save() {
        Motion.still = get().reducedMotion;
        get().save(file());
    }

    public int accent(int moduleColour) { return accentMode == AccentMode.CUSTOM ? customAccent : moduleColour; }

    /** A bright wheel choice keeps its hue, but is darkened enough for white labels. */
    public void normalize() {
        background &= 0xFFFFFF;
        customAccent &= 0xFFFFFF;
        int r = background >> 16 & 255, g = background >> 8 & 255, b = background & 255;
        float scale = Math.min(1, 66f / Math.max(1, Math.max(r, Math.max(g, b))));
        background = Math.round(r * scale) << 16 | Math.round(g * scale) << 8 | Math.round(b * scale);
        opacity = bound(opacity, .35f, 1, 1);
        cornerRadius = bound(cornerRadius, 0, 24, 14);
        outlineStrength = bound(outlineStrength, 0, 2, 1);
        if (size == null) size = Size.NORMAL;
        // An older file chose a fixed size; carry it over to the slider once.
        if (size != Size.NORMAL && windowScale == 1f) windowScale = size.width / (float) BASE_WIDTH;
        size = Size.NORMAL;
        windowScale = bound(windowScale, 0.6f, 1.3f, 1f);
        cosmeticsPerRow = Math.clamp(cosmeticsPerRow, 2, 8);
        previewYaw = Float.isFinite(previewYaw) ? wrapYaw(previewYaw) : 200f;
        previewPitch = Float.isFinite(previewPitch) ? Math.clamp(previewPitch, -60f, 60f) : 0f;
        if (accentMode == null) accentMode = AccentMode.MODULE;
    }

    private static float bound(float value, float min, float max, float fallback) {
        return Float.isFinite(value) ? Math.clamp(value, min, max) : fallback;
    }

    public void reset() {
        HubLook defaults = new HubLook();
        background = defaults.background;
        customAccent = defaults.customAccent;
        opacity = defaults.opacity;
        cornerRadius = defaults.cornerRadius;
        outlineStrength = defaults.outlineStrength;
        blur = defaults.blur;
        openingFade = defaults.openingFade;
        openingMotion = defaults.openingMotion;
        accentMode = defaults.accentMode;
        size = defaults.size;
        windowScale = defaults.windowScale;
        cosmeticsPerRow = defaults.cosmeticsPerRow;
        spinPreviews = defaults.spinPreviews;
        previewYaw = defaults.previewYaw;
        spinStartedNanos = Long.MIN_VALUE;
    }

    public static HubLook load(Path file) {
        if (Files.isRegularFile(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                HubLook loaded = GSON.fromJson(reader, HubLook.class);
                if (loaded != null) {
                    loaded.normalize();
                    loaded.renew();
                    return loaded;
                }
            } catch (IOException | RuntimeException ex) {
                LogManager.getLogger("FellesVisuals").warn("Could not read hub appearance; using defaults: {}", file);
            }
        }
        return new HubLook();
    }

    /** A window nobody ever restyled moves on from FClient's old grey look to the present one; any choice stays. */
    private void renew() {
        if (background != 0x2A2F39 || Math.abs(opacity - .61f) > .001f || cornerRadius != 4 || outlineStrength != 1) return;
        HubLook now = new HubLook();
        background = now.background;
        opacity = now.opacity;
        cornerRadius = now.cornerRadius;
    }

    public void save(Path file) {
        normalize();
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(temp, GSON.toJson(this));
            try { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ex) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException ex) {
            LogManager.getLogger("FellesVisuals").warn("Could not save hub appearance: {}", file, ex);
        }
    }

    /** Draw the shared window, keeping fade and colour choices consistent in every lab. */
    public void drawWindow(dev.felle.visuals.ui.control.UiContext ui, float x, float y, float w, float h) {
        int alpha = Math.round(opacity * 255);
        Glass.glow(ui.g(), x + 4, y + 12, w - 8, h - 6, 30, ui.c(0x90000000));
        Glass.gradient(ui.g(), x, y, w, h, cornerRadius, ui.c(Glass.withAlpha(background, alpha)),
                ui.c(Glass.withAlpha(Glass.lerp(background, 0x000000, .32f), alpha)));
        // A see-through window over snow or sky would drown its text; this keeps the words at 4.5 : 1.
        Glass.rect(ui.g(), x, y, w, h, cornerRadius, ui.c(0x4C070A11));
        // Light falls from above: a faint sheen, then a rim with a trace of FClient's violet.
        Glass.gradient(ui.g(), x, y, w, Math.min(h, 64), cornerRadius, ui.c(0x0EFFFFFF), ui.c(0x00FFFFFF));
        Glass.outline(ui.g(), x, y, w, h, cornerRadius,
                ui.c(Glass.withAlpha(0xD6CEFF, Math.round(92 * outlineStrength))),
                ui.c(Glass.withAlpha(0xB9A8FF, Math.round(26 * outlineStrength))));
    }
}
