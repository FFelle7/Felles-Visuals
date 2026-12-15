package dev.felle.visuals;

import dev.felle.visuals.audio.SoundEqConfig;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.uilab.UiSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;

/** Exercises the actual settings readers and writers without a game profile. */
public final class SettingsFilesTests {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("fv-persistence-");
        try {
            Path sky = dir.resolve("sky.json");
            Path oldTemp = dir.resolve("sky.json.tmp");
            Path backup = dir.resolve("sky.json.unreadable");
            SkySettings settings = SkySettings.load(sky);
            check(Files.notExists(sky), "Loading defaults wrote a file");
            Files.writeString(oldTemp, "previous session");
            settings.brightness = 1.3f;
            settings.save(sky);
            check(SkySettings.load(sky).brightness == 1.3f, "First save failed");
            check(Files.readString(oldTemp).equals("previous session"), "Existing temporary file overwritten");
            Files.delete(oldTemp);

            byte[] good = Files.readAllBytes(sky);
            try {
                SettingsFiles.write(sky, String.valueOf((char) 0xD800));
                throw new AssertionError("Malformed UTF-16 was written");
            } catch (IOException expected) {
                check(Arrays.equals(good, Files.readAllBytes(sky)), "A failed write damaged the old settings");
            }
            check(Files.notExists(backup), "A healthy profile was backed up");

            byte[] invalidUtf8 = {(byte) 0xC3, 0x28};
            Files.write(sky, invalidUtf8);
            settings = SkySettings.load(sky);
            check(Arrays.equals(invalidUtf8, Files.readAllBytes(sky)) && Files.notExists(backup),
                    "Reading corrupted settings changed the file");
            settings.brightness = 1.2f;
            settings.save(sky);
            check(Arrays.equals(invalidUtf8, Files.readAllBytes(backup)), "The exact original was lost");
            check(SkySettings.load(sky).brightness == 1.2f, "Edits after corruption did not persist");
            Files.writeString(sky, "{\"enabled\":");
            SkySettings.load(sky).save(sky);
            check(Arrays.equals(invalidUtf8, Files.readAllBytes(backup)), "An earlier recovery file was replaced");
            try (var files = Files.list(dir)) {
                var copies = files.filter(p -> p.toString().endsWith(".unreadable") && !p.equals(backup)).toList();
                check(copies.size() == 1 && Files.readString(copies.getFirst()).equals("{\"enabled\":"),
                        "A second broken file was lost");
            }

            Path ui = dir.resolve("ui.json");
            Files.writeString(ui, "{\"theme\":\"PLUM\",\"opacity\":1e99,\"containerSlots\":-1e99}");
            UiSettings legacy = UiSettings.load(ui);
            check(legacy.theme == UiSettings.Theme.PLUM && legacy.opacity == 0.75f && legacy.containerSlots == 1f
                    && legacy.templates.get(UiSettings.DARK).get("opacity").getAsFloat() == 0.75f,
                    "Overflow while migrating an older look discarded the theme");
            String mixed = "{\"floatingHotbar\":true,\"hotbarScale\":\"bad\",\"theme\":\"PLUM\",\"fontShadow\":true}";
            Files.writeString(ui, mixed);
            UiSettings look = UiSettings.load(ui);
            check(look.hotbarLift == 5 && look.hotbarScale == 1 && look.theme == UiSettings.Theme.PLUM && look.fontShadow,
                    "A bad setting lost a valid preference or a legacy migration");
            look.save(ui);
            check(UiSettings.load(ui).fontShadow && Files.readString(dir.resolve("ui.json.unreadable")).equals(mixed),
                    "The repaired interface or its original did not survive saving");

            Path eq = dir.resolve("eq.json");
            Files.writeString(eq, "{\"enabled\":true,\"preamp\":-9,\"bassBoost\":{},\"gains\":[4,3]}");
            SoundEqConfig sound = SoundEqConfig.load(eq);
            check(sound.enabled && sound.preamp == -9 && sound.bassBoost == 0 && sound.gains[1] == 3,
                    "Bad EQ value discarded valid bands");
            sound.save(eq);
            check(SoundEqConfig.load(eq).preamp == -9, "Recovered EQ did not persist");

            Path music = dir.resolve("music.json");
            Files.writeString(music, "null");
            MusicVisualizerConfig player = MusicVisualizerConfig.load(music);
            player.timingOffsetMs = -320;
            player.save(music);
            check(MusicVisualizerConfig.load(music).timingOffsetMs == -320 &&
                    Files.readString(dir.resolve("music.json.unreadable")).equals("null"), "Null music root lost");

            Path blocked = Files.createDirectory(dir.resolve("blocked.json"));
            SkySettings.load(blocked);
            try {
                SettingsFiles.write(blocked, "{}");
                throw new AssertionError("Replaced a non-file");
            } catch (IOException expected) {
                check(Files.isDirectory(blocked), "Failed recovery changed the original");
            }
            try (var files = Files.list(dir)) {
                check(files.noneMatch(p -> p.toString().endsWith(".tmp")), "A save leaked a temporary file");
            }
            System.out.println("Settings file recovery and failed-save checks passed");
        } finally {
            try (var files = Files.walk(dir)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
