package dev.felle.visuals;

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

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
}
