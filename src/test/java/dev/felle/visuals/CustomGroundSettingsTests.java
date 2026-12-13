package dev.felle.visuals;

import java.nio.file.Files;
import java.util.List;

public final class CustomGroundSettingsTests {
    public static void main(String[] args) throws Exception {
        var dir = Files.createTempDirectory("fv-ground-settings"); var file = dir.resolve("settings.json");
        try {
            Files.writeString(file, "{\"arenaBlock\":\"minecraft:gold_block\",\"arenaPetals\":false}");
            var legacy = SkySettings.load(file);
            require(legacy.arenaBlocks.equals(List.of("minecraft:gold_block")), "Single floor block migrates");
            require(legacy.arenaPetalDensity == 0, "Old petals-off becomes zero density");
            Files.writeString(file, "{\"arenaBlocks\":[\"minecraft:stone\",\"invalid\",\"minecraft:stone\",\"minecraft:gold_block\"],\"arenaTintStrength\":2,\"arenaReflectionStrength\":-1,\"arenaReflectEntities\":false}");
            var settings = SkySettings.load(file);
            require(settings.arenaBlocks.equals(List.of("minecraft:stone", "minecraft:gold_block")), "Floor selections are validated and deduplicated");
            require(settings.arenaTintStrength == 1 && settings.arenaReflectionStrength == 0 && !settings.arenaReflectEntities, "Ground controls load and clamp");
            settings.save(file);
            require(SkySettings.load(file).arenaBlocks.equals(settings.arenaBlocks), "Multiple blocks survive save");
            Files.writeString(file, "{\"arenaBlocks\":[]}");
            require(SkySettings.load(file).arenaBlocks.isEmpty(), "Empty selection stays empty");
            Files.writeString(file, "{\"arenaBlock\":\"minecraft:glass\",\"arenaBlocks\":false}");
            require(SkySettings.load(file).arenaBlocks.equals(List.of("minecraft:glass")), "Malformed list falls back to old chosen block");
            Files.writeString(file, "{\"arenaBlocks\":[null, 5, \"minecraft:glass\"],\"arenaTint\":-1}");
            var mixed = SkySettings.load(file);
            require(mixed.arenaBlocks.equals(List.of("minecraft:glass")) && mixed.arenaTint == 0xFFFFFF, "Nonstring ids are ignored and tint is RGB");
            System.out.println("Custom Ground settings migration tests passed");
        } finally { Files.deleteIfExists(file); Files.deleteIfExists(dir); }
    }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
