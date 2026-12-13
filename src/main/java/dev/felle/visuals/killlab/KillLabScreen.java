package dev.felle.visuals.killlab;

import dev.felle.visuals.ui.EntityPreview;
import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.CycleControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.SwatchControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.control.UiContext;
import dev.felle.visuals.ui.lab.LabShell;
import dev.felle.visuals.ui.lab.TextFieldControl;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.random.RandomGenerator;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

/**
 * Design death animations on a looping stage: the subject dies every few seconds with the preset being edited.
 * Edits stay unsaved until Save; every edit can be undone.
 */
public final class KillLabScreen extends LabShell<KillLabScreen.State> {
    private static final int ACCENT = 0xFF6B7A;
    private static final int[] PALETTE = {0x6FE3FF, 0xB9F4FF, 0xFFFFFF, 0xFFD23F, 0xFF7A2A, 0xFF3B3B, 0xFF5CA8, 0x9B6BFF, 0x3FD98A, 0x30303A};
    private static final float CYCLE = 3.4f, DEATH_START = 0.6f;
    private static final List<EntityType<? extends LivingEntity>> SUBJECTS = List.of(net.minecraft.world.entity.EntityTypes.ZOMBIE,
        net.minecraft.world.entity.EntityTypes.SKELETON, net.minecraft.world.entity.EntityTypes.CREEPER, net.minecraft.world.entity.EntityTypes.ENDERMAN,
        net.minecraft.world.entity.EntityTypes.VILLAGER, net.minecraft.world.entity.EntityTypes.PIG);

    /** The preset being edited, as a value. */
    public record Look(DeathMotion motion, DeathEffect effectA, DeathEffect effectB, int colorA, int colorB, float amount, float speed,
                       DeathSound sound, boolean hideVanillaPoof) {
        static Look of(KillPreset p) { return new Look(p.motion, p.effectA, p.effectB, p.colorA, p.colorB, p.amount, p.speed, p.sound, p.hideVanillaPoof); }

        void applyTo(KillPreset p) {
            p.motion = motion; p.effectA = effectA; p.effectB = effectB; p.colorA = colorA; p.colorB = colorB;
            p.amount = amount; p.speed = speed; p.sound = sound; p.hideVanillaPoof = hideVanillaPoof;
        }
    }

    /** Everything the lab edits, as one value for undo. */
    public record State(String selected, boolean dirty, Look look, boolean enabled, String playerPreset, String mobPreset, Map<String, String> mobOverrides) {}

    private final KillLabSettings settings = KillLab.settings();
    private final KillParticles particles = new KillParticles(2048, RandomGenerator.getDefault());
    private String selected;
    private KillPreset working;
    private boolean dirty, previewSound;
    private int subject = -1; // -1 = you
    private LivingEntity subjectEntity;
    private float clock;
    private int overridesShown = -1;
    private TextFieldControl mobField;

    public KillLabScreen(Screen parent) {
        super(parent, "Kill Lab", "Design death animations · only you see them", ACCENT);
        select(settings.playerPreset);
    }

    private void select(String name) {
        KillPreset preset = settings.find(name);
        selected = preset.name;
        working = preset.copy(preset.name);
        dirty = false;
        clock = 0f;
        particles.clear();
    }

    private void edit() { dirty = true; }

    // ------------------------------------------------------------------ state

    @Override protected State snapshot() {
        return new State(selected, dirty, Look.of(working), settings.enabled, settings.playerPreset, settings.mobPreset, Map.copyOf(settings.mobOverrides));
    }

    @Override protected void restore(State state) {
        if (!state.selected().equals(selected)) select(state.selected());
        state.look().applyTo(working);
        dirty = state.dirty();
        settings.enabled = state.enabled();
        settings.playerPreset = state.playerPreset();
        settings.mobPreset = state.mobPreset();
        settings.mobOverrides = new LinkedHashMap<>(state.mobOverrides());
    }

    @Override protected void save() { KillLab.save(); }

    // ------------------------------------------------------------------ controls

    @Override protected void buildLayout(List<Object> layout) {
        List<String> names = settings.all().stream().map(p -> p.name).toList();
        layout.add(new Header("Preset"));
        layout.add(new Row("Preset", "Built-in presets and your own. Changes stay unsaved until you save.",
            new CycleControl<>(() -> settings.all().stream().map(p -> p.name).toList(), n -> n, () -> selected, this::select)));
        layout.add(new Row("Save", "Save over your preset, or as a new one when editing a built-in.", new ButtonControl("Save", true, this::savePreset), () -> dirty));
        layout.add(new Row("Save as new", "Keep this as a new preset of your own.", new ButtonControl("Save as new", false, this::saveAsNew)));
        layout.add(new Row("Delete", "Delete this preset (built-ins cannot be deleted).", new ButtonControl("Delete", false, this::delete),
            () -> !settings.find(selected).builtIn()));
        layout.add(new Header("Animation"));
        layout.add(new Row("Body", "How the body moves while dying.",
            new CycleControl<>(List.of(DeathMotion.values()), m -> m.label, () -> working.motion, v -> { working.motion = v; edit(); })));
        layout.add(new Row("Effect 1", "The main effect.",
            new CycleControl<>(List.of(DeathEffect.values()), e -> e.label, () -> working.effectA, v -> { working.effectA = v; edit(); })));
        layout.add(new Row("Effect 2", "A second effect layered on top.",
            new CycleControl<>(List.of(DeathEffect.values()), e -> e.label, () -> working.effectB, v -> { working.effectB = v; edit(); })));
        layout.add(new Row("Colour 1", "Main colour of the effects.", swatches(() -> working.colorA, c -> { working.colorA = c; edit(); })));
        layout.add(new Row("Colour 2", "Accent colour.", swatches(() -> working.colorB, c -> { working.colorB = c; edit(); })));
        layout.add(new Row("Amount", "How many particles.", new SliderControl(0.25, 2, 0.05, () -> working.amount,
            v -> { working.amount = (float) v; edit(); }, v -> Math.round(v * 100) + "%")));
        layout.add(new Row("Speed", "How fast the effects play.", new SliderControl(0.5, 2, 0.05, () -> working.speed,
            v -> { working.speed = (float) v; edit(); }, v -> String.format(Locale.ROOT, "%.2f×", v))));
        layout.add(new Row("Sound", "A sound when it plays (only you hear it).",
            new CycleControl<>(List.of(DeathSound.values()), s -> s.label, () -> working.sound, v -> { working.sound = v; edit(); playPreviewSound(); })));
        layout.add(new Row("Hide vanilla puff", "Remove Minecraft's grey death smoke when this plays.",
            new ToggleControl(() -> working.hideVanillaPoof, v -> { working.hideVanillaPoof = v; edit(); })));
        layout.add(new Header("Who gets it"));
        layout.add(new Row("Kill Lab", "Master switch for all death animations.", new ToggleControl(() -> settings.enabled, v -> settings.enabled = v)));
        layout.add(new Row("Players", "Preset for every player that dies, you included.",
            new CycleControl<>(() -> settings.all().stream().map(p -> p.name).toList(), n -> n, () -> settings.playerPreset, v -> settings.playerPreset = v)));
        layout.add(new Row("All mobs", "Preset for every mob without its own entry below.",
            new CycleControl<>(() -> settings.all().stream().map(p -> p.name).toList(), n -> n, () -> settings.mobPreset, v -> settings.mobPreset = v)));
        mobField = new TextFieldControl(font, "zombie, creeper, ...", 64, 130);
        layout.add(new Row("Mob", "Type a mob id (e.g. zombie or minecraft:creeper).", mobField));
        layout.add(new Row("Give it this preset", "Assign the preset you are editing to the mob typed above.", new ButtonControl("Assign", true, this::assignMob)));
        for (var entry : settings.mobOverrides.entrySet()) {
            String id = entry.getKey();
            layout.add(new Row(id.replace("minecraft:", "") + "  →  " + entry.getValue(), "Remove this mob's own preset.",
                new ButtonControl("Remove", false, () -> { settings.mobOverrides.remove(id); message("Removed " + id); })));
        }
        overridesShown = settings.mobOverrides.size();
        if (!names.contains(selected)) select(KillLabSettings.VANILLA);
    }

    private SwatchControl swatches(java.util.function.IntSupplier get, java.util.function.IntConsumer set) {
        int[][] themes = Arrays.stream(PALETTE).mapToObj(c -> new int[] {c == 0xFFFFFF ? 0x9AA4B5 : 0xFFFFFF, c}).toArray(int[][]::new);
        return new SwatchControl(themes, () -> {
            for (int i = 0; i < PALETTE.length; i++) if (PALETTE[i] == get.getAsInt()) return i;
            return -1;
        }, i -> set.accept(PALETTE[i]));
    }

    // Saving and deleting change the stored presets, which undo does not cover: they start a fresh history.

    private void savePreset() {
        KillPreset current = settings.find(selected);
        if (current.builtIn()) { saveAsNew(); return; }
        settings.custom.replaceAll(p -> p.name.equals(selected) ? working.copy(selected) : p);
        dirty = false;
        message("Saved " + selected);
        KillLab.save();
        clearHistory();
    }

    private void saveAsNew() {
        String name = settings.nextName("My preset");
        settings.custom.add(working.copy(name));
        select(name);
        message("Saved as " + name);
        KillLab.save();
        clearHistory();
    }

    private void delete() {
        if (settings.find(selected).builtIn()) return;
        String gone = selected;
        settings.custom.removeIf(p -> p.name.equals(gone));
        if (settings.playerPreset.equals(gone)) settings.playerPreset = KillLabSettings.VANILLA;
        if (settings.mobPreset.equals(gone)) settings.mobPreset = KillLabSettings.VANILLA;
        settings.mobOverrides.replaceAll((id, name) -> name.equals(gone) ? KillLabSettings.VANILLA : name);
        select(KillLabSettings.VANILLA);
        message("Deleted " + gone);
        KillLab.save();
        clearHistory();
        rebuild();
    }

    private void assignMob() {
        String typed = mobField.value();
        String id = KillLabSettings.normalizeMobId(typed);
        if (id.isEmpty() || net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(net.minecraft.resources.Identifier.parse(id)).isEmpty()) {
            message("Unknown mob id: " + typed);
            return;
        }
        if (dirty) savePreset();
        settings.mobOverrides.put(id, selected);
        mobField.clear();
        message(id.replace("minecraft:", "") + " now uses " + selected);
        KillLab.save();
    }

    private void playPreviewSound() {
        if (previewSound && minecraft != null && minecraft.player != null)
            KillLab.playSound(working, minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ());
    }

    @Override protected List<Chip> chips() {
        return List.of(
            new Chip(() -> subject < 0 ? "You" : SUBJECTS.get(subject).getDescription().getString(), 70, "Who dies on the stage; click for the next.",
                () -> { subject = Math.floorMod(subject + 2, SUBJECTS.size() + 1) - 1; subjectEntity = null; clock = 0f; particles.clear(); }, false),
            new Chip(() -> previewSound ? "Sound: on" : "Sound: off", 64, "Play the preset's sound each time.", () -> previewSound = !previewSound, false));
    }

    @Override protected String idleHint() {
        return dirty ? "Unsaved changes · Save keeps them · Ctrl+Z undo" : "Drag to turn and tilt · scroll to zoom · Ctrl+Z undo · Esc to close";
    }

    // ------------------------------------------------------------------ stage

    private LivingEntity subject() {
        if (minecraft.level == null) return null;
        if (subject < 0) return minecraft.player;
        if (subjectEntity == null || subjectEntity.getType() != SUBJECTS.get(subject))
            subjectEntity = SUBJECTS.get(subject).create(minecraft.level, EntitySpawnReason.LOAD);
        return subjectEntity;
    }

    @Override protected void drawStage(UiContext ui, Stage s, float dt) {
        if (overridesShown != settings.mobOverrides.size()) rebuild();
        float floorY = s.y() + s.h() * FLOOR;
        LivingEntity entity = subject();
        if (entity == null) {
            ui.centered("Join a world to preview", s.x() + s.w() / 2, s.y() + s.h() / 2 - 4, UiContext.TEXT_DIM);
            return;
        }
        float before = clock;
        clock = (clock + dt) % CYCLE;
        if (before < DEATH_START && clock >= DEATH_START || (before > clock && DEATH_START <= clock)) {
            particles.play(working, 0, 0, 0, entity.getBbWidth(), entity.getBbHeight());
            playPreviewSound();
        }
        particles.update(dt);
        float deathTime = clock < DEATH_START ? 0f : Math.min(20f, 1f + (clock - DEATH_START) * 20f);
        float height = entity.getBbHeight();
        float scale = Math.min(s.h() * 0.5f / Math.max(1f, height + 0.6f), s.w() * 0.32f) * zoom;
        float cosP = (float) Math.cos(Math.toRadians(pitch)), sinP = (float) Math.sin(Math.toRadians(pitch));
        // The subject turns about its centre; place that so its feet stand on the floor line.
        float centreY = floorY - height / 2f * cosP * scale;
        boolean gone = deathTime > 0f && working.motion == DeathMotion.INSTANT || deathTime >= 20f && working.motion != DeathMotion.VANILLA;
        if (!(deathTime >= 20f && clock - DEATH_START > 1.05f) && !gone) {
            int boxH = Math.round(s.h());
            int cy = Math.round(centreY);
            EntityPreview.draw(ui.g(), entity, Math.round(s.x()), cy - boxH / 2, Math.round(s.x() + s.w()), cy + boxH / 2, scale, yaw, pitch,
                deathTime, working.motion);
        }
        drawParticles(ui, s, s.x() + s.w() / 2, centreY, height / 2f, scale, cosP, sinP);
        ui.text(ui.fit(working.name + (dirty ? " *" : ""), s.w() - 20), s.x() + 10, s.y() + 8, UiContext.TEXT_DIM);
    }

    /** The same simulation as in the world, projected like the subject: turned by yaw, tilted by pitch about its centre. */
    private void drawParticles(UiContext ui, Stage s, float originX, float centreY, float centreHeight, float scale, float cosP, float sinP) {
        GuiGraphicsExtractor g = ui.g();
        float cos = (float) Math.cos(Math.toRadians(yaw)), sin = (float) Math.sin(Math.toRadians(yaw));
        for (int i = 0; i < particles.capacity(); i++) {
            float alpha = particles.alpha(i);
            if (alpha <= 0.01f) continue;
            int base = particles.color(i), rgb = base & 0xFFFFFF;
            if (particles.cooling(i)) rgb = KillParticles.cooled(rgb, particles.lifeRatio(i));
            int a = Math.round(((base >>> 24) & 255) * alpha);
            int color = ui.c(a << 24 | rgb), core = ui.c(Math.min(255, a) << 24 | KillParticles.mix(rgb, 0xFFFFFF, 0.7f));
            float lx = (float) particles.x(i), ly = (float) particles.y(i), lz = (float) particles.z(i);
            float depth = lz * cos - lx * sin;
            float sx = originX + (lx * cos + lz * sin) * scale, sy = centreY - ((ly - centreHeight) * cosP + depth * sinP) * scale;
            float size = Math.max(0.6f, particles.size(i) * scale);
            switch (particles.shape(i)) {
                case KillParticles.RING -> {
                    // Glowing ring: soft halo plus a bright line; flat rings lie on the ground, squashed by the tilt.
                    if (particles.flat(i)) {
                        float squash = Math.max(0.12f, Math.abs(sinP)) * 2f;
                        Glass.image(g, Glass.RING, sx - size * 1.08f, sy - size * 0.36f * squash, size * 2.16f, size * 0.72f * squash, ui.c((a / 3) << 24 | rgb));
                        Glass.image(g, Glass.RING, sx - size, sy - size * 0.32f * squash, size * 2, size * 0.64f * squash, core);
                    } else Glass.image(g, Glass.RING, sx - size, sy - size, size * 2, size * 2, core);
                }
                case KillParticles.SHARD, KillParticles.SQUARE -> {
                    // A little block, lit from above like vanilla: lighter top, darker side.
                    float h = particles.thin(i) ? size * 0.35f : size;
                    Glass.rect(g, sx - size * 0.5f, sy - h * 0.5f, size, h, size * 0.08f, ui.c(a << 24 | KillParticles.mix(rgb, 0x000000, 0.28f)));
                    Glass.rect(g, sx - size * 0.5f, sy - h * 0.5f, size, h * 0.45f, size * 0.08f, ui.c(a << 24 | rgb));
                }
                case KillParticles.BOLT -> {
                    float ex2 = sx + (particles.endX(i) * cos + particles.endZ(i) * sin) * scale, ey2 = sy - particles.endY(i) * cosP * scale;
                    for (int k = 0; k <= 8; k++) {
                        float t = k / 8f, bx = sx + (ex2 - sx) * t, by = sy + (ey2 - sy) * t;
                        Glass.glow(g, bx - size * 1.6f, by - size * 1.6f, size * 3.2f, size * 3.2f, size * 1.4f, ui.c((a / 3) << 24 | rgb));
                        Glass.circle(g, bx, by, Math.max(1f, size * 0.45f), core);
                    }
                }
                case KillParticles.SPARK -> {
                    // A short streak along its motion, hot at the head.
                    float vx = particles.vx(i), vy = particles.vy(i), vz = particles.vz(i);
                    float dx = -(vx * cos + vz * sin) * 0.05f * scale, dy = vy * cosP * 0.05f * scale;
                    for (int k = 0; k < 4; k++) {
                        float t = k / 4f;
                        Glass.circle(g, sx + dx * t, sy + dy * t, Math.max(0.8f, size * 0.5f * (1 - t * 0.6f)), k == 0 ? core : color);
                    }
                }
                case KillParticles.WISP -> {
                    Glass.glow(g, sx - size * 0.7f, sy - size * 1.3f, size * 1.4f, size * 2.4f, size * 0.9f, ui.c((a / 2) << 24 | rgb));
                    Glass.glow(g, sx - size * 0.25f, sy - size * 0.5f, size * 0.5f, size, size * 0.35f, core);
                }
                default -> {
                    Glass.glow(g, sx - size * 0.9f, sy - size * 0.9f, size * 1.8f, size * 1.8f, size * 0.9f, ui.c((a / 2) << 24 | rgb));
                    Glass.circle(g, sx, sy, Math.max(0.8f, size * 0.35f), core);
                }
            }
        }
    }
}
