package dev.felle.visuals.killlab;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;

/** Exercise the real preset and impact readers without opening a game profile. */
public final class KillSettingsTests {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("kill-settings-");
        try {
            roundTrip(dir);
            recoverPresets(dir);
            recoverImpacts(dir);
            damagedFiles(dir);
            System.out.println("Kill Lab and impact settings checks passed");
        } finally {
            try (var files = Files.walk(dir)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void roundTrip(Path dir) throws Exception {
        Path path = dir.resolve("presets.json");
        KillLabSettings settings = KillLabSettings.load(path);
        check(Files.notExists(path) && settings.enabled && settings.custom.isEmpty(), "Missing presets changed on load");
        KillPreset mine = settings.find("Shatter").copy("My preset");
        mine.speed = Float.NaN;
        mine.amount = Float.POSITIVE_INFINITY;
        mine.colorA = -1;
        settings.custom = Arrays.asList(null, mine);
        settings.playerPreset = mine.name;
        settings.mobOverrides.put(" Zombie ", mine.name);
        settings.mobOverrides.put(null, null);
        Path old = dir.resolve("presets.json.tmp");
        Files.writeString(old, "older session");
        settings.save(path);
        var copy = KillLabSettings.load(path);
        var saved = copy.resolve(true, "");
        check(copy.custom.size() == 1 && saved == copy.resolve(false, "minecraft:zombie")
                && !saved.builtIn() && saved.motion == DeathMotion.DISSOLVE && saved.colorA == 0xFFFFFF
                && saved.amount == 1 && saved.speed == 1, "Custom values, ownership or assignments lost");
        check(Files.readString(old).equals("older session") && Files.notExists(dir.resolve("presets.json.unreadable")),
                "Healthy save damaged an earlier file or required recovery");
        settings.custom.add(mine.copy("x".repeat(31) + Character.toString(0x1F31F)));
        settings.save(path);
        check(KillLabSettings.load(path).custom.getLast().name.equals("x".repeat(31)),
                "Truncating a long preset name split a Unicode character");
    }

    private static void recoverPresets(Path dir) throws Exception {
        Path file = dir.resolve("mixed.json"), backup = dir.resolve("mixed.json.unreadable");
        String raw = """
            {"enabled":false,"playerPreset":"Owned","mobPreset":"Soul Rise",
             "mobOverrides":{" Zombie ":"Owned","mod:boss":"Partial","invalid!":"Owned","pig":null,"bat":{}},
             "custom":[null,42,[],{"name":null,"motion":"SPIN"},{"name":"Custom","sound":"GLASS"},
                {"name":"Owned","motion":"FLOAT","effectA":"EMBERS","speed":1.5,"amount":0.75,"hideVanillaPoof":false},
                {"name":"Partial","motion":"FUTURE","effectA":[],"effectB":"CONFETTI","sound":"BELL",
                 "colorA":1.5,"colorB":-1,"amount":1e99,"speed":null,"hideVanillaPoof":"wrong"},
                {"name":"Owned","motion":"INSTANT"},{"name":"Vanilla","sound":"BELL"},
                {"name":"Vanilla (custom)","sound":"SOUL"}]}
            """;
        Files.writeString(file, raw);
        var settings = KillLabSettings.load(file);
        check(!settings.enabled && settings.custom.size() == 7 && Files.readString(file).equals(raw)
                && Files.notExists(backup), "Reading partial presets changed the profile or lost siblings");
        check(settings.all().stream().map(p -> p.name).distinct().count() == settings.all().size()
                && settings.find("Custom").sound == DeathSound.GLASS
                && settings.find("Vanilla (custom)").sound == DeathSound.SOUL && settings.find("Vanilla").builtIn(),
                "Recovered names shadowed valid presets");
        check(settings.mobOverrides.equals(Map.of("minecraft:zombie", "Owned", "mod:boss", "Partial")),
                "Invalid overrides displaced valid assignments");
        settings.enabled = true;
        var owned = settings.resolve(true, "");
        check(owned == settings.resolve(false, "minecraft:zombie") && owned.motion == DeathMotion.FLOAT
                && owned.effectA == DeathEffect.EMBERS && owned.speed == 1.5f && owned.amount == .75f
                && !owned.hideVanillaPoof, "Valid custom preset changed");
        var partial = settings.resolve(false, "mod:boss");
        check(partial.effectA == DeathEffect.NONE && partial.effectB == DeathEffect.CONFETTI
                && partial.motion == DeathMotion.VANILLA && partial.sound == DeathSound.BELL
                && partial.amount == 1 && partial.speed == 1 && partial.colorA == new KillPreset().colorA
                && partial.colorB == 0xFFFFFF && partial.hideVanillaPoof, "Damaged fields affected valid fields");
        var names = settings.custom.stream().map(p -> p.name).toList();
        settings.save(file);
        var copy = KillLabSettings.load(file);
        check(Files.readString(backup).equals(raw) && names.equals(copy.custom.stream().map(p -> p.name).toList())
                && copy.resolve(false, "minecraft:bat").name.equals("Soul Rise"), "Repair or original lost on save");
    }

    private static void recoverImpacts(Path dir) throws Exception {
        Path file = dir.resolve("impacts.json"), backup = dir.resolve("impacts.json.unreadable");
        check(ImpactSettings.load(file).enabled && Files.notExists(file), "Missing impacts changed on load");
        String raw = """
            {"enabled":false,"color":4294967296,"strength":1e99,"bodyWave":false,"groundRipple":null,
             "sparks":"wrong","arcs":[],"hideVanillaParticles":true,"onlyMyHits":true}
            """;
        Files.writeString(file, raw);
        var settings = ImpactSettings.load(file);
        check(!settings.enabled && !settings.bodyWave && settings.hideVanillaParticles && settings.onlyMyHits
                && settings.color == new ImpactSettings().color && settings.strength == 1
                && settings.groundRipple && settings.sparks && settings.arcs, "Impact preferences lost during recovery");
        check(Files.readString(file).equals(raw) && Files.notExists(backup), "Impact recovery wrote before save");
        settings.strength = Float.NEGATIVE_INFINITY;
        settings.color = -1;
        settings.save(file);
        var loaded = ImpactSettings.load(file);
        check(loaded.strength == 1 && loaded.color == 0xFFFFFF && !loaded.enabled && Files.readString(backup).equals(raw),
                "Impact repair lost the original or persisted invalid values");
        settings.strength = 99;
        settings.save(file);
        check(ImpactSettings.load(file).strength == 2, "Impact strength was not bounded");
    }

    private static void damagedFiles(Path dir) throws Exception {
        Path file = dir.resolve("broken.json");
        Files.writeString(file, "{\"enabled\":false,\"playerPreset\":{},\"custom\":{},\"mobOverrides\":null}");
        var partial = KillLabSettings.load(file);
        check(!partial.enabled && partial.custom.isEmpty() && partial.mobOverrides.isEmpty()
                && partial.playerPreset.equals(new KillLabSettings().playerPreset), "Malformed containers lost a valid switch");
        partial.save(file);
        check(!KillLabSettings.load(file).enabled && Files.isRegularFile(dir.resolve("broken.json.unreadable")),
                "Recoverable malformed containers lost on save");
        Path empty = dir.resolve("empty.json");
        Files.writeString(empty, "null");
        ImpactSettings.load(empty).save(empty);
        check(Files.readString(dir.resolve("empty.json.unreadable")).equals("null"), "Null impact root lost");
        Path corrupt = dir.resolve("corrupt.json");
        byte[] bytes = {(byte) 0xC3, 0x28};
        Files.write(corrupt, bytes);
        KillLabSettings.load(corrupt).save(corrupt);
        check(Arrays.equals(bytes, Files.readAllBytes(dir.resolve("corrupt.json.unreadable"))), "Invalid UTF-8 lost");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
