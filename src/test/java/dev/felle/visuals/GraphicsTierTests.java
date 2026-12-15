package dev.felle.visuals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/** The graphics ladder: every rung sets real settings, in order, and can be taken back. No game required. */
public final class GraphicsTierTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        everyRungSetsTheSameRealSettings();
        eachRungMatchesItsTable();
        lowIsLeanAndUltraIsRich();
        undoRestoresWhatWasThere();
        undoKeepsWhatYouChangedAfterwards();
        theFirstSnapshotSurvivesRepeatedChoices();
        failedSavesProtectBothSettingsAndUndo();
        brokenSnapshotsAreNeverConsumed();
        olderSnapshotsKeepTheirFirstValues();
        System.out.println("Graphics tier tests passed: " + checks + " checks");
    }

    private static void everyRungSetsTheSameRealSettings() {
        Set<String> keys = GraphicsTier.LOW.settings().keySet();
        for (GraphicsTier tier : GraphicsTier.values()) {
            check(tier.settings().keySet().equals(keys), tier + " sets the same settings");
            SkySettings s = new SkySettings();
            GraphicsTiers.applyTo(s, tier);
        }
        for (String key : keys) {
            try {
                SkySettings.class.getField(key);
            } catch (NoSuchFieldException e) {
                throw new AssertionError("no such setting: " + key);
            }
            checks++;
        }
    }

    private static void eachRungMatchesItsTable() {
        for (GraphicsTier tier : GraphicsTier.values()) {
            SkySettings s = new SkySettings();
            GraphicsTiers.applyTo(s, tier);
            check(GraphicsTiers.current(s) == tier, tier + " is recognised after applying it");
        }
        SkySettings s = new SkySettings();
        GraphicsTiers.applyTo(s, GraphicsTier.HIGH);
        s.rainSplashes = !s.rainSplashes;
        check(GraphicsTiers.current(s) == null, "a changed setting is no longer exactly a preset");
    }

    private static void lowIsLeanAndUltraIsRich() {
        SkySettings low = new SkySettings(), ultra = new SkySettings();
        GraphicsTiers.applyTo(low, GraphicsTier.LOW);
        GraphicsTiers.applyTo(ultra, GraphicsTier.ULTRA);
        check(!low.enabled && !low.betterShadows && !low.wetReflections && !low.premiumPrecipitation && !low.rainSplashes
            && !low.dynamicLights && !low.arenaReflectEntities, "low takes the heavy effects out");
        check(ultra.enabled && ultra.betterShadows && ultra.wetReflections && ultra.premiumPrecipitation && ultra.rainSplashes
            && ultra.dynamicLights && ultra.arenaReflectEntities, "ultra has them all");
        check(low.quality.ordinal() < ultra.quality.ordinal() && low.shadowQuality.ordinal() < ultra.shadowQuality.ordinal()
            && low.arenaReflectionQuality < ultra.arenaReflectionQuality, "and the quality steps go up");
    }

    private static void undoRestoresWhatWasThere() throws Exception {
        Path file = Files.createTempFile("tier", ".json");
        Files.delete(file);
        SkySettings s = new SkySettings();
        s.enabled = true;
        s.wetReflections = false;
        s.shadowQuality = dev.felle.visuals.lighting.ShadowQuality.HIGH;
        s.puddles = false;
        GraphicsTiers.apply(s, GraphicsTier.LOW, file);
        check(GraphicsTiers.current(s) == GraphicsTier.LOW, "low applied");
        GraphicsTiers.undo(s, file);
        check(!s.wetReflections && s.shadowQuality == dev.felle.visuals.lighting.ShadowQuality.HIGH && !s.puddles
            && s.enabled && s.betterShadows == new SkySettings().betterShadows, "everything is as it was");
        check(!Files.exists(file), "nothing left to undo");
    }

    private static void undoKeepsWhatYouChangedAfterwards() throws Exception {
        Path file = Files.createTempFile("tier", ".json");
        Files.delete(file);
        SkySettings s = new SkySettings();
        s.enabled = true;
        GraphicsTiers.apply(s, GraphicsTier.LOW, file);
        s.cloudsEnabled = true; // the player turns clouds back on by hand
        GraphicsTiers.undo(s, file);
        check(s.cloudsEnabled, "a setting changed after the preset stays as the player left it");
        check(s.enabled && s.betterShadows == new SkySettings().betterShadows, "the rest returns");
    }

    private static void theFirstSnapshotSurvivesRepeatedChoices() throws Exception {
        Path file = Files.createTempFile("tier", ".json");
        Files.delete(file);
        SkySettings s = new SkySettings();
        s.puddles = false;
        GraphicsTiers.apply(s, GraphicsTier.ULTRA, file);
        GraphicsTiers.apply(s, GraphicsTier.LOW, file);
        GraphicsTiers.apply(s, GraphicsTier.HIGH, file);
        GraphicsTiers.undo(s, file);
        check(!s.puddles, "undo goes back to before the first choice, not to the previous one");
    }

    private static void failedSavesProtectBothSettingsAndUndo() throws Exception {
        Path dir = Files.createTempDirectory("visuals-tier");
        Path undo = dir.resolve("undo.json");
        Path profile = dir.resolve("settings.json");
        Path oldTemp = dir.resolve("undo.json.tmp");
        Path oldRollback = dir.resolve("undo.json.rollback");
        Files.writeString(oldTemp, "previous temp");
        Files.writeString(oldRollback, "previous rollback");
        Path blocked = oldTemp.resolve("settings.json"); // A regular file cannot hold a child, even as administrator.
        SkySettings s = new SkySettings();
        s.enabled = true;
        s.cloudRefreshRate = 12.1f;
        s.hatPreview = "preview";
        rejected(() -> GraphicsTiers.apply(s, GraphicsTier.LOW, blocked, profile), "undo file");
        check(s.enabled && !Files.exists(profile), "a blocked snapshot write cannot change the profile or live settings");
        rejected(() -> GraphicsTiers.apply(s, GraphicsTier.LOW, undo, blocked), "save Visuals settings");
        check(s.enabled && s.cloudRefreshRate == 12.1f && !Files.exists(undo), "failed first save leaves no preset");
        GraphicsTiers.apply(s, GraphicsTier.LOW, undo, profile);
        check(GraphicsTiers.current(SkySettings.load(profile)) == GraphicsTier.LOW, "a saved preset reloads");
        String original = "\n" + Files.readString(undo) + " \n";
        Files.writeString(undo, original);
        rejected(() -> GraphicsTiers.apply(s, GraphicsTier.ULTRA, undo, blocked), "save Visuals settings");
        check(GraphicsTiers.current(s) == GraphicsTier.LOW && Files.readString(undo).equals(original),
                "failed replacement retains the active tier and the exact first undo file");
        rejected(() -> GraphicsTiers.undo(s, undo, blocked), "Undo is still available");
        check(GraphicsTiers.current(s) == GraphicsTier.LOW && Files.readString(undo).equals(original),
                "failed restore leaves both the active tier and the retry intact");
        s.cloudsEnabled = true;
        check(GraphicsTiers.undo(s, undo, profile), "a failed undo can be retried");
        SkySettings restored = SkySettings.load(profile);
        check(!Files.exists(undo) && restored.enabled && restored.cloudsEnabled && restored.cloudRefreshRate == 12.1f,
                "successful restore persists first values and later player edits");
        check(s.enabled && s.cloudsEnabled && s.hatPreview.equals("preview"), "live settings keep unrelated transient state");
        check(Files.readString(oldTemp).equals("previous temp") && Files.readString(oldRollback).equals("previous rollback"),
                "older temporary files and rollbacks survive");
        Files.delete(oldRollback);
        Files.delete(oldTemp);
        Files.delete(profile);
        Files.delete(dir); // Also checks that the generated rollback and write files were cleaned up.
    }

    private static void brokenSnapshotsAreNeverConsumed() throws Exception {
        Path dir = Files.createTempDirectory("broken-tier");
        Path undo = dir.resolve("undo.json");
        SkySettings s = new SkySettings();
        s.enabled = true;
        for (String invalid : java.util.List.of(
                "{", "null", "{}", "{\"before\":{\"enabled\":false}}",
                "{\"before\":{\"enabled\":false},\"applied\":{\"enabled\":true},\"legacy\":{}}",
                "{\"before\":{\"enabled\":false},\"applied\":{\"enabled\":\"true\"}}",
                "{\"before\":{\"enabled\":false},\"applied\":{\"cloudsEnabled\":true}}",
                "{\"before\":{\"enabled\":false,\"quality\":\"UNKNOWN\"},\"applied\":{\"enabled\":true,\"quality\":\"HIGH\"}}",
                "{\"before\":{\"cloudRefreshRate\":999},\"applied\":{\"cloudRefreshRate\":15}}",
                "{\"before\":{\"style\":\"AZURE\"},\"applied\":{\"style\":\"AZURE\"}}")) {
            Files.writeString(undo, invalid);
            rejected(() -> GraphicsTiers.apply(s, GraphicsTier.LOW, undo), "undo file");
            rejected(() -> GraphicsTiers.undo(s, undo), "undo file");
            check(s.enabled && Files.readString(undo).equals(invalid), "malformed snapshot stays untouched");
        }
        Files.delete(undo);
        rejected(() -> GraphicsTiers.apply(s, GraphicsTier.LOW, dir), "undo file");
        check(s.enabled && Files.isDirectory(dir), "a directory cannot be mistaken for an absent snapshot");
        Files.delete(dir);
    }

    private static void olderSnapshotsKeepTheirFirstValues() throws Exception {
        Path undo = Files.createTempFile("earlier-tier", ".json");
        Files.writeString(undo, "{\"before\":{\"enabled\":true},\"applied\":{\"enabled\":false}}");
        SkySettings s = new SkySettings();
        s.enabled = false;
        s.cloudRefreshRate = 16f;
        GraphicsTiers.apply(s, GraphicsTier.LOW, undo);
        GraphicsTiers.undo(s, undo);
        check(s.enabled && s.cloudRefreshRate == 16f, "a smaller legacy snapshot gains only the missing first values");
    }

    @FunctionalInterface
    private interface Operation { void run() throws IOException; }

    private static void rejected(Operation operation, String message) {
        try {
            operation.run();
            throw new AssertionError("operation should have failed");
        } catch (IOException expected) {
            check(expected.getMessage().contains(message), "helpful error if rejected: " + expected.getMessage());
        }
    }

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
}
