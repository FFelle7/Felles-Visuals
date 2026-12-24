package dev.felle.visuals.cosmetics;

import dev.felle.visuals.SkySettings;
import dev.felle.visuals.cosmetics.hat.HatSettings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/** Library retirement must remove both selectable entries and old equipped state without deleting imports. */
public final class CosmeticCatalogTests {
    public static void main(String[] args) throws Exception {
        wornImage();
        SkySettings upgrade = new SkySettings();
        upgrade.cosmeticDefaultsVersion = 1;
        upgrade.setCosmeticColor(CosmeticCategory.CAPE, "FCLIENT", 0xA884FF);
        upgrade.setCosmeticColor(CosmeticCategory.HEADBAND, "FIRE", 0xF41E98);
        upgrade.normalize();
        check(upgrade.cosmeticColor(CosmeticCategory.CAPE, "FCLIENT") == 0xFFFFFF, "Neutral logo default");
        check(upgrade.cosmeticColor(CosmeticCategory.HEADBAND, "FIRE") == 0xF41E98, "Preserve handpicked colours");
        check(!SkyCollection.allowed(), "Private collection defaults to hidden");
        var art = java.util.EnumSet.noneOf(dev.felle.visuals.SkyArt.class);
        for (var style : CosmeticStyle.values()) if (style.celestial()) {
            check(art.add(SkyCollection.design(style).sky()), "Duplicate sky pairing " + style);
            check(WingSkeleton.Shape.of(style) == WingSkeleton.Shape.of(CosmeticStyle.SOLID), "Starter model " + style);
            check(!WingsRenderer.isSculpted(style), "Original frame " + style);
        }
        var unpaired = java.util.EnumSet.complementOf(art);
        var unpairedHere = java.util.EnumSet.of(dev.felle.visuals.SkyArt.NEBULA, dev.felle.visuals.SkyArt.ASH);
        // FClient keeps Red Requiem as an account-managed piece, so the Crimson sky still has its set there.
        if (!FCLIENT) unpairedHere.add(dev.felle.visuals.SkyArt.CRIMSON);
        check(unpaired.equals(unpairedHere),
                "Retired sets leave their skies without a cosmetic pairing");
        Path dir = Files.createTempDirectory(Path.of("build"), "cosmetic-catalog-");
        try {
            for (String file : List.of("Solar Eclipse.gif", "Abyssal Jellyfish.gif", "Swedish Flag.gif", "Pocket Pond.gif", "Meteor Dino.gif", "Wide Eyed Kitten.gif", "Crimson Comet.png", "Redshift.png",
                    "Lara Croft.gif", "Nevermore.gif", "Pale Eclipse.gif", "Runic Veil.gif", "Verdant Oath.gif",
                    "Duskwatch.png", "Fallen King.gif", "Dune Lantern.gif", "Soul Sand Moon.png", "Wisp Ring.gif")) {
                check(CosmeticCatalog.retiredCapeFile(file), "Retired builtin: " + file);
                check(!CosmeticCatalog.bundledCapes().contains(file), "Retired entry not bundled: " + file);
                Files.writeString(dir.resolve(file), "old cached cape");
                SkySettings s = new SkySettings(); s.capeEnabled = true; s.capeName = file; s.normalize();
                check(!s.capeEnabled && s.capeName.isEmpty(), "Retired file no longer worn: " + file);
            }
            Files.writeString(dir.resolve("Solar Eclipse (custom).gif"), "explicit import");
            List<String> listed = new CapeLibrary(dir).capes("", false);
            check(listed.equals(List.of("Solar Eclipse (custom).gif")), "Old builtins stay hidden while explicit custom imports survive");
            check(Files.exists(dir.resolve("Solar Eclipse.gif")), "Retirement does not destroy imported/cached files");
            check(!CosmeticCatalog.retiredCapeFile("Solar Eclipse (custom).gif"), "Custom replacement is independent");
            for (String theme : List.of("PORTAL_LIQUID", "PORTAL_VORTEX", "PORTAL_RIFT", "PORTAL_STARFIELD", "BLEEDING_HEART", "NEON", "AURORA", "TIDEPOOL", "EMBER_PETAL")) {
                SkySettings s = new SkySettings(); s.capeEnabled = true; s.capeTheme = theme; s.capeThemeChoice = theme; s.normalize();
                check(!s.capeEnabled && s.capeTheme.isEmpty() && s.capeThemeChoice.equals("FIRE"), "Retired portal disabled: " + theme);
            }
            for (String theme : List.of("ECLIPSE")) {
                SkySettings s = new SkySettings(); s.capeEnabled = true; s.capeTheme = theme; s.capeName = "Solar Eclipse.gif"; s.normalize();
                check(s.capeEnabled && s.capeTheme.equals(theme) && s.capeName.isEmpty(), "Unrelated active theme preserved: " + theme);
            }
            SkySettings wing = new SkySettings(); wing.wingsEnabled = true; wing.wingsPattern = "SERAPH"; wing.normalize();
            check(!wing.wingsEnabled && wing.wingsPattern.equals("SOLID"), "Retired Seraph wings disabled");
            check(!CosmeticCatalog.selectableWing("SERAPH") && CosmeticCatalog.selectableWing("BLEEDING_HEART"), "Wing selection excludes only retired style");
            check(!CosmeticCatalog.selectableWing("THORNROSE") && !CosmeticCatalog.selectableHeadband("THORNROSE")
                && CosmeticCatalog.selectableHeadband("NIGHTSHADE"), "Thornrose wings and headband are retired");
            for (String name : List.of("ROSE_QUARTZ", "THE_ABYSS", "GHOST_ORCHID", "NIGHTSHADE")) {
                SkySettings s = new SkySettings(); s.wingsPattern = name; s.bandanaPattern = name; s.capeTheme = name; s.capeThemeChoice = name;
                s.normalize();
                check(name.equals(s.wingsPattern) && name.equals(s.bandanaPattern) && name.equals(s.capeTheme) && name.equals(s.capeThemeChoice), "Set survives settings normalization: " + name);
            }
            SkySettings rose = new SkySettings(); rose.wingsEnabled = rose.bandanaEnabled = rose.capeEnabled = true;
            rose.wingsPattern = rose.bandanaPattern = rose.capeTheme = rose.capeThemeChoice = "THORNROSE"; rose.normalize();
            check(!rose.wingsEnabled && !rose.bandanaEnabled && rose.capeEnabled && rose.capeTheme.equals("THORNROSE"), "Thornrose keeps only its cape");
            for (String file : List.of("Black Velvet.png", "Mire Rune.png",
            "Glowberry Vine.gif",
            "Moonlit Road.png"))
                check(CosmeticCatalog.bundledCapes().contains(file), "Builtin available: " + file);
            // FClient removed Midnight Petal. A removed cape has to be retired too, or a saved one stays "on" with no picture.
            String petal = "Midnight Petal.gif";
            check(CosmeticCatalog.bundledCapes().contains(petal) != FCLIENT, "Midnight Petal ships only outside FClient");
            check(CosmeticCatalog.retiredCapeFile(petal) == FCLIENT, "Midnight Petal is retired where it no longer ships");
            SkySettings saved = new SkySettings(); saved.capeEnabled = true; saved.capeName = petal; saved.normalize();
            check(saved.capeEnabled != FCLIENT && saved.capeName.isEmpty() == FCLIENT, "A saved Midnight Petal comes off cleanly where it is gone");
            SkySettings imperfect = new SkySettings();
            for (String graduated : List.of("FIRE", "STORM", "DIVINE_GOLD", "PRISMATIC", "CELESTIAL_DIAMOND",
                    "SPECTRAL_SILVER", "DARKNESS", "ROSE_QUARTZ")) {
                check(!CosmeticCatalog.imperfectSet(graduated) && !CosmeticCatalog.concealedSet(imperfect, graduated)
                    && !CosmeticCatalog.concealedWing(imperfect, graduated), graduated + " is promoted out of Enable Imperfection");
            }
            check(CosmeticCatalog.concealedWing(imperfect, "BLEEDING_HEART"), "Remaining imperfect items stay hidden by default");
            imperfect.enableImperfection = true;
            check(!CosmeticCatalog.concealedWing(imperfect, "BLEEDING_HEART"), "Imperfect items appear when Enable Imperfection is enabled");
            check(CosmeticCatalog.setCapeFile("BLACK_VELVET").equals("Black Velvet.png") && CosmeticCatalog.setCapeFile("FIRE") == null,
                "Black Velvet set wears the Black Velvet image cape");
            check(!CosmeticStyle.BLACK_VELVET.hasThemedCape() && CosmeticStyle.FIRE.hasThemedCape(), "No themed Black Velvet cape");
            SkySettings velvet = new SkySettings(); velvet.capeTheme = "BLACK_VELVET"; velvet.normalize();
            check(velvet.capeTheme.isEmpty(), "A themed Black Velvet cape is never kept");
            Path hatsFile = dir.resolve("hats.json");
            for (String id : List.of("builtin:crown", "builtin:halo", "builtin:seraph_halo")) {
                Files.writeString(hatsFile, "{\"enabled\":true,\"selected\":\"" + id + "\"}");
                HatSettings h = HatSettings.load(hatsFile);
                check(!h.enabled && h.selected.equals(HatSettings.STRAW) && !HatSettings.builtIn(id), "Retired hat migration: " + id);
            }
            Files.writeString(hatsFile, "{\"enabled\":true,\"selected\":\"custom:halo/halo.obj\"}");
            HatSettings custom = HatSettings.load(hatsFile);
            check(custom.enabled && custom.selected.equals("custom:halo/halo.obj"), "Imported hats are never retired by similar name");
            System.out.println("Cosmetic catalogs: selected sets, builtin additions and safe retirement migration passed");
        } finally {
            try (var paths = Files.walk(dir)) { for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); }
        }
    }
    private static final boolean FCLIENT = dev.felle.visuals.Combined.FCLIENT;

    private static void wornImage() {
        SkySettings s = new SkySettings();
        s.capeName = "Snow Leopard.gif";
        s.capeEnabled = false;
        check(CosmeticCatalog.wornImage(s).isEmpty(), "disabled capes need no image");
        s.capeEnabled = true;
        s.hideCapes = true;
        check(CosmeticCatalog.wornImage(s).isEmpty(), "hidden capes need no image");
        s.hideCapes = false;
        s.capeTheme = "FIRE";
        check(CosmeticCatalog.wornImage(s).isEmpty(), "a theme does not animate a previous image");
        s.capeTheme = "";
        check(CosmeticCatalog.wornImage(s).equals("Snow Leopard.gif"), "restoring an image keeps the choice");
        s.capeName = "Gilded Oath.png";
        s.enableImperfection = false;
        check(CosmeticCatalog.wornImage(s).isEmpty(), "a concealed image has no texture");
        s.enableImperfection = true;
        check(CosmeticCatalog.wornImage(s).isEmpty(), "retired pieces cannot return through Imperfection");
        for (String id : FCLIENT ? List.of("MOONLIT_OCEAN", "ASHEN_OATH", "PELAGIC", "QUICKSILVER") : List.of("MOONLIT_OCEAN", "ASHEN_OATH", "PELAGIC", "RED_REQUIEM")) {
            SkySettings old = new SkySettings();
            old.wingsEnabled = old.bandanaEnabled = old.capeEnabled = true;
            old.wingsPattern = old.bandanaPattern = old.capeTheme = id;
            old.normalize();
            check(!old.wingsEnabled && !old.bandanaEnabled && !old.capeEnabled, "Retired set " + id);
        }
        for (String file : List.of("Night Harbour.gif", "Gilded Oath.png", "Verdant Plain.png", "Sakura Gate.gif"))
            check(!CosmeticCatalog.bundledCapes().contains(file) && CosmeticCatalog.retiredCapeFile(file), file);
        s.capeName = "Solar Eclipse.gif";
        check(CosmeticCatalog.wornImage(s).isEmpty(), "retired artwork stays unloaded");
        s.capeName = "Solar Eclipse (custom).gif";
        check(CosmeticCatalog.wornImage(s).equals(s.capeName), "similarly named custom art is still worn");
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
