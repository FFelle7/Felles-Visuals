package dev.felle.visuals.ui.lab;

import dev.felle.visuals.cosmetics.ClothCapeRenderer;
import dev.felle.visuals.cosmetics.HatRenderer;
import dev.felle.visuals.cosmetics.hat.HatMesh;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import dev.felle.visuals.cosmetics.hat.HatTransform;
import dev.felle.visuals.cosmetics.hat.Hats;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.SegmentedControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.SwatchControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.control.UiContext;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Try hats on, recolour them, place them on your head (sliders or right-drag) and import your own models. */
public final class HatLabScreen extends LabShell<HatLabScreen.State> {
    private static final int ACCENT = 0xE6C27A;
    private static final int[] PALETTE = {0xD8263B, 0xFF7A2A, 0xFFD27A, 0x3FD98A, 0x2E8BFF, 0x9B6BFF, 0xFF5CA8, 0x6FE3FF, 0xFFFFFF, 0x30303A};

    /** Everything the lab edits, as one value for undo. */
    public record State(boolean enabled, String selected, boolean hideUnderHelmet, Map<String, Integer> colors, Map<String, HatTransform> transforms) {}

    /** A quick placement; it keeps the hat's turn and size. */
    private record Preset(String name, float x, float y, float z, float pitch, float roll) {
        HatTransform applyTo(HatTransform t) { return new HatTransform(x, y, z, pitch, t.yaw(), roll, t.scale()); }
        boolean matches(HatTransform t) {
            return near(t.x(), x) && near(t.y(), y) && near(t.z(), z) && near(t.pitch(), pitch) && near(t.roll(), roll);
        }
        private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-3f; }
    }
    private static final List<Preset> PRESETS = List.of(
        new Preset("On top", 0, 0, 0, 0, 0),
        new Preset("Tilted", 0.03f, 0.01f, 0, 0, 14),
        new Preset("Pushed back", 0, 0.03f, 0.05f, -20, 0),
        new Preset("Low", 0, 0.08f, 0, 0, 0));

    private final HatSettings settings = Hats.settings();
    private boolean headFocus = true, hatShown = true;
    /** Blocks shown top to bottom and the height at the stage's centre; they glide when the framing changes. */
    private float frameVisible, frameFocus;
    private String removeArmed;
    private long removeArmedAt;

    public HatLabScreen(Screen parent) {
        super(parent, "Hat Lab", "Try on hats, place them and bring your own · only you see them", ACCENT);
        setViewTarget(-30f, 14f, 1f);
    }

    private String id() { return settings.selected; }

    private HatTransform placement() { return settings.transform(id()); }

    private void place(UnaryOperator<HatTransform> change) { settings.setTransform(id(), change.apply(placement())); }

    // ------------------------------------------------------------------ state

    @Override protected State snapshot() {
        return new State(settings.enabled, settings.selected, settings.hideUnderHelmet, Map.copyOf(settings.colors), Map.copyOf(settings.transforms));
    }

    @Override protected void restore(State state) {
        settings.enabled = state.enabled();
        settings.selected = state.selected();
        settings.hideUnderHelmet = state.hideUnderHelmet();
        settings.colors = new LinkedHashMap<>(state.colors());
        settings.transforms = new LinkedHashMap<>(state.transforms());
    }

    @Override protected void save() { Hats.save(); }

    // ------------------------------------------------------------------ controls

    @Override protected void buildLayout(List<Object> layout) {
        layout.add(new Header("Hats"));
        layout.add(new Row(null, "Click a hat to try it on, or upload a model of your own.",
            new HatGalleryControl(this::id, this::choose, Hats::pickFiles)));
        layout.add(new Row("Wear it", "Show this hat on your head in the world.", new ToggleControl(() -> settings.enabled, v -> settings.enabled = v)));
        layout.add(new Row("Colour", "The gems, the light or the band.", swatches(), () -> HatSettings.recolourable(id())));
        layout.add(new Row("Hide under a helmet", "Take the hat off while a helmet, pumpkin or skull is on your head.",
            new ToggleControl(() -> settings.hideUnderHelmet, v -> settings.hideUnderHelmet = v)));

        layout.add(new Header("Placement"));
        layout.add(new Row("Style", "Quick placements; fine-tune them below.", new SegmentedControl<>(PRESETS, Preset::name,
            () -> PRESETS.stream().filter(p -> p.matches(placement())).findFirst().orElse(null), p -> place(p::applyTo))));
        layout.add(new Row("Up / down", "Right-drag the stage to move the hat by hand.", pixels(HatTransform::y, HatTransform::withY)));
        layout.add(new Row("Forward / back", "Shift + right-drag moves it forward and back.", pixels(HatTransform::z, HatTransform::withZ)));
        layout.add(new Row("Left / right", "Slide the hat sideways.", pixels(HatTransform::x, HatTransform::withX)));
        layout.add(new Row("Tip forward", "Tilt the front down (or back, below zero).", degrees(HatTransform::pitch, HatTransform::withPitch)));
        layout.add(new Row("Turn", "Spin the hat round on your head.", degrees(HatTransform::yaw, HatTransform::withYaw)));
        layout.add(new Row("Lean", "Lean it to one side.", degrees(HatTransform::roll, HatTransform::withRoll)));
        layout.add(new Row("Size", "Make it bigger or smaller.", new SliderControl(0.25, 3, 0.01, () -> placement().scale(),
            v -> place(t -> t.withScale((float) v)), v -> String.format(Locale.ROOT, "%.2f×", v))));
        layout.add(new Row("Facing", "Turn it right round, for models made facing the other way.",
            new ButtonControl("Turn 180°", false, () -> place(t -> t.withYaw(t.yaw() + 180f).sanitized()))));
        layout.add(new Row("Reset placement", "Back to where this hat sat at first.", new ButtonControl("Reset", false, () -> place(t -> HatTransform.DEFAULT))));

        layout.add(new Header("Your model"));
        layout.add(new Row("Model", "What was read from the file.", new InfoControl(() -> Hats.status(id())), this::custom));
        layout.add(new Row("Reload", "Read the file again after changing it (in Blockbench, say).",
            new ButtonControl("Reload", false, () -> Hats.reload(id())), this::custom));
        layout.add(new Row("Remove", "Delete this imported hat. Your original file stays where it was.",
            new ButtonControl("Remove", false, this::remove), this::custom));

        layout.add(new Header("Import"));
        layout.add(new Row("Upload a model", "Blockbench (.bbmodel), OBJ (pick its PNG with it), glTF or GLB.",
            new ButtonControl("Choose files", true, Hats::pickFiles)));
        layout.add(new Row("Hats folder", "You can drop models here too; each hat gets a folder of its own.",
            new ButtonControl("Open folder", false, Hats::openFolder)));
    }

    private boolean custom() { return !HatSettings.builtIn(id()); }

    private void choose(String id) {
        settings.selected = id;
        settings.enabled = true;
    }

    private void remove() {
        String id = id();
        long now = System.nanoTime();
        if (!id.equals(removeArmed) || now - removeArmedAt > 4_000_000_000L) {
            removeArmed = id;
            removeArmedAt = now;
            message("Click Remove again to delete " + Hats.name(id));
            return;
        }
        removeArmed = null;
        Hats.remove(id);
        // Undoing past a deleted model would only bring back a missing file.
        clearHistory();
    }

    private SwatchControl swatches() {
        int[][] themes = Arrays.stream(PALETTE).mapToObj(c -> new int[] {c == 0xFFFFFF ? 0x9AA4B5 : 0xFFFFFF, c}).toArray(int[][]::new);
        return new SwatchControl(themes, () -> {
            int chosen = settings.color(id());
            for (int i = 0; i < PALETTE.length; i++) if (PALETTE[i] == chosen) return i;
            return -1;
        }, i -> settings.setColor(id(), PALETTE[i]));
    }

    /** An offset slider, shown in pixels (sixteenths of a block) like Blockbench. */
    private SliderControl pixels(Function<HatTransform, Float> read, BiFunction<HatTransform, Float, HatTransform> write) {
        return new SliderControl(-8, 8, 0.25, () -> read.apply(placement()) * 16f,
            v -> place(t -> write.apply(t, (float) v / 16f)), v -> String.format(Locale.ROOT, "%+.2f px", v));
    }

    private SliderControl degrees(Function<HatTransform, Float> read, BiFunction<HatTransform, Float, HatTransform> write) {
        return new SliderControl(-180, 180, 1, () -> read.apply(placement()),
            v -> place(t -> write.apply(t, (float) v)), v -> String.format(Locale.ROOT, "%+.0f°", v));
    }

    @Override protected List<Chip> chips() {
        return List.of(
            new Chip(() -> headFocus ? "Head" : "Body", 46, "Frame the head and hat, or the whole player.", () -> headFocus = !headFocus, false),
            new Chip(() -> hatShown ? "Hat: on" : "Hat: off", 54, "Compare with and without the hat.", () -> hatShown = !hatShown, false));
    }

    /** Models (and an OBJ's PNG) dropped onto the lab are imported like picked ones. */
    @Override public void onFilesDrop(List<java.nio.file.Path> files) { Hats.importFiles(files); }

    @Override protected String idleHint() {
        return "Drag to turn · right-drag to move the hat (Shift: forward/back) · scroll to zoom · Ctrl+Z undo";
    }

    // ------------------------------------------------------------------ stage

    /** GUI pixels per block at the current zoom and framing. */
    private float stageScale(Stage stage) { return stage.h() / (frameVisible / zoom); }

    /** How far the worn hat reaches above the head's top and across, in blocks, so the stage can frame it. */
    private float[] hatReach() {
        HatTransform t = placement();
        float rise, width;
        switch (id()) {
            case HatSettings.CROWN -> { rise = 0.19f; width = 0.48f; }
            case HatSettings.HALO -> { rise = 0.23f; width = 0.44f; }
            case HatSettings.STRAW -> { rise = 0.22f; width = 1.28f; }
            case HatSettings.SILVER_HORNS, HatSettings.GOLD_HORNS -> { rise = 0.95f; width = 1.1f; }
            default -> {
                HatMesh mesh = Hats.mesh(id());
                rise = mesh == null ? 0.2f : mesh.height();
                width = mesh == null ? 0.6f : mesh.width();
            }
        }
        return new float[] {Math.max(0.05f, rise * t.scale() - t.y()), width * t.scale()};
    }

    @Override protected void drawStage(UiContext ui, Stage stage, float dt) {
        String note = Hats.takeMessage();
        if (!note.isEmpty()) message(note);
        Player player = minecraft.player;
        if (player == null) {
            ui.centered("Join a world to try hats on", stage.x() + stage.w() / 2, stage.y() + stage.h() / 2 - 4, UiContext.TEXT_DIM);
            return;
        }
        // Head view: from the neck to the hat's top, wide enough for its brim. Body view: feet on the floor line.
        float[] reach = hatReach();
        float neck = 1.4f, top = 1.875f + reach[0] * 0.94f, aspect = stage.h() / Math.max(1f, stage.w());
        float headVisible = Math.max(1.15f, Math.max((top - neck) * 1.5f, reach[1] * 1.3f * aspect));
        float bodyVisible = Math.max(3f, (top + 0.3f) / 0.72f);
        float visible = headFocus ? headVisible : bodyVisible;
        float focusY = headFocus ? (neck + top) / 2f + 0.02f : bodyVisible * 0.28f;
        frameVisible = frameVisible == 0 ? visible : Glass.approach(frameVisible, visible, dt, 8f);
        frameFocus = frameFocus == 0 ? focusY : Glass.approach(frameFocus, focusY, dt, 8f);
        drawPlayer(ui, stage, player, stageScale(stage), frameFocus);
        if (custom() && Hats.mesh(id()) == null) {
            ui.centered(ui.fit(Hats.status(id()), stage.w() - 20), stage.x() + stage.w() / 2, stage.y() + 12, UiContext.TEXT_DIM);
        }
    }

    private void drawPlayer(UiContext ui, Stage stage, Player player, float scale, float focusY) {
        var renderer = minecraft.getEntityRenderDispatcher().getRenderer(player);
        EntityRenderState state = renderer.createRenderState(player, 1.0F);
        state.shadowPieces.clear();
        state.outlineColor = 0;
        if (state instanceof LivingEntityRenderState living) {
            living.bodyRot = 180.0F + yaw;
            living.yRot = 0F;
            living.xRot = 0F;
            living.deathTime = 0F;
            living.hasRedOverlay = false;
            living.boundingBoxWidth = living.boundingBoxWidth / living.scale;
            living.boundingBoxHeight = living.boundingBoxHeight / living.scale;
            living.scale = 1.0F;
            // The lab shows the hat, so keep anything worn on the head out of the way.
            living.headItem.clear();
        }
        if (state instanceof HumanoidRenderState humanoid) humanoid.headEquipment = ItemStack.EMPTY;
        ((FabricRenderState) state).setData(ClothCapeRenderer.PREVIEW, true);
        ((FabricRenderState) state).setData(HatRenderer.LAB, hatShown);
        // Positive pitch looks down on the player; the focus point sits at the stage's centre. The camera angle
        // also goes to the renderer so glows and sparkles face the viewer.
        Quaternionf camera = new Quaternionf().rotateX((float) Math.toRadians(-pitch));
        Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI).mul(camera);
        Vector3f translation = rotation.transform(new Vector3f(0, focusY, 0)).negate();
        ui.g().entity(state, scale, translation, rotation, camera, Math.round(stage.x()), Math.round(stage.y()),
            Math.round(stage.x() + stage.w()), Math.round(stage.y() + stage.h()));
    }

    @Override protected boolean stagePressed(double mx, double my) {
        if (minecraft.player == null) return false;
        message("Moving the hat · Shift moves it forward and back");
        return true;
    }

    /** Moves the hat in the plane of the screen: right and down on screen, worked out in head space. */
    @Override protected void stageDragged(double dx, double dy, boolean shift) {
        float perBlock = Math.max(1f, stageScale(stage()));
        double yawR = Math.toRadians(yaw), pitchR = Math.toRadians(pitch);
        float right = (float) dx / perBlock, down = (float) dy / perBlock;
        if (shift) {
            place(t -> t.moved(0, 0, -down));
            return;
        }
        float hx = (float) (Math.cos(yawR) * right + Math.sin(pitchR) * Math.sin(yawR) * down);
        float hy = (float) (Math.cos(pitchR) * down);
        float hz = (float) (Math.sin(yawR) * right - Math.sin(pitchR) * Math.cos(yawR) * down);
        place(t -> t.moved(hx, hy, hz));
    }
}
